# The Capability DSL (`reactors.cap`)

> Sources: first-hand implementation and compile probes on the Scala nightly 3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY (phase 2a of the capability redesign), 2026-12-19
> Raw: [Phase 2a probes and experiments](../../raw/scala/2026-12-19-phase2a-cap-dsl.md); [Port of core to the nightly](../../raw/scala/2026-12-19-nightly-port-of-core.md)

## Overview

`reactors.cap` is the reactor DSL of the [capability redesign](../project/capability-redesign.md).
Phase 2a puts it beside the old `Ctx[E]` DSL; phase 3 ports all users and deletes the old one.
It is not a user-facing feature yet, so it has no Allium spec (1:1:1 comes in phase 4).
It runs on the unchanged engine: each `cap.Reactor` owns an adapter
`Shell extends reactors.Reactor` (`modules/core/src/reactors/cap/Reactor.scala`, `Shell`) that
forwards to the protected core declarations. `Reactor.toCore(r)` gives the core reactor for the
runtimes (`reactors.typelevel.Runtime.run`, `reactors.zio.Runtime.run`).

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
| Context escape (all five context kinds) | "Found: () ->{c} reactors.Tag" and similar |
| `physicalNow` without `withPhysicalTime` | "physical time needs \`withPhysicalTime\` (or \`physicalReaction\`) on the reaction builder" |
| `checkDeadline` in a watchdog | "deadline operations need \`withPhysicalTime\` ...; a watchdog handler has none" |
| `Io.println` without `uses[Io]` | "I/O needs \`uses[Io]\` on the reaction builder" |
| `uses[String]` | "String is not an effect capability" |
| Mutate a received message (`sep`) | "is not included in the allowed capture set {A.this.in.rd}" |
| Use after `give` (`sep`) | "Separation failure: Illegal access to (c : Array[Int]^), which was passed as a consume parameter to method give" |

## Tests

- `modules/core/test/src/reactors/cap/CapDslSuite.scala`: programs from `CapPrograms.scala` run on
  the engine (`CapRun`): timers, children, connections, state, `uses[Io]`/`uses[Rng]`, actions,
  modes, checked exceptions under supervision, `give`/`take`, physical time, deadline, watchdog.
- `modules/core/test/src/reactors/cap/CapDslCompileSuite.scala`: 32 compile-fail/accept tests
  that compile snippets with the nightly and assert the error text.
- `modules/crosscheck/test/src/crosscheck/CapDslRuntimeSuite.scala`: the same programs on
  Typelevel, zio-blocks and `CapRun`; port values and I/O output agree.

## Limits (phase 2a)

- Port direction and ownership in `connect` are checked at assembly time, not by the compiler.
- With capture checking only (no safe mode), an untracked mutable field (`ArrayBuffer`) can be
  written from a body; safe mode rejects it.
- Use after `give` needs `separationChecking`.
- Typer errors hide capture errors: fix those first.
- Phase 2b: banks and multiports (split views), typed `par`, mutations (`fresh`/`consume`), the
  assembly that consumes the builder, removal of run-time checks the compiler proves.

## See Also

- [Capability Redesign](../project/capability-redesign.md)
- [Ports as Capabilities](ports-as-capabilities.md)
- [Safe Mode, Capture Checking and Related Safety Features](safe-mode-and-capture-checking.md)
- [Separation Checking in the Engine](engine-separation-checking.md)
