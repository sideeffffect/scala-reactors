# Functional DSL: Migration Guide

> Sources: implementation of the functional model in `modules/core` on branch `feat/functional-dsl` (PR https://github.com/sideeffffect/scala-reactors/pull/10), 2026-12-29; decisions D1–D9 in [Functional DSL and Model](functional-dsl-proposal.md)
> Raw: none (own implementation)

## Overview

Status note (2026-12-30): the arguments form `Reaction[S](on = ..., effects = ...)`, `Reaction.mutation`,
`Reaction.declared` and `Watchdog.onExpiry` is **replaced by the typed builder** on PR
https://github.com/sideeffffect/scala-reactors/pull/8 and removed from `Model.scala`
([Functional Capability Layer](functional-capability-layer.md)). The text below is the record of
2026-12-29 and is not rewritten.

Status: **every module migrated (2026-12-29).** `./mill __.checkFormat` and `./mill __.test`
pass (both feature families 33/33 features, `crosscheck`, `literature-zio`, coverage gate). This
guide is the recipe that the migration followed and the reference for the old-to-new mapping.

The old DSL registered declarations by side effect (`reaction(...)`, `input[T]`, `state(...)`,
`child(...)`, `connect(...)` in the class body). The new DSL follows the AGENTS rule "functional
core, no magic":

- A reactor is an **immutable definition**. Its elements are plain values (`val in = Input[Int]`),
  and it **lists** them in members that it overrides (`override def inputs = Vector(in)`).
- State is **one immutable record** `S` per reactor (`modules/core/src/reactors/Rec.scala`, `Rec`).
- Bodies are **pure**: `(S, View) => (S, Effects)`. Mutations: `(S, View) => (S, Mutation[Any])`.
- Elaboration (`modules/core/src/reactors/Instance.scala`, `Elaborate`) turns the
  definition tree into an immutable `Instance`
  tree. Instances are identified by `Path`. Mutations and supervision change the `Instance` tree.
- Mutable state is only in kernels with a header comment: `Engine` (`Program`, `Coordinator`,
  `Scheduler`, `Buffer`), `StructureLog`, `LevelPool`, `FederateLink`, `Rti`,
  `InMemoryTransport`, the zio `TcpTransport`, and the local Kahn queues of `Dag`. All of them are
  `private[reactors]` (the zio `TcpTransport` `private[zio]`): the drivers in `reactors.typelevel`
  and `reactors.zio` and the test drivers in `reactors.features` use them. Users get
  `Transport.inMemory(...)`, `TcpTransport.resource(...)` and the zio `Runtime.rti(...)`, all
  typed by public interfaces (`Transport`, `Resource[Async[RtiEnd]]`; `Resource[Async[Unit]]` until 2027-01-02, ADR [0007](../../docs/adr/0007-let-the-resource-own-running-work.md)). Outside `core`, the
  remaining `var`s and builders are local to one tool run or driver loop and say why in a
  comment (LF parser `Cursor`, `Elaborator` (`private[tools]`; others call the pure
  `Elaborator.linearize`, `Elaborator.instantiate` and `Elaborator.assemble`, which return the
  result with its `Vector[Diagnostic]`), `ScalaGenerator.Gen`, `LfProgram`, `SupervisionLf.parse`,
  the zio `Driver`, JMH `@Param` fields). No tool keeps a dynamic scope in a `var`: the
  generator's federation context is the field `Scope.federates` (`None` outside a `federated
  reactor`), and the `Elaborator` passes the nesting `depth` as an argument of `instantiate`
  (limit 64). `Assembly` checks return their errors and warnings as
  values (folds), not builders. Public APIs expose no mutable type, except fresh wire bytes
  (`Codec.encode`/`decode`, `Frame.Msg` payload, `Frame.toBytes`, `Transport.framed`:
  `Array[Byte]`) and JVM entry points (`main(args: Array[String])`).

```mermaid
flowchart LR
  D[Reactor definition<br/>immutable values] -->|Elaborate| I[Instance tree<br/>Path, Members]
  I -->|Assembly.of| A[Assembly<br/>ports, levels, DAG]
  A -->|Engine.program| K[Scheduler kernel<br/>mutable, private]
  K -->|body: S, View| B[(S, Effects)]
  B --> K
  K -->|Mutation changes| R[Restructure<br/>new Instance tree]
  R --> A
```

## The reactor definition

Signatures (`modules/core/src/reactors/Model.scala`, `Reactor`):

```scala
trait Reactor:
  type S <: Rec
  def initial: S
  def onReset: S => S = identity            // LF `reset state` outside this reactor's own modes
  def inputs: Vector[PortDecl[?]]           // all members default to Vector.empty
  def outputs: Vector[PortDecl[?]]
  def timers: Vector[Timer]
  def actions: Vector[Action[?]]
  def watchdogs: Vector[Watchdog]
  def modes: Vector[Mode[S]]                 // onReset is checked against this reactor's S
  def children: Vector[Child[Reactor]]
  def connections: Vector[Connection]
  def reactions: Vector[Reaction[S]]         // order = priority
  def supervisors: Vector[Supervisor]
  def lfExtras: Vector[LfExtra]              // LF export only
  final val startup, shutdown, reset: Builtin
trait Stateless extends Reactor:            // type S = Rec; initial = Rec.empty
```

Rules:

1. An element is named by its `val` (`ValName`). Use `Input.named(...)`, `Timer.named(...)`, ...
   when the name is computed (generated code, random networks).
2. List every element. An element listed twice, or a definition used at two places, is an
   elaboration error. Equality of reactors is identity.
3. Give `Reaction[S](...)` an explicit `[S]` when a method follows (`.named`, `.tardy`,
   `.deadline`): the expected type does not reach through a call chain.
4. `override def reactions = Vector(...)` (no type) infers `S` from the parent type.

## State: `Rec` and `Rec.of`

```scala
final class Counter extends Reactor:
  type S <: Rec { val count: Int; def withCount(v: Int): S }
  def initial: S = Rec.of[S](count = 0)
```

- `Rec.of[S](f = v, ...)` is a macro: it checks every field of the structural bound of `S`
  (missing, extra, wrong type, given twice are compile errors).
- `s.count` reads; `s.withCount(v)` returns a new `S`.
- A direct self-reference in the bound works (`type S <: Rec { ...; def withX(v: T): S }`). For
  reuse, put the shape in an alias with a parameter: `type Shape[S] = Rec { ... }` and
  `type S <: Shape[S]` (see `DynamicBank.Shape`, test `Shapes`).
- A subclass refines the bound with more fields; keep `S` abstract in a class that a subclass
  may extend.

## Recipes: old to new

### Arguments form to typed builder (2026-12-30)

The arguments form in the tables below is removed. The typed builder replaces it:

| Arguments form (removed) | Typed builder |
|---|---|
| `Reaction[S](on = Vector(t), uses = Vector(u), effects = Vector(o))(body)` | `Reaction[S].on(t).uses(u).effects(o)(body)` |
| `Reaction[S](..., mode = Some(m), label = Some("r"))(body)` | `Reaction[S]....inMode(m).named("r")(body)` |
| `Reaction.mutation[S](on = Vector(t))(body)` | `Reaction[S].on(t).mutation(body)`; child ports it connects: `.connects(p)` |
| `Reaction.declared[S](on = Vector(t))` | `Reaction[S].on(t).declared` |
| `Reaction[S](...)(body).deadline(d)(h)` | `Reaction[S]....deadline(d)(h)(body)` (also `.deadlineHint(d)`, `.deadlineFault(d)`) |
| `Reaction[S](...)(body).tardy(h)` | `Reaction[S]....tardy(h)(body)` |
| `Watchdog(d, Vector(a)).onExpiry[S](h)` | `Watchdog(d).handler[S].effects(a)(h)` |
| (no form) | `.state[F]`: the body sees only the footprint `F`, a type constructor (`.state[X.Count]`, since 2026-12-30) |
| write `c.reactor.p` or `b(i).p` without a declaration | `.effects(c.reactor.p)`, `.effects(b)(_.p)` (also `.on`, `.uses`) |
| `Mutation.delete(c.reactor)` of a static child | `.deletes(c)` before `.mutation` |
| state field `Option[Worker]`, `Vector[Worker]` (reactors), `() => A` | `Option[Worker^{}]`, `Vector[Worker^{}]`, `() -> A` |
| `Reaction.of(...)` (tools) | stays, `private[reactors]`, only for the LF elaborator |

### Reactions

| Old | New |
|---|---|
| `reaction(in).effects(out)(out.set(in.get * 2))` | `Reaction[S](on = Vector(in), effects = Vector(out))((s, v) => (s, out := v.get(in) * 2))` |
| `reaction(t).uses(a).effects(o) { ... }` | `Reaction[S](on = Vector(t), uses = Vector(a), effects = Vector(o)) { (s, v) => ... }` |
| `.pure { v => (out := x) ++ (n := v(n) + 1) }` | the default form: `{ (s, v) => (s.withN(s.n + 1), out := x) }` |
| `count.update(_ + 1); out.set(count.get)` | `(s.withCount(s.count + 1), out := s.count + 1)` |
| `if c then out.set(x)` | `Effects.when(c)(out := x)` |
| `.named("r")` | `.named("r")` or `label = Some("r")` |
| `reaction(t)(())` | `Reaction[S](on = Vector(t))((s, _) => (s, Effects.none))` |
| reaction declaration without body | `Reaction.declared[S](on = ...)` |
| throw in a body | still allowed: a fault; the state change is lost (no undo machinery needed) |

`View` (`modules/core/src/reactors/Context.scala`) replaces the old
context functions: `v(port)` / `v.get(port)`, `v(action)`, `v.present(x)`, `v.values(multiport)`,
`v.presentChannels(m)`, `v.tag`, `v.elapsed`, `v.elapsedTag`, `v.startTime`, `v.physicalTime`,
`v.physicalNow`, `v.deadlineMissed`, `v.intendedTag(port)`.

`Effects` are values: `port := v`, `action.scheduled(v, extra)`, `wd.started(extra)`,
`wd.stopped`, `mode.reset.effect` / `mode.history.effect`, `Effects.stop`,
`Effects.updateDeadline(d)`, combined with `++` and `Effects.all`.

### Ports, multiports, banks

```scala
val in = Input[Int]; val out = Output[Int]
val ms = MultiPort.input[Int](4)                 // ms(i) is a channel
override def inputs = Vector(in, ms); override def outputs = Vector(out)
val b = Bank(3)(i => Worker(i))                  // b(i), b.ports(_.out), interleaved(b.ports(_.out))
```

### Timers and actions

| Old | New |
|---|---|
| `timer(off, per)` | `Timer(off, per)` (period zero: once) |
| `timer(20.ms)` | `Timer(20.ms)` |
| `logicalAction[Int](d)` | `LogicalAction[Int](minDelay = d)` |
| `a.schedule(v)` | `a.scheduled(v)` (an effect) |
| `physicalAction[T]` + a thread started in a body | `PhysicalAction[T](source = Some(Source.callback(h => { start(h); () => stop() })))` |

A physical source is data: the engine calls `start` with a `PhysicalHandle` when the reactor
starts (run start or creation by a mutation) and calls the returned stop function at the end of
the run or on deletion. Outside code can still push events with `Running.schedule(a, v, extra)`
of its runtime (`Engine.Program` is `private[reactors]`). `PhysicalHandle.startTime` (ns since the epoch) is the run's start time, for a source that
times its events from it (LF `lf_time_start()`; added 2026-12-29 for the car brake pedal of
`literature-zio`).

### Modes

```scala
val on  = Mode[S](initial = true)
val off = Mode[S](onReset = _.withCount(0))         // LF `reset state` of the mode
override def modes = Vector(on, off)
Reaction[S](on = Vector(t), effects = Vector(off.reset), mode = Some(on)) { (s, _) =>
  (s, off.reset.effect) }
```

Replace `inMode(m) { ... }` with `mode = Some(m)` on each reaction, timer, action, watchdog,
child (`Child(x, mode = Some(m))`) and connection (`c.within(m)`). History entry:
`m.history`. `Reactor.onReset` resets state of a reactor nested in a mode that is entered by
reset. `modes` is `Vector[Mode[S]]` (since 2026-12-29; it was `Vector[Mode[?]]`): a mode's
`onReset` must change this reactor's own `S`. Create modes with `Mode[S](...)` or
`Mode.named[S](...)`; `override def modes = Vector(a, b)` infers the type. The engine holds states
untyped and casts a mode to `Mode[Any]` when it applies `onReset`, as it does for reaction
bodies.

### Children and connections

| Old | New |
|---|---|
| `val c = child(Counter())` | `val c = Child(Counter())`; `override def children = Vector(c)` |
| `childNamed("x", R())` | `Child.named("x", R())` |
| `enclave(R())`, `enclaveNamed("r", R(), mw)` | `Child(R(), enclave = true, maxwait = mw)` |
| `c.out` | `c(_.out)` (or `c.reactor.out`) |
| `connect(a, b)` | `a ~> b` in `connections` |
| `connect(a, b, d)` | `(a ~> b).after(d)` |
| physical `~>` | `(a ~> b).asPhysical` |
| `(a)+ -> b` | `(a ~> b).asBroadcast` |
| `@allow(w)` | `.allowing(w)` |

### Deadlines and tardy messages

| Old | New |
|---|---|
| `.deadline(d)(handler)` | `.deadline(d)((s, v) => (s, ...))` |
| `.deadlineHint(d)`, `.deadlineFault(d)` | unchanged names, return copies |
| `lf_check_deadline(self, invoke)` | `v.deadlineMissed`; with invoke, call the handler from the body |
| `lf_update_deadline` | `Effects.updateDeadline(d)` |
| `.tardy(late.set(...))` | `.tardy((s, v) => (s, late := v.intendedTag(in).get.relativeTo(v.startTime)))` |

### Watchdogs

```scala
val wd = Watchdog(25.ms)                                   // no handler
val wd2 = Watchdog(5.ms, effects = Vector(a)).onExpiry[S]((s, v) => (s.withN(99), a.scheduled(())))
override def watchdogs = Vector(wd, wd2)
Reaction[S](on = Vector(startup), effects = Vector(wd))((s, _) => (s, wd.started()))
```

The handler is pure and gets the owner's state. A handler that throws is a fault; its state
change is lost.

### Supervisors

```scala
val sup = Supervisor(Strategy.oneForOne.watching(p(_.wd)), p, q)   // children are Child values
override def supervisors = Vector(sup)
Reaction[S](on = Vector(sup.faults), effects = Vector(log))((s, v) => (s, log := v.get(sup.faults)))
```

`sup.faults` is listed automatically (no entry in `actions`). `Directive.Switch(mode.reset)`
still works.

### Mutations

```scala
Reaction.mutation[S](on = Vector(t)) { (s, v) =>
  val m = for
    w <- Mutation.create(s"w${s.n}", Worker(s.n))
    _ <- Mutation.connect(src(_.out), w.in)
  yield w
  (s.withN(s.n + 1).withLast(Some(m.value)), m)
}
```

- Keep handles of created reactors in the state (`Option[Worker]`, `Vector[Worker]`), not in
  `Mutation.effects(state := ...)`.
- Delete a declared child with `Mutation.delete(c.reactor)`.
- A rejected mutation (for example a duplicate name) restores the state from before the body
  and, under a supervisor, is a `Crashed` fault.

### DynamicBank, enclaves, federates

- `DynamicBank[I, O](capacity, make)` is unchanged for users; its responders implement
  `Responder[O] with Stateless` (or a stateful reactor).
- A federation lists federates and links:

```scala
final class Fed(c: Coordination) extends Federation(c):
  val src = Federate(Source())
  val sink = Federate(Sink(), maxwait = Some(Duration.Zero))
  override def children = Vector(src, sink)
  override def connections = Vector(Federation.link(src.out(_.out), sink.in(_.in), after = Some(5.ms)))
```

`Federation.linkPhysical` replaces physical links. `onUnhandledFault` is a `Federate(...)`
argument.

### `sleep` replacement

`sleep` is removed: a pure body cannot wait. Execution time is a property of the platform:
`BodyTime.Virtual(cost: (String, Tag) => Duration)` gives each reaction (by fully qualified name
and relative tag) a virtual cost. The driver waits that long after the body, and
`View.physicalNow` returns the body start plus the cost. A scenario that needs "the body of `x`
takes 30 ms at 50 ms" now sets the cost function of the virtual test platform. No body calls
`Thread.sleep` any more (2026-12-29: `SupervisionPrograms.Slow` uses `Slow.cost`, the federation
and watchdog ports use costs too). Features whose scenarios used `sleep` changed their Allium
spec, document and `.feature` together when they moved to the cost function.

The cost also works on the real clock (2026-12-29): the driver really waits the cost after the
body. Where it is given:

- **runtime-zio**: `Runtime.run(main, cfg, bodyTime)`, `start(..., bodyTime)`,
  `runFederation(..., bodyTime = ...)`, `runFederate(..., bodyTime)`
  (`modules/runtime-zio/src/reactors/zio/Runtime.scala`, `Driver.withCosts`). One worker: each
  body waits its cost before the next body runs; more workers: a level waits its longest cost.
  runtime-typelevel: `runFederation`/`runFederate` take `bodyTime` too; `start(main, cfg,
  bodyTime)` stays `private[reactors]`.
- **literature-zio**: `Run.fast/realTime/federation(..., bodyTime)` and
  `Run.costs("main.v.vision" -> 50.ms, ...)`. Each example names the slow reaction (`.named`) and
  gives the cost in a `*Costs` object of its driver file `*Main.scala` (`AircraftDoorCosts.vision(d)`, `CalCosts.latency(l)`,
  `DeadlineTestCosts.work(d)`, `PeriodicDeadlineCosts.startup(d)`, `CarBrakeCosts.analysis(tm)`,
  `WatchdogDemoCosts.slowSource`, which uses the tag: every 2 s). `literature.spend` is gone.
  Gotcha: `Reaction(...)(body).named("x")` loses the expected type of the body (`S` becomes
  `Any`); write `Reaction[S](...)`.
- **LF**: reaction attribute `@wcet(5 ms)` or `@wcet(param)` (feature 023, rules
  `WcetIsBodyCost`, `BadWcetIsError`). The generator records `.withLfSource("wcet", src)` and
  gives the main object `cost(main)` (reaction fqn → time, a parameter read from the instance);
  the generated `main` passes `BodyTime.Virtual(cost(p))` to `LfMain`. Feature steps use
  `Examples.bodyTimeOf(file, main)` and `Family.runSync(main, cfg, bodyTime)`.
- **Watchdog handlers** take a cost too, keyed by the watchdog's fqn (`main.w.wd`). In real time
  the handler thread waits it out under the owner's lock (`Scheduler.handlerCost` in
  `modules/core/src/reactors/Engine.scala`), so the owner's reactions stay excluded as for a
  handler that computes; a handler that the loop claims blocks the loop the same way. Fast mode:
  no wait.
- **Feature steps**: `Family.runSync(main, cfg, bodyTime)`, `Family.runFederation(..., bodyTime)`
  and `Family.runFederationSync(..., bodyTime)`. `World.programBodyTime` feeds `runProgram`
  (`WatchdogSteps.Exclusive.cost`); `FederationSteps.customBodyTime` feeds the federation run and
  its twin, set from `FedPorts.Port.bodyTime` (`slowSend`, `busyWork`, `delayCost`,
  `slowHandler`). Other helpers: `Slow.cost` (core test), `BusyEmit.cost` (003),
  `EnclaveUpstream.costs` (015). Check a cost fqn once by logging the hits: a wrong fqn gives a
  silent zero cost.
- **Shared counters → trace order.** A body cannot bump an `AtomicInteger`; order checks read
  `RunResult.trace` instead (009 steps "at each of the tags, x runs before y", 016/017 step
  "federated reaction x runs before y at the tags ..."). Within one batch the trace lists
  reactions in priority order by construction, so this proves the plan, not the run order of
  the threads.
- **No impure test devices left (2026-12-29, review round 2).** The latches, the semaphore and the
  parked jitter that bodies used are gone:
  - Orderings that a `CountDownLatch` forced come from a body cost and are checked, not assumed:
    the sender writes `sent := v.physicalNow - v.startTime` (the end of its body), the receiver
    writes its physical time at the tag that matters (`began`, `ended` in a shutdown reaction), and
    the step checks `sent > began`. 013 and 015 (`SupervisionSteps.OnceHost`, 300 ms and 500 ms
    sender costs), 019 (`InterplaySteps.SlowGuardedPipeline`, 400 ms), 014
    (`WatchdogSteps.SlowElsewhere`, 300 ms: the loop claims a passed expiry before it begins a
    later tag, so the expiry tag does not depend on the handler thread). These run on the real
    clock with margins of 280 ms or more; a machine too loaded for that fails with a message that
    names both times.
  - The thread that drives a physical action learns "handled" from the driver's **watch** of
    port writes, not from the body: `Family.startSync(main, cfg, watch)`, on runtime-typelevel
    `Runtime.start(main, cfg, bodyTime, watch)` (new, same contract as runtime-zio's `Watch`).
  - Jitter is a real **pre-body park** of the kernel: `DeterminismSteps.jitter()` gives a
    `BodyTime.Jitter(park)` where a quarter of the (fqn, tag) pairs, hashed with a seed new per
    run, park the worker for up to 200 µs of real time. `Scheduler.runOne`
    (`modules/core/src/reactors/Engine.scala`) parks before the body, outside the owner's lock,
    also in fast mode; the body's physical time starts after the park. `Jitter` counts as real
    bodies (`Scheduler.realBodies`), so both families run the level on `LevelPool` workers (and
    typelevel on the enclave's own thread): parallel bodies start, overlap and end in a random
    order, as `RNet(spec, delay = realDelay)` did on origin/main. `RNode` has no `delay`
    parameter any more; the bodies stay pure.
  - Dead end (review round 4, 2026-12-29): a first version used a random `BodyTime.Virtual`
    cost. That does **not** perturb the interleaving. The cost is waited only after the body;
    typelevel then skips `LevelPool` (`realBodies` is false) and runs `parTraverseN`, body first;
    zio runs the level and sleeps once for its longest cost. So WorkerCountIrrelevant and
    RepeatedRunsAgree were weaker than on origin/main. Use `BodyTime.Jitter` for real races,
    `BodyTime.Virtual` only for modelled execution time.
  - Gotcha (fixed 2026-12-29): the virtual clock of the tests (both families) did **not** see
    the maxwait wake: the engine scheduled it on `Engine.watchdogTimer`, a real-clock thread, so
    under `VirtualClock` or `TestControl` an enclave with maxwait started its tag only when
    another event moved the clock (a first try put the receiver's 50 ms tick at 130 ms, the end
    of the sender's cost). Fix: `Platform.wakeAfter(ns)(f)` (default `Engine.watchdogTimer`);
    `Coordinator.maxwaitPassed`, `Coordinator.arm` (link maxwait) and the per-level link wait of
    `Scheduler.ready` use it. Typelevel: `IO.sleep` through the run's `Dispatcher` (follows
    `TestControl`); `VirtualClock`: a timed queue whose earliest time joins the next clock jump.
    The 013 Tardy and 015 MessageCrosses scenarios run under the virtual clock now, with exact
    tags. Real-time watchdogs stay on `Engine.watchdogTimer` (their thread must not depend on a
    pool that a body may hold).
- **ZIO virtual clock** (`modules/features/test/src/reactors/features/VirtualTime.scala`): each
  enclave keeps its own busy-until time (a cost of one enclave no longer holds up the others), and
  a wake from another enclave counts as progress (else fast mode reports "waits forever").
- **Console output** of an interactive program is the driver's job: runtime-zio
  `Runtime.start(main, cfg, bodyTime, watch)` calls a `Runtime.Watch` with each port write when
  its level commits (`ReflexGame` prints `main.g.log`). Not for programs with mutations (port ids
  change).

## How tests drive and observe a run

- Build: `Assembly.of(main)` (checked) or `Assembly.lenient(main)`.
- Run: `runtime-typelevel` `Runtime.run(main, RunConfig(fast = true, timeout = Some(d)))`;
  `runFederation(fed, cfg)` for all federates in one JVM.
- Observe: `RunResult.trace` (relative tag, reaction fqn such as `main.c.reaction_1` or the
  label, port writes) and `RunResult.valuesOf("main.sink.seen")`. State is not observable
  from outside: write what a test must see to an output port.
- Drive physical actions: a `Source` on the action, or `Running.schedule` (test drivers in
  `reactors.features` may call `Engine.Program.schedule`).

## Lessons from the feature steps (M–Z, 2026-12-29)

Found while migrating `modules/features/test/src` files M–Z (modes, mutations, physical actions,
precedence, reactions, supervision, timers, watchdogs, warnings):

- **A body does not see its own writes.** `v.get(out)` on an effect returns the value of an
  earlier reaction at this tag. LF "write, then read back" becomes two reactions (feature 002,
  `ReactionSteps.Reads`).
- **A physical schedule from a body is at the body's end.** `a.scheduled(v)` is applied when the
  body returns: `physicalNow` = start + cost. "Sleep, schedule, sleep" becomes a reaction with
  cost d1 that schedules, then a second reaction with cost d2 (feature 007,
  `PhysicalActionSteps.PhysicalProbe`). Cost by fqn: `VirtualClockSteps.bodyCost`, passed as
  `Family.runVirtual(..., cost = ...)`.
- **"Cannot write another reactor's state" is a compile-time fact.** Test it with
  `scala.compiletime.testing.typeChecks` on a stateful parent (a positive control that returns
  its own `s`, and a body that returns `c.reactor.initial`). A `Stateless` parent is no test:
  its `S = Rec` accepts any child state.
- **Per-mode state with dynamic modes**: one field `counts: Map[String, Int]` and
  `Mode.named[S](name, initial, onReset)` per mode (`ModeSteps.ModeProbe`). A reactor nested in a
  mode resets through `Reactor.onReset` (`ModeUpstream.Counter`).
- **Mutation properties on the tree**: change an `Instance` directly (`Elaborate.tree` for a new
  child, `copy(connections = ...)`), then compare `Assembly.reassemble(cur, root, Set(Path.main))`
  with a checked `Assembly.ofInstance(root)` (`MutationSteps`, "reassembly equals a full
  assembly"). A rejected change keeps the old tree: no undo code.
- **Owner of a reaction**: `ReactionInfo.owner` (reactor id) and `asm.reactors(id)` (a `Path`);
  `ReactionInfo.fqn` and `ReactionInfo.index` (0-based) replace `reaction.fqn` and
  `reaction.index`. Owner of a mode: `asm.ownerOf(mode)`.
- **Name clash**: a local `class Source` shadows `reactors.Source`; create it with `new`.
- **Core fix**: a rejected `Mutation.delete` names the instance by its path
  (`main.h.w is not a child of main outside a bank`), as feature 012 expects; it printed the
  class name.

## Verification done (2026-12-29)

- `./mill core.compile`, `./mill core.test` (LevelPoolSuite, 7 tests), `./mill core.checkFormat`,
  `./mill core.test.checkFormat`, `./mill runtime-typelevel.compile + runtime-zio.compile`.
- Smoke runs with scala-cli on the runtime classpath: the interplay programs (pool, fickle,
  hatchery, crew, nursery, supervised bank) give the values in
  `features/019-feature-interplay/feature-interplay.feature`; 150 random networks
  (`RandomNetworks.genNet(8)`, seeds 1–150) equal the reference simulator, also with 4 workers
  and with a 1 s deadline; modes (reset with `onReset`, history), banks with a multiport,
  centralized and decentralized (real time) federations, and the cross-federate mutation
  rejection behave as specified.
- Integration (2026-12-29): `./mill __.reformat`, `./mill __.checkFormat`, `./mill __.test` all
  green: `features-typelevel` and `features-zio` 33/33 features, `crosscheck` 2/2,
  `literature-zio` 56 tests, `CoverageGateSuite`, `ObligationTagLintSuite`. Lessons:
  - `-Wsafe-init` rejects every Cucumber glue class (the DSL registers step closures in the
    constructor): `build.mill` silences that one message with
    `-Wconf:msg=Could not verify that the method argument is transitively initialized:s` in
    `FeaturesModule.test` and in `crosscheck.test` (whose `CrossGlue` is a glue class too).
  - The LF exporter can no longer read state declarations from a `Rec`; LF programs keep them in
    `LfExtra.State` (and the LF text of expressions in `LfExtra.Source`).
  - Core message fix: "cannot be a source here" names the port by its owner's path
    (`main.s.in`), as the destination message does (feature 003).
  - 019 `UnhandledFederateFaultStopsFederation` failed about 1 run in 20 in fast mode (1 in 100
    before the migration): a race in the test, not the engine. See
    [Deflake Real-Time Scenarios](../skills/deflake-real-time-scenarios.md).
- Closed point: `FedPrograms.Loop(Decentralized, maxwait = Some(1.ms))` in fast mode does not end
  within 60 s, but the old engine (`origin/main` e51f844) hangs the same way: a known, inherent
  deadlock of a zero-delay cycle between decentralized federates in fast mode, not a regression
  (evidence in [Federation Implementation](federation-implementation.md), Gotchas). The
  scenarios run that loop in real time, where it works.
- Feature 002: invariant `PureReactionsEqualImperativeOnes` removed (every body is pure since D6,
  so it was vacuous); `StateDeclared` again checks type name and initial source, through the
  generated `HelloWorld.lf` reactor (`LfExtra.State` and its initial `Rec`).
- Integrate round 2 (2026-12-29): `./mill __.reformat`, `./mill __.checkFormat`, `./mill __.test`.
  Two full runs failed in `literature-zio` `DeadlinesSuite` PeriodicDeadline (tag 600 missed its
  100 ms deadline). Cause: JVM warm-up, not the cost model. The first PeriodicDeadline run
  (3 workers) began tag (0, 0) 74 ms late on an idle machine and 247 ms late under load; the
  warm-up run in `beforeAll` used only `DeadlineTest`. Fix: `beforeAll` also runs
  PeriodicDeadline once. 5 of 5 runs then passed with 16 busy loops on 16 cores (before: 1 of 3
  failed). See [Scala Implementation Gotchas](../scala/implementation-gotchas.md), "JVM warm-up".
  The last impure LF bodies in scenarios (022 and 023 `{= wd.start() =}`) became
  `{= (s, _) => (s, wd.started()) =}` (D3).

## See Also

- [Functional DSL and Model: Review and Proposal](functional-dsl-proposal.md)
- [Runtime Implementation](runtime-implementation.md)
- [Allium features](allium-features.md)
