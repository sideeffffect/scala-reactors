# The Capability DSL (`reactors.cap`)

> Sources: first-hand implementation and compile probes on the Scala nightly 3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY (phases 2a, 2b and 3 of the capability redesign), 2026-12-19
> Raw: [Phase 2a probes and experiments](../../raw/scala/2026-12-19-phase2a-cap-dsl.md); [Phase 2b probes and compiler findings](../../raw/scala/2026-12-19-phase2b-cap-dsl.md); [Port of core to the nightly](../../raw/scala/2026-12-19-nightly-port-of-core.md); [Phase 3: port of all users](../../raw/scala/2026-12-19-phase3-port.md)

## Overview

> **Historical since 2026-12-29.** `reactors.cap` was deleted when `main` (functional DSL, PR #10) was merged into PR #8. Its imperative bodies broke the rule "functional core, no magic". The capture-set idea (declaration = capture set of the body) lives on in the functional DSL: see [Functional DSL with a Capability Layer](../project/functional-capability-layer.md). The code is in git history at 74d3e2c.

`reactors.cap` is the reactor DSL of the [capability redesign](../project/capability-redesign.md).
Since phase 3 (2026-12-19) it is the only DSL: the LF generator emits it, every example, test and
feature step uses it, and the old `Ctx[E]` DSL and the `capports` prototype are deleted. Features
034 (safe DSL) and 035 (effect capabilities) specify it; the 1:1:1 refresh of the other features
comes in phase 4.
It runs on the unchanged engine: each `cap.Reactor` owns an adapter
`Shell extends reactors.Reactor` (`modules/core/src/reactors/cap/Reactor.scala`, `Shell`) that
forwards to the protected core declarations. `Program.of(main).root` freezes the top reactor
(phase 2b) and gives the core reactor for the runtimes (`reactors.typelevel.Runtime.run`,
`reactors.zio.Runtime.run`).

## API in one example

```scala
import reactors.cap.*

final class Doubler extends Reactor:
  val in = input[Int]
  val out = output[Int]
  val n = state(0)
  reaction(in).effects(out).writes(n) {          // body: (Ctx, Uses[Any], CanThrow[Nothing]) ?->{in.rd, out, n} Unit
    n.set(n.get + 1)
    out.set(Doubler.twice(in.get))                // helper in the companion, not a method of Doubler
  }
  reaction(shutdown).reads(n).effects(out) { out.set(-n.get) }
object Doubler:
  def twice(v: Int): Int = v * 2

final class Main extends Reactor:
  val d: Doubler^ = child(Doubler())             // explicit type: inferred ^{any.rd} fails across files
  val t = timer(Duration.Zero, 10.ms)
  val shown = output[String]
  val up = initialMode
  val down = mode
  reaction(d.out).effects(shown).uses[Io] { shown.set(s"${d.out.get}"); Io.println(d.out.get) }
  reaction(t).effects(shown).withPhysicalTime { shown.set("x") }.deadline(1.sec) { shown.set("late") }
  inMode(up)                                      // statement form: declarations below belong to `up`
  reaction(t).effects(down.reset) { down.reset.set() }
  inMode(down)
  reaction(t).effects(up.history) { up.history.set() }
  noMode()
```

## Design

| Concept | Code (`modules/core/src/reactors/cap/`) | Notes |
|---|---|---|
| Elements are capabilities | `Elements.scala`: `Element extends caps.Mutable`; `Port`, `Input`, `Output`, `Action`, `LogicalAction`, `PhysicalAction`, `Timer`, `Builtin`, `Watchdog`, `Mode`, `Transition`, `State`, `Supervisor` | Reads are normal methods, writes `update def` (`set`, `give`, `schedule`, `start`, `modify`) |
| Explicit capture set | `Builders.scala`: `ReactionBuilder[C^, K, U, X, O]` | `reaction(t...)` starts with `{t.rd}`; `.sources(s)` adds `s.rd`, `.effects(e)` adds `e`, `.reads(s)` adds `s.rd`, `.writes(s)` adds `s`. Never inferred |
| State per reaction | `ReactionBuilder.reads` / `writes`, `State.Of[T, R]` | Deviation from LF (state is reactor-wide there); `O` = owner type, so another reactor's state is rejected |
| Contexts | `Contexts.scala`: `Context[+K]` with markers `Logical`, `Clock`, `Physical`; aliases `Ctx`, `ClockCtx`, `PhysicalCtx`; clock ops in `object Context` | `withPhysicalTime` / `physicalReaction` set `K = Physical`; watchdog handler: `ClockCtx` (no deadline ops); deadline/tardy handler: `(PhysicalCtx, Uses[U])` |
| Effects | `Contexts.scala`: `Uses[+V]`, markers `Io`, `Rng`, `Uses.Kind`; `object Io`, `object Rng` | `.uses[Io]` / `.uses[Rng]` → `Uses[U & V]`; `Io.println(using Uses[Io])`; seeded `Rng` and `IoDriver` from core |
| Checked exceptions | `ReactionBuilder.throws[X]` | Body gets `CanThrow[X]` as the third (uncurried) context parameter |
| Messages | `Port.get`, `Port.take(using Ctx, Copy[T])`, `Output.give(consume v)` | `give` then use is rejected only with `separationChecking` |
| Modes | `Reactor.inMode(m)`, `noMode()`; core `Reactor.declareInMode` | Statement form: inside a by-name block, fields are seen `.rd` |
| Watchdogs, supervision | `Reactor.watchdog(timeout)` → `WatchdogBuilder`; `Reactor.supervise(strategy, c1..c3)` → `Supervisor` with `faults` action | |
| Physical sources | `Reactor.physicalSource(a)(start)` | Daemon thread at startup, schedules through `PhysicalHandle` |
| Runtime bridge | `Decl.body` (`unsafeAssumePure` on `rc => body(using ...)`), `Decl.live` | One run-time object `Live` implements every context |

## Why one parameter per context, with marker type arguments

- `(Ctx & Io) ?-> Unit` is unsound: the capture set of an intersection is the meet, so a closure
  over the context passes for pure and escapes (probe Q6 in the raw file). So `Uses[U]` and
  `CanThrow[X]` are separate parameters.
- A type parameter `P` instantiated with `Ctx` gets a fresh root in the builder's result type,
  and then every body "captures any" (Q7). Marker type arguments of one concrete capability class
  (`Context[K]`, `Uses[U]`) avoid it (Q8).
- `uses` as capture-set classifiers (`any.only[Io]`) or global capability objects fail (Q2–Q4).

## Determinism: who checks what

| Source of nondeterminism | Checked by |
|---|---|
| `println`, files, sockets, `System.nanoTime`, `Thread`, `Future`, `UUID.randomUUID`, mutable collections | Safe mode (`language.experimental.safe`) |
| `scala.util.Random`, `java.time.*.now()` (safe mode allows them) | `BodyCheck.inspect(body, ())` in the `inline apply` of every builder: "nondeterministic reaction body" |
| Direct I/O when the user file is not in safe mode | `BodyCheck`: "external I/O in a reaction body" |
| Undeclared reads/writes, other reactors' elements, own methods | Capture checking (explicit `C`) |
| Context escape | Capture checking; `LiveContext` stays at run time in core |

## Misuse → compile error (tested in `CapDslCompileSuite`)

| Misuse | Error text (fragment) |
|---|---|
| Undeclared write / read | "Reference \`R.this.y\` is not included in the allowed capture set {R.this.a.rd, R.this.x}" |
| Write to a trigger or source | same, with `.rd` in the set |
| Undeclared state / write to `reads` state | same |
| Another reactor's state | "Required: reactors.cap.State[?]{type Owner = (Top.this : Top)}" |
| Call own method from a body | "Reference \`R.this.rd\` is not included ..." |
| Element op outside a body | "this needs a reaction context" |
| Helper that needs a stronger context kind (`using PhysicalCtx` from a logical body) | "this needs a reaction context: call it inside a reaction body that gives Context[reactors.cap.Physical] (...)" (034 `ContextKindRejected`) |
| Context escape (all five context kinds) | "Found: () ->{c} reactors.Tag" and similar |
| `physicalNow` without `withPhysicalTime` | "physical time needs \`withPhysicalTime\` (or \`physicalReaction\`) on the reaction builder" |
| `checkDeadline` in a watchdog | "deadline operations need \`withPhysicalTime\` ...; a watchdog handler has none" |
| `Io.println` without `uses[Io]` | "I/O needs \`uses[Io]\` on the reaction builder" |
| `uses[String]` | "String is not an effect capability" |
| Mutate a received message (`sep`) | "is not included in the allowed capture set {A.this.in.rd}" |
| Use after `give` (`sep`) | "Separation failure: Illegal access to (c : Array[Int]^), which was passed as a consume parameter to method give" |
| `par` of two writers of one port (`sep`) | "The two sets overlap at               : {R.this.x}" |
| `par` of a write and a read of one state (`sep`) | "Footprint set of second argument      : {R.this.t.rd, R.this.n.rd}" |
| `par` of a split channel and `all` (`sep`) | "The two sets overlap at               : {R.this.s.c0}" |
| Whole multiport after `split2` (`sep`) | "which was passed as a consume parameter to method split2" |
| `split2` twice (`sep`) | "Illegal access to (R.this.m : ...MultiOutput[Int]^), which was passed as a consume parameter to method split2" |
| Use after `Mut.delete` (`sep`) | "Illegal access to w.in.rd, which was passed as a consume parameter to method delete" |
| `Mut.create` in a reaction | "this needs a mutation context: call it inside a \`mutation\` body" |
| Undeclared change in a mutation | "Reference \`R.this.w0.out.rd\` is not included in the allowed capture set {R.this.startup.rd}" |
| `Program.of(main)` twice / use after (`sep`) | "Illegal access to (main : R^), which was passed as a consume parameter to method of" |
| Bank selector of a non-port field | "i is not an input port" |
| Two views of one bank port (build time) | "already has a view; keep it in a val" |
| `par` overlap without separation checking (assembly) | "par: ... are not separate" |

## Phase 2b: split views, banks, `par`, mutations, freeze

```scala
import language.experimental.separationChecking

final class Fan extends Reactor:
  val t = timer(Duration.Zero, 1.ms)
  val out = multiOutput[Int](3).split3()           // consumes the multiport: c0, c1, c2, all
  val n0 = state(0); val n1 = state(0); val n2 = state(0)
  par(                                             // compile-time: arguments must be separate
    reaction(t).effects(out.c0).writes(n0) { n0.modify(_ + 1); out.c0.set(n0.get) },
    reaction(t).effects(out.c1).writes(n1) { n1.modify(_ + 10); out.c1.set(n1.get) },
    reaction(t).effects(out.c2).writes(n2) { n2.modify(_ + 100); out.c2.set(n2.get) })

final class Farm extends Reactor:
  val ws = bank(2)(i => Worker(i))
  val ins = ws.inputs[Worker](_.in).split2()       // macro selector; one view per port
  val outs = ws.outputs[Worker](_.out)             // whole multiport, one capability
  ...

final class Spawner extends Reactor:
  val src: Ticks^ = child(Ticks())
  val relay: Worker^ = child(Worker(1))
  mutation(startup).changes(src.out, relay.in) {   // Mut context, declared changes
    val w = Mut.create("w", Worker(0))             // fresh child, R^{r}
    Mut.connect(src.out, w.in); Mut.connect(w.out, relay.in)
    Mut.delete(w)                                  // consume: w is gone; w.in later is an error
  }

val p = Program.of(Spawner())                      // consume: the builder is frozen
```

- **Split views.** `Multiport[T]` (`MultiInput`, `MultiOutput`) is one capability. The
  extensions `split2()`/`split3()`/`split4()` take it `consume` and give `Split2..4` with one
  fresh `Port` per channel (`c0`...) and `all: Multiport[T]^{c0, c1, ...}` for a reaction that
  needs the whole width. Splitting is an extension, not a `consume def` (F7), and must happen at
  creation (F3).
- **Banks.** `bank(n)(i => R(i))` gives a non-generic `Bank` (F6). `ws.inputs[R](_.field)` is a
  `transparent inline` macro (`reactors.BankSelect` in `Meta.scala`) that emits
  `ws.inputsNamed[T]("R", "field")`: a fresh `MultiInput[T]` over the field of every member. A
  second view of one port throws when the program is built ("already has a view; keep it in a
  val"); a non-port field is a compile error.
- **`par(r1, ..., r4)`.** Arguments are `Reaction[?, ?]^`; the result of a builder is
  `Reaction[C, U]^{C}`. Separation checking rejects two arguments that write one element or a
  write plus a `.rd`. `par` also marks a group: the assembly drops the order edges inside it and
  rejects an overlap when separation checking is off ("par: ... are not separate").
- **Level-parallel.** Without `par`, two "plain" reactions of one reactor (declared state, no
  mutation, throws, deadline, physical) with disjoint footprints also lose their order edge.
  See [Level-Parallel Assembly](../scheduling/level-parallel-footprints.md).
- **Mutations.** `mutation(triggers).effects(...).reads/writes(...).changes(x1, ...)` gives a body
  `(Context, Mut) ?->{C} Unit`. `Mut.create`, `Mut.connect`, `Mut.disconnect`,
  `Mut.delete(consume r)` (locals) and `Mut.deleteChild(r)` (fields, F3) need `Mut`.
- **Freeze.** `Program.of(consume main)`. `Shell.frozenStatically` turns off the run-time
  "sealed" check: the compiler proves it.
- **Run-time checks removed for static reactions.** `Reaction.isStatic` (every cap reaction):
  the engine skips the per-access checks (read, write, schedule, state owner, Rng, Io, mode,
  watchdog) and the `LiveContext` wrapper. Dynamic reactions (`dynamicReaction`) and
  `connectDynamic` keep them. Since phase 3 the watchdog handler also skips its action and
  state-owner checks (handlers come only from this DSL).

## Phase 3: the only DSL

- **Package.** `reactors.cap` stays the DSL package; `import reactors.cap.*` is enough. The engine
  has the same names (`Reactor`, `Input`, `State`, `Action`), so a move to `reactors` would rename
  every engine type and every import, for no gain.
- **Static vs dynamic.** A static reaction (builder plus body) needs a capture-checked source
  (`import language.experimental.captureChecking`). A source without it uses
  `dynamicReaction().trigger(x).effects(es)`: the engine checks it at run time. Programs built
  from data (LF elaborated at run time, random networks) are dynamic.
- **Connections.** `connect` types only the values (`Ports[? <: T]` to `Ports[T]`). The direction,
  the level and federate boundaries are an assembly check ("cannot be a source here", "use
  `link`"); the old DSL had them in the types (034 rule `ConnectionLevelRejected` moved).
- **Time types.** `Duration` and `PhysicalTime` are type aliases plus `val`s for the companions,
  not `export`s: an exported opaque companion forwards its extension methods with the underlying
  type (P3-F16 in [Capture-Checking Compiler Issues](capture-checking-compiler-issues.md)).
- **BodyCheck.** The old declared-read check is gone (capture checking checks reads, also in
  helpers). It still rejects nondeterminism, external I/O, thread hand-off, the context as a value
  (`cap.Base`; an extension receiver is allowed), and the state of another reactor in a dynamic
  body.
- **Mutations** have `uses[V]` and `throws[X]`, as reactions.
- **Compile-time proofs.** Scenarios that proved a run-time error of a static access now prove a
  compile error, then run the dynamic form for the run-time check (002, 012, 014, 034, 035).

## Tests

- `modules/core/test/src/reactors/cap/CapDslSuite.scala`: programs from `CapPrograms.scala` run on
  the engine (`CapRun`): timers, children, connections, state, `uses[Io]`/`uses[Rng]`, actions,
  modes, checked exceptions under supervision, `give`/`take`, physical time, deadline, watchdog.
- `modules/core/test/src/reactors/cap/CapDslCompileSuite.scala`: 32 compile-fail/accept tests
  that compile snippets with the nightly and assert the error text.
- `modules/core/test/src/reactors/cap/CapDsl2bSuite.scala` (8 tests, programs in
  `CapPrograms2b.scala`): split multiport, bank, level-parallel, `par` overlap in the assembly,
  mutations, bank view and width errors.
- `modules/core/test/src/reactors/cap/CapDsl2bCompileSuite.scala`: 12 tests, the 2b rows above.
- `modules/crosscheck/test/src/crosscheck/CapDslRuntimeSuite.scala`: the same programs on
  Typelevel, zio-blocks and `CapRun`; port values and I/O output agree; the 2b programs with 1 and
  4 workers.

## Limits (phase 2a)

- Port direction and ownership in `connect` are checked at assembly time, not by the compiler.
- With capture checking only (no safe mode), an untracked mutable field (`ArrayBuffer`) can be
  written from a body; safe mode rejects it.
- Use after `give` needs `separationChecking`.
- Typer errors hide capture errors: fix those first.

## Limits (phase 2b, compiler findings F1–F7 in the [raw file](../../raw/scala/2026-12-19-phase2b-cap-dsl.md))

- F1: separation errors come only when capture checking is clean: one misuse per snippet.
- F2 ([scala/scala3#26586](https://github.com/scala/scala3/issues/26586), open): an explicit
  capture-set argument `make[{a.rd, x}]` fails → builders accumulate the set.
- F3 (related [#26665](https://github.com/scala/scala3/issues/26665), open): a field cannot be
  consumed in a class body → split at creation; `Mut.deleteChild` for child fields.
- F4: a non-path argument (`effects(v.all)` with a `def all`) loses interference → `all` is a val.
- F5: `w0.in` and `w1.in` of two instances overlap at the class field root → `par` over children's
  ports is rejected; use bank/split views, or no `par` (the assembly relaxes by footprint).
- F6 ([#22613](https://github.com/scala/scala3/issues/22613) item "type variables", open): a
  `Mutable` type argument becomes `R^{any.rd}` → non-generic `Bank`, macro selector.
- F7 ([#27533](https://github.com/scala/scala3/issues/27533), open): a second `consume def` that
  passes `this` fails → split as extensions with a `consume` parameter.
- `ws(i).out` is still not a path: index views come only through `split2..4` (width ≤ 4) or the
  whole multiport.
- A mutation that connects into an own output of its reactor fails in the core (two sources:
  the declared effect and the connection). Connect into a child instead.

## See Also

- [Capture-Checking Compiler Issues and Upstream Status](capture-checking-compiler-issues.md)
- [Capability Redesign](../project/capability-redesign.md)
- [Ports as Capabilities](ports-as-capabilities.md)
- [Safe Mode, Capture Checking and Related Safety Features](safe-mode-and-capture-checking.md)
- [Separation Checking in the Engine](engine-separation-checking.md)
- [Level-Parallel Assembly](../scheduling/level-parallel-footprints.md)
