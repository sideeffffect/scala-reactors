# Safe Scala for scala-reactors: Research and Roadmap

> Sources: first-hand compile experiments against `modules/core` (8407a5f) and a model DSL, Scala 3.10.1 and 3.11.0-RC1 nightly, 2026-12-07; Scala 3 Reference (safe mode, capture checking), 2026; Odersky et al. (arXiv:2603.00991), 2026-03-01
> Raw: [Experiments](../../raw/scala/2026-12-07-safe-mode-reactor-dsl-experiments.md); [Safe mode reference](../../raw/scala/2026-02-24-scala3-ref-safe-mode.md); [SafeRefs source](../../raw/scala/2026-12-07-scala3-compiler-saferefs-source.md); [Safer agents paper](../../raw/scala/2026-03-01-arxiv-tracking-capabilities-for-safer-agents.md)

## Overview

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

## Misuse Today (what the runtime or nobody checks)

| Misuse | Today | Compile-time fix | Layer |
|--------|-------|------------------|-------|
| write an undeclared port, read an undeclared input, schedule an undeclared action, set an undeclared mode | `ReactorError` at run time (`Engine.scala`, `read`/`write`/... checks) | typed effect handles (match types, see [DSL features](../scala/scala3-features-for-reactor-dsl.md)), each handle a capability | 3 |
| read/write the `State` of another reactor | `ReactorError` at run time | state handle given only inside the owner's reactions | 3 |
| keep a `ReactionContext` (or a closure over it) after the reaction | **not detected**: writes go to the buffer of a finished reaction | capture checking on the DSL signatures (tested, E4) | 0 (runtime) + 2 |
| hidden state in a `var` of a reactor or a global `object` | allowed; a `var` is not reset on restart (supervision) and not exported to LF | safe mode rejects the `var` (tested, E3) | 1 |
| one mutable object shared by two reactors (race under parallel levels) | allowed | `separationChecking` + `consume` (tested, E8) | 4 |
| I/O, threads, `Future`, `println` in a reaction body | allowed | safe mode (tested, E1) | 1 |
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
that it calls.

## Decisions and Open Questions

- Conjecture: layers 0 and 1 are worth doing now; layer 2 after a decision on a second artifact.
- Open for the owner: is a second (`-experimental`) artifact acceptable? Should physical time be
  hidden from safe code or only from logical reactions?

## See Also

- [Safe Mode and Capture Checking](../scala/safe-mode-and-capture-checking.md)
- [Scala 3 Features for a Reactor DSL](../scala/scala3-features-for-reactor-dsl.md)
- [Scala Design Options](scala-design-options.md)
- [Runtime Implementation](runtime-implementation.md)
- [Determinate vs Deterministic](../determinism/determinate-vs-deterministic.md)
- [Deterministic Supervision](deterministic-supervision.md)
