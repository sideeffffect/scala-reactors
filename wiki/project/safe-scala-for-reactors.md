# Safe Scala for scala-reactors: Research and Roadmap

> Sources: port to the Scala nightly, 2026-12-19; first-hand compile and test runs (3.10.1, `uses[Io]`/`uses[Rng]`, replay), 2026-12-19; first-hand compile experiments (3.10.1, context escape, watchdog `ClockCtx`), 2026-12-19; lf-lang CWatchdogGenerator (master), 2026-12-19; first-hand compile experiments against `modules/core` (8407a5f) and a model DSL, Scala 3.10.1 and 3.11.0-RC1 nightly, 2026-12-07; Scala 3 Reference (safe mode, capture checking), 2026; Odersky et al. (arXiv:2603.00991), 2026-03-01
> Raw: [Port of core to the nightly](../../raw/scala/2026-12-19-nightly-port-of-core.md); [Io and Rng capabilities, replay](../../raw/scala/2026-12-19-io-and-rng-capabilities.md); [Context escape and watchdog context](../../raw/scala/2026-12-19-context-escape-and-watchdog-ctx.md); [Core safe DSL experiments](../../raw/scala/2026-12-08-core-safe-dsl-experiments.md); [Experiments](../../raw/scala/2026-12-07-safe-mode-reactor-dsl-experiments.md); [Implementation experiments](../../raw/scala/2026-12-07-safe-dsl-implementation-experiments.md); [Project-wide flags and core cc](../../raw/scala/2026-12-07-project-wide-safety-flags-experiments.md); [Safe mode reference](../../raw/scala/2026-02-24-scala3-ref-safe-mode.md); [SafeRefs source](../../raw/scala/2026-12-07-scala3-compiler-saferefs-source.md); [Safer agents paper](../../raw/scala/2026-03-01-arxiv-tracking-capabilities-for-safer-agents.md)

## Overview

> **Status 2026-12-29:** `reactors.cap` is deleted too; safe mode and capture checking now come back as the typed layer of the functional DSL ([Functional DSL with a Capability Layer](functional-capability-layer.md)).

> **Status 2026-12-19: the `Ctx[E]` phantom-type DSL described in the tables below is deleted.**
> Phase 3 of the [capability redesign](capability-redesign.md) replaced it with the capability DSL
> `reactors.cap` ([Capability DSL](../scala/capability-dsl.md)): elements are capabilities, a body's
> capture set is its declaration, and the `BodyCheck` read check is gone. Safe mode, `BodyCheck`
> (determinism, I/O, thread hand-off, context as a value), `uses[Io]`/`uses[Rng]`, `throws`, clocks
> and the closed context stay. The current rules and error texts are in
> feature 034 (removed 2026-12-29 with `reactors.cap`; see commit 74d3e2c). This article keeps the history of the design.

Goal: reactor programs written only in the Safe Scala subset, with misuse caught at compile time.
Result of the research (2026-12-07): it is possible **today on 3.10.1**, in layers. (1) Stable
compiler options and a small runtime fix close the cheapest holes, with no experimental code. (2) A
small `-experimental` facade module with `@caps.assumeSafe` entry points lets safe code define
reactors; safe mode then forbids I/O, threads, casts, reflection and every `var`, so all reactor
state must go through `State[T]`. (3) Compiling the DSL with capture checking makes a leaked
`ReactionContext` a compile error. (4) Separation checking can forbid one mutable object shared by
two reactors. Safe mode does not give determinism: `scala.util.Random`, `java.time.Instant.now` and
the physical-time methods of `ReactionContext` stay callable, so a determinism check is a separate
item. General facts on the features: [Safe Mode and Capture Checking](../scala/safe-mode-and-capture-checking.md).

**Status 2026-12-07: implemented** (old DSL, replaced 2026-12-19) as feature 034
(doc and spec of feature 034, in git history at 74d3e2c): module
`safe` (`modules/safe/src/reactors/safe/`, `SafeReactor`, `Ctx`, `PhysicalCtx`, `Handle`,
`BodyCheck`, `time`, `policy`, `supervision`, `mutations`) and the run-time close in core
(`Context.scala` `LiveContext`, `Engine.scala` `runBody`). The owner accepted `-experimental`
everywhere ("we're not afraid of experimental"). Second round (same day): the safe DSL covers
nearly all reactor concepts, reads are checked at compile time, the core DSL itself is
capture-checked, and `strictEquality` is on for all main code. See
[Implementation](#implementation-2026-12-07) and [Project-wide](#project-wide-2026-12-07).

**Status 2026-12-08: the core DSL is the safe DSL; module `safe` is deleted.** See
[Core Is the Safe DSL](#core-is-the-safe-dsl-2026-12-08). The sections from "Misuse Today" to
"Project-wide" are the history that led there.

## Misuse Today (what the runtime or nobody checks)

| Misuse | Today | Compile-time fix | Layer |
|--------|-------|------------------|-------|
| write an undeclared port, read an undeclared input, schedule an undeclared action, set an undeclared mode | `ReactorError` at run time (`Engine.scala`, `read`/`write`/... checks) | typed effect handles (match types, see [DSL features](../scala/scala3-features-for-reactor-dsl.md)), each handle a capability | 3 |
| read/write the `State` of another reactor | `ReactorError` at run time | state handle given only inside the owner's reactions | 3 |
| keep a `ReactionContext` (or a closure over it) after the reaction | **not detected**: writes go to the buffer of a finished reaction | capture checking on the DSL signatures (tested, E4) | 0 (runtime) + 2 |
| hidden state in a `var` of a reactor or a global `object` | allowed; a `var` is not reset on restart (supervision) and not exported to LF | safe mode rejects the `var` (tested, E3) | 1 |
| one mutable object shared by two reactors (race under parallel levels) | allowed | `separationChecking` + `consume` (tested, E8) | 4 |
| I/O, threads, `Future`, `println` in a reaction body | allowed (2026-12-19: direct I/O rejected in every body, I/O only through `uses[Io]`, feature 035) | safe mode (tested, E1) | 1 |
| `out := v` (pure syntax) in an imperative body: no effect | silent | `-Wvalue-discard`, `-Wnonunit-statement` (tested, E10) | 0 |
| use of a port `val` before its declaration | `null` passed to the builder (run-time outcome not tested) | `-Wsafe-init` (tested, E10; noisy) | 0 |
| `Duration`/`Tag` compared with an unrelated type | partly rejected, misleading message | `strictEquality` + `CanEqual` givens | 0 |
| nondeterminism: `Random`, `Instant.now`, `ctx.physicalNow()` in a logical reaction | allowed | not by safe mode; needs a body check (macro) or `@rejectSafe` | 5 |

## Layer 0: Stable, No Experimental Code (about 2 h)

1. **Close the context after the reaction.** A flag in the per-reaction `ReactionContext`; each
   call after the body returns throws `ReactorError("... used after its reaction")`. This catches
   the leak at run time on every compiler.
2. **`CanEqual` givens** for `Duration` (opaque), `Tag`, `Mode`, `Coordination` and other enums
   (`derives CanEqual`). Users who turn on `-language:strictEquality` then get errors only for real
   mismatches. The core itself has about 25 comparisons to fix if it turns the flag on.
3. **Recommend `-Wvalue-discard`** (and `-Werror`) to users: it catches `out := v` as the last
   statement of an imperative body. `-Wnonunit-statement` also catches it in the middle, but warns
   on every `reaction(...)` statement ("unused value of type Reaction"); a
   `-Wconf:msg=unused value of type reactors.Reaction:s` silences that.
4. `-Wsafe-init` finds a forward reference to a port, but warns on every reactor because builders
   pass the uninitialized `this` into `Input`, `PortDecl`, .... Not recommended until the builders
   change (for example, elements that store an owner id instead of the `Reactor`).

## Layer 1: Safe Facade Module (about half a day)

Experiment E6: safe mode checks only references to **static** symbols. So a new module (name
proposal `safe`, depends on `core`, compiled with `-experimental`) needs only `@assumeSafe` entry
points; `core` stays non-experimental.

```scala
package reactors.safe
@caps.assumeSafe abstract class SafeReactor extends reactors.Reactor
@caps.assumeSafe object dsl:
  export reactors.{Duration, Tag, Effects, Port, State /* ... */}
  // forwarders for the top-level helpers: tag, elapsed, setMode, requestStop, ...
```

```scala
import language.experimental.safe
import reactors.safe.dsl.*
class Doubler extends reactors.safe.SafeReactor:
  val in = input[Int]; val out = output[Int]; val n = state(0)
  reaction(in).effects(out) { n.update(_ + 1); out.set(in.get * 2) }
```

- The inline builders (`reaction`, `state`, `param`) and the `ValName`/`SourceText` macros work in
  safe code (E7).
- Users compile with `-experimental`. The main program (driver, `TestControl`, I/O adapters,
  physical actions fed by threads) stays in normal Scala: **safe reactors, trusted harness**. This
  is the TACIT split (agent code safe, tool library `@assumeSafe`).
- Limit: methods on values are not checked, so `summon[ReactionContext].physicalNow()` and
  `.sleep(d)` stay callable. Hiding them needs `@rejectSafe` on the members in `core` (that makes
  `core` experimental) or a separate interface type for safe reactions.
- Open: whether `state(Array(0))` or a mutable collection as `T` passes safe mode (a field of type
  `Array` in a reactor does not).

## Layer 2: Capture-Checked DSL (about 2 to 4 days)

E4/E5: leak errors need the DSL signatures compiled with capture checking; a marker trait in a plain
library is not enough.

- `trait ReactionContext extends caps.SharedCapability`; bodies stay `ReactionContext ?=> Unit`.
  Rejected then (tested): storing the context in a `State`, returning a closure that uses it.
- `core` under cc on 3.10.1 has 49 errors; 32 in `Model.scala` (the reactor under construction
  passed into its elements; `State.get/set`). Engine-side code needs `@untrackedCaptures` or
  `Stateful` on internal buffers.
- Because of `-experimental` contagion, the cc build must be a second artifact (Mill cross module
  over the same sources, or the DSL split from the engine). This conflicts with the build rule that
  experimental flags stay out of `core` ([design options](scala-design-options.md)).

## Layer 3: Typed Effects

`reaction(in).effects(out)` passes handles typed by the declared ports (match-type sketch in
[DSL features](../scala/scala3-features-for-reactor-dsl.md)). Without cc this already makes "write
an undeclared port" a type error for code that does not keep handles; with cc each handle is a
capability that cannot leave the reaction. `erased` evidence would make the handles free at run
time (experimental).

## Layer 4: Separation Checking (research)

E8: with `separationChecking`, a `Mutable` object passed with `consume` to one child reactor
cannot be passed to a second one. This is the static form of "reactors share no state", which the
parallel `LevelPool` relies on. It also rejects two reactions of one reactor that both capture the
object, so mutable state objects would have to be accessed through `State` and the context. The
docs call separation checking "more fluid" than cc; revisit after 3.11.

## Layer 5: Determinism Check

Safe mode is about authority, not determinism (`SafeRefs` marks `scala.util` and `java.time`
safe). Options: a check in the existing body macros (`ReactionBuilder.apply` already sees the
typed tree via `SourceText.of`) that rejects `scala.util.Random`, `*.now()` and
`physicalNow`/`physicalTime` outside reactions triggered by physical actions; or a separate
`PhysicalContext` capability given only to such reactions. A macro sees only the body, not methods
that it calls. Since 2026-12-19 the run-time complement exists: `verifyDeterminism` replays pure
reactions and catches what the macro cannot see (see Effect Capabilities below).

## Implementation (2026-12-07)

| Layer | Plan | Built |
|-------|------|-------|
| 0 | close ctx; `CanEqual`; lint advice | `LiveContext` (every body, watchdog and deadline handler); `CanEqual` for `Duration`, `Tag`, `Mode`, `Policy`, `BuiltinKind`, `Coordination`, `OnUnhandledFault`, `FaultKind`, `RestartScope`; lint advice in the doc. `-Wsafe-init` not done (noise). |
| 1 | `@assumeSafe` facade | `SafeReactor` wraps a core `Reactor` (`Node`, composition, not inheritance: the core builders have other return types); own element classes (`Input`, `Output`, `State`, ...). Givens `ValName`/`TypeName` and time literals re-exported (implicit references are checked too, E13). |
| 2 | cc-compile the DSL (second artifact) | the `safe` module itself is cc-compiled; `core` is not. Enough for leak errors: the user-facing signatures are cc. Bodies must be by-value params of inline methods (E11). |
| 3 | typed effect handles | `effects(out)` infers `out.type`; the body gets `Handle[out.type]^` as a context parameter; `out.set` needs it (E12). |
| 4 | separation checking | not needed: `SafeReactor extends caps.Pure` rejects any capability field (E15). Separation checking stays research (parallel reactions of one reactor). |
| 5 | determinism | `BodyCheck.inspect` macro (E16) plus `PhysicalCtx` only for `physicalReaction` and `withPhysicalTime`. |
| 3+ | typed reads | `BodyCheck` also rejects reads of undeclared ports and actions and `child.state` (E22): the macro reads the builder expression through the inliner's `_this` val. |

The safe DSL covers multiports, banks (`ports`, `interleaved`), enclaves, physical and broadcast
connections, watchdogs (start/stop as effects), supervisors (`supervision` object), mutations
(`mutations` object), tardy handlers, deadline hints and faults, params, action policies, `sleep`,
`checkDeadline`, `updateDeadline`. Left out on purpose: federation (harness: a core `Federation`
takes `safe.reactor`), pure-style bodies (effects not checked against declarations).

## Project-wide (2026-12-07)

| Item | Result | Why |
|------|--------|-----|
| `-language:strictEquality` | on for hand-written main code (`Common.strict` in `build.mill`, with `-Yexplicit-nulls`). A merge dropped it together with the `CanEqual` instances; restored 2026-12-30, `EqualitySuite` tests the instances | E18: ~15 fixes; tests compare `Any` traces, generated LF code compares generic `T`, so those are excluded |
| `-Wvalue-discard` | rejected | E19: false positives for DSL users (`if c then connect(a, b)`) |
| capture checking in `core` | on for `Context.scala` and `Model.scala` (file import); not `Engine.scala` | E20: the engine's callbacks and threads give 50 errors and gain nothing |
| `ReactionContext extends caps.SharedCapability`, `Reactor extends caps.Pure` | done | a cc-compiled core reactor cannot keep its context (state, field, closure): E21 |
| core bodies by value (`?->`), `SourceText.ofValue` | done | inline arguments are not capture-checked (E11, E21) |
| generated LF code | `import language.experimental.captureChecking` in every generated file | LF target code is checked for leaks too |
| `-experimental` | in `Common` (all modules) | `core` uses experimental features; the flag spreads |

## Core Is the Safe DSL (2026-12-08)

The owner asked: why keep `safe` next to a capture-checked core? Answer taken: move its checks into
core, then delete it ([experiments E25–E33](../../raw/scala/2026-12-08-core-safe-dsl-experiments.md)).

| Item | Design | Code |
|------|--------|------|
| typed effects | `Ctx[-E]` (contravariant capability); `effects(out)` gives `Ctx[out.Key]`; `out.set` needs `Ctx[out.type & out.Group]`; reads need `Ctx[Nothing]` | `Context.scala` `Ctx`; `Model.scala` `ReactionBuilder.effects` (overloads 1..8) |
| groups | `Port.Group`: multiport `Key`, child `Member`; `Bank.apply(i)`/`members` refine `Member = bank.type`; aliases `In`/`Out`/`Multi` keep the refinement | `Model.scala` `Channels`, `Bank`, `Reactor.In` |
| dynamic effects | `dynamicEffects(es*)` gives `Ctx[EffectRef]`: compiles, the engine checks | `ReactionBuilder.dynamicEffects` |
| reads, foreign state, determinism | `BodyCheck` on every builder (reaction, pure, mutation, watchdog, deadline, tardy) | `BodyCheck.scala` |
| physical time | opt-in: `physicalReaction`, `withPhysicalTime` (LF `@physical`), deadline and tardy handlers get `PhysicalCtx`, watchdog handlers `ClockCtx` (no deadline ops; since 2026-12-19); `physicalSource` starts a feeder thread outside reactions | `CtxOf[K, E]`, `Reaction.Of[E]` |
| safe mode | DSL classes and objects (and companions) `@caps.assumeSafe`; top-level functions in `Dsl.scala` compiled in safe mode; `LfMain` `@assumeSafe` | `Dsl.scala`; runtimes' `LfMain` |
| generated LF code | `import language.experimental.safe`; explicit field types (E30); `args.toList` (E29); LF examples throw `ReactorError` | `ScalaGenerator.scala` |
| run time | close after the body; engine access checks stay (backstop, 002 scenarios use `dynamicEffects` and helpers) | `LiveContext`, `Engine.runBody` |
| tests | `CompileChecksSuite` (28 snippets), 034 scenarios, `Compile` helper in `core.test` | `modules/core/test/src/reactors/` |

Real bug found by the typed effects: `Spacing.lf` wrote `late` from a deadline handler without
declaring it (`reaction(a) -> out, late` now).

## Effect Capabilities: `uses[Io]`, `uses[Rng]`, replay (2026-12-19)

Feature 035 (removed 2026-12-29, history at 74d3e2c)
([E60–E66](../../raw/scala/2026-12-19-io-and-rng-capabilities.md)), on the pattern of `.throws[X]`:

| Item | Design | Code |
|------|--------|------|
| declaration | `uses[C]` adds phantom `C` to `E` of `Ctx[E]` (no second context parameter); `object Io`/`object Rng` take `using Ctx[Io]`/`Ctx[Rng]` with `@implicitNotFound` on the parameter | `Capabilities.scala`; `ReactionBuilder.uses`, `MutationBuilder.uses` |
| random numbers | per run: SplitMix64 seeded by program seed, relative tag, reaction name; same seed, same run on both families | `IoDriver.scala` `SplitMix`; `RunConfig.seed`; LF `seed`, `--seed` |
| I/O | only through `Io` → `IoDriver` (`Default`, `Recording`); `BodyCheck.externalIo` rejects `println`, `Console`, `java.io/nio/net`, `scala.io`, processes in every body | `IoDriver.scala`, `BodyCheck.scala` |
| purity | `Reaction.isPure` = no `Io`, no physical time; `Rng` keeps a reaction pure | `Model.scala` |
| replay | `verifyDeterminism`: pure reaction runs twice into two buffers before commit; `Replay.diff` of `Replay.Outcome`; mismatch is a `ReactorError`, not a fault; hook meant for rollback and speculation | `Replay.scala`, `Engine.scala` `runOne` |
| LF | generator adds `.uses[Io]`/`.uses[Rng]` when the body names `Io.`/`Rng.` (fail-safe: a miss does not compile) | `ScalaGenerator.capabilitiesOf` |

Test gotcha (after the context-escape check, E53–E59): a test body that reaches `Io`/`Rng` without
the declaration cannot hold the context in a `val` ("reaction context used as a value"); the cast
goes into a helper outside the body, `def smuggle[C](using c: Ctx[Nothing]): Ctx[C]`, called as
`Rng.nextInt(10)(using smuggle[Rng])` (035 steps).

Rejected: `uses[Io]` on every generated body (no reaction would be pure, replay would check
nothing); a new LF attribute `@io` (changes LF). Open: rollback and speculative execution on the
replay hook; replay of mutations (needs comparable `Change`s); `Io` in watchdog handlers.

## Decisions and Open Questions

- Decision (owner, 2026-12-07): implement all layers; `-experimental` for users of `safe` is
  acceptable.
- Decision: physical time is hidden from logical reactions only (`PhysicalCtx` in
  `physicalReaction`), as LF reactions to physical actions legitimately read it.
- Decision (owner, 2026-12-07): bring safe mode and cc to the whole project where it helps; the
  table above records what was kept and what was rejected, with the experiment.
- Decision (owner, 2026-12-08): physical time opt-in only; determinism is an error with no
  escape hatch (also generated code); safe mode always on for generated LF code; run-time checks
  stay as backstop. Recorded as deviations in feature 034 (history at 74d3e2c).
- Open: separation checking for two reactions of one reactor; report the `Vector` refinement
  quirk (E30) upstream; typed effects for mutations (now through `MutCtx`).
- Decision (owner, 2026-12-08): implement typed connections, direction by types (assembly check
  kept), immutable messages (both `mutableInput` copies and `consume`), codec derivation, opaque
  physical time, typed mutation effects and separation checking, all in PR #8.

## Typed Connections (2026-12-08)

[Experiments E34–E37](../../raw/scala/2026-12-08-typed-connections-experiments.md).

| Item | Design | Code |
|------|--------|------|
| value types | `connect[T](from: Source[this.type, T], to: Target[this.type, T])`; a subtype flows to its supertype | `Model.scala` `Reactor.connect`, `object Reactor` `Source`/`Target` |
| direction, level | `PortSet` members `Dir`, `Owner`, `Up`; `child`/`bank`/`enclave` give `Enclosing = this.type` | `Model.scala` `PortSet`, `Reactor.In`/`Out`/`MultiIn`/`MultiOut` |
| dynamic | `connectDynamic` and `multiportNamed(isInput)` untyped; the assembly checks | `Reactor.connectDynamic`; `Elaborator.addConnection` |
| generated code | `multiInputNamed`/`multiOutputNamed`, field types `MultiIn`/`MultiOut`, shadowed aliases expanded with `Body.this.type` | `ScalaGenerator.dsl` |

Physical time ([E38](../../raw/scala/2026-12-08-physical-time-type-experiments.md)): `physicalNow`
and `physicalTime` return the opaque `PhysicalTime` (`Time.scala`); `physicalNow - tag` is the lag
(a `Duration`), `physicalNow - tag.time` does not compile; `physicalElapsed` is LF
`lf_time_physical_elapsed()`. 034 rule `PhysicalTimeIsNotLogicalTime`.

Codecs ([E39](../../raw/scala/2026-12-08-codec-derivation-experiments.md)): `Codec` is in
`Codec.scala`; `derives Codec` for case classes, enums and sealed traits (`Mirror`, `summonFrom`
per element), givens for tuples, `Option`, `List`, `Vector`, `Duration`. Inline code only
summons; casts stay in non-inline helpers, so derivation works in safe mode. 034 rule
`LinkWithoutCodecRejected`; 016 `CodecRoundTrip` checks derived codecs.

Mutation effects ([E40-E42](../../raw/scala/2026-12-08-typed-mutation-effects-experiments.md),
[E47](../../raw/scala/2026-12-08-mutctx-and-canthrow-experiments.md)): first a writer monad
`Mutation[+A, -N]` with the phantom `Needs[-K]` and `Mutation.effects[K: Precise]`; then (same day)
replaced by the capability `MutCtx[-E] extends Ctx[E]`. The body is direct style
(`MutCtx[E] ?-> Unit`), effects are checked as in a reaction, and `Mutation.create`/`connect`/...
need `MutCtx`. 034 rules `UndeclaredMutationEffectRejected` (error now "No given instance of type
reactors.Ctx") and `StructuralChangeOutsideMutationRejected`. Lesson: once reactions use a
capability, a separate effect monad for mutations only adds `for`, `Precise` and a phantom type.

Messages ([E43-E46](../../raw/scala/2026-12-08-separation-checking-messages-experiments.md)):
immutable by default under separation checking (`in.get` is read-only); `in.take` gives a copy
through `Copy[T]` (LF `mutable input`); `out.give(v)` sends without a copy, `v` is `consume`d.
Both are extensions in `Ownership.scala` (separation checking in `Model.scala` rejects the engine's
`var`s). Generated LF code imports `separationChecking`. 034 rules `ReceivedMessageIsReadOnly`,
`UseAfterGiveRejected`, `TakeGivesPrivateCopy`. Limits: explicit field types for mutable message
ports; a pure body cannot read an element of a received array (use `take`); `set` of a mutable
value is not checked. All three still hold on the nightly 3.11.0-RC1-bin-20261218
([N7](../../raw/scala/2026-12-19-nightly-compiler-probes.md)).

Checked exceptions ([E48](../../raw/scala/2026-12-08-mutctx-and-canthrow-experiments.md),
[E49-E51](../../raw/scala/2026-12-08-throws-builder-experiments.md)): owner decisions 2026-12-08:
(1) a body may throw a checked exception only if the builder declares it (`.throws[X]` gives
`CanThrow[X]`); unchecked exceptions stay allowed (LF tests use `throw ReactorError`); (2) a
reaction with `throws` needs a supervisor or a federate, else the engine rejects the program at
assembly (013 `ThrowingReactionNeedsSupervisor`); (3) generated LF code imports `saferExceptions`
and `BodyCheck` rejects `scala.unsafeExceptions`; (4) no LF syntax for `throws` (Scala DSL only).
The body type was `Ctx ?-> CanThrow[X] ?-> Unit`; on the Scala nightly it is
`(CtxOf[K, E] & Ctx[E], CanThrow[X]) ?-> Unit` (a curried literal is rejected there,
[P7–P8](../../raw/scala/2026-12-19-nightly-port-of-core.md)); the library runs it through
`Throwing.run`, which imports `canThrowAny`. 034 rules `UndeclaredThrowRejected`, `ExceptionCheckBypassRejected`.

Context escape and watchdog handlers ([E53-E59](../../raw/scala/2026-12-19-context-escape-and-watchdog-ctx.md),
2026-12-19): capture checking already rejected every escape of `Ctx` into a field, a state, a
global `var`, a `caps.Mutable` object or an action payload; the 034 run-time scenario compiled only
because the feature steps have no cc. Real holes: library signatures that are not capture-checked
(`Executor.execute`, `Future`), also in safe mode for a method of an `Executor` value. A different
classifier (`ExclusiveCapability`) does not help (dead end, E54). Fix in `BodyCheck`: rules
`ContextAsValueRejected` (the context is only a `using` argument or a receiver, in every source,
also without cc) and `ThreadHandOffRejected` (executors, futures, timers, with overrides). The
run-time close stays for closures without cc, helpers and unchecked callbacks. Watchdog handlers
get `ClockCtx[E]` (between `Ctx` and `PhysicalCtx`: physical time, no `checkDeadline` /
`updateDeadline`) and effects typed `Action[?]`; rules `WatchdogHandlerEffectNotActionRejected`,
`WatchdogHandlerDeadlineRejected`. Upstream (`CWatchdogGenerator`) also allows mode effects in a
handler: listed as a deviation. `HandlerCtx.no(...)` stays for the untyped paths.

Gotchas: unstable prefixes (`b(i).in`) keep a dealiasable member (`Up`) but not a bound on
`Owner`; refinements must be spelled inline in `Channels.apply`; aliases named `Source`/`Parent`
in `Reactor` shadow user classes. Explicit child field types drop `Enclosing`.

## See Also

- [Safe Mode and Capture Checking](../scala/safe-mode-and-capture-checking.md)
- [Ports as Capabilities](../scala/ports-as-capabilities.md): alternative to `Ctx[E]`, capture set as effect set (research, 2026-12-19; became `reactors.cap`)
- [Scala 3 Features for a Reactor DSL](../scala/scala3-features-for-reactor-dsl.md)
- [Scala Design Options](scala-design-options.md)
- [Runtime Implementation](runtime-implementation.md)
- [Determinate vs Deterministic](../determinism/determinate-vs-deterministic.md)
- [Deterministic Supervision](deterministic-supervision.md)
