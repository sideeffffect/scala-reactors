# Literature Examples (`literature-zio`)

> Sources: LF playground (lf-lang/playground-lingua-franca) and lfc tests, collected 2026-12-19; LF handbook pages "Superdense Time", "Causality Loops", "Deadlines"; papers cited per example; first-hand implementation and tests, 2026-12-19; migration to the functional DSL, 2026-12-29
> Raw: [ReflexGame](../../raw/lingua-franca/2026-12-19-playground-reflex-game.md); [CarBrake](../../raw/lingua-franca/2026-12-19-playground-car-brake.md); [TrainDoor](../../raw/lingua-franca/2026-12-19-playground-train-door.md); [Deadlines](../../raw/lingua-franca/2026-12-19-playground-deadlines.md); [Watchdog](../../raw/lingua-franca/2026-12-19-playground-watchdog.md); [Simultaneity](../../raw/lingua-franca/2026-12-19-playground-simultaneity.md); [Zero-delay cycles](../../raw/lingua-franca/2026-12-19-playground-zero-delay-cycles.md); [CAL](../../raw/lingua-franca/2026-12-19-playground-cal.md); [HeartbeatBully](../../raw/lingua-franca/2026-12-19-playground-heartbeat-bully.md); [Furuta pendulum](../../raw/lingua-franca/2026-12-19-playground-furuta-pendulum.md); [lfc ModalActions](../../raw/lingua-franca/2026-12-19-lfc-test-modal-actions.md)

## Overview

The module `literature-zio` holds 13 usage examples from the reactor literature, written by hand
with the Scala DSL and run on the zio-blocks runtime. Each example is one package
`literature.<name>` with a `README.md` (source, concept, Mermaid diagrams, expected trace,
reasons, deviations), a munit suite and an `@main`. The index is
`modules/literature-zio/README.md`. The 131 LF programs of `examples-common` are generated code;
this module shows the DSL as a person writes it.

## Examples and code

| Package | Source | Main symbols (`modules/literature-zio/src/literature/...`) |
|---------|--------|-------------------------------------------------------------|
| `relay` | TECS 2021, Fig. 2, 7, 8 | `relay/Relay.scala`: `X`, `SwappedX`, `Relay`, `Y`, `Composite` |
| `bank` | Menard et al., deterministic actors | `bank/Bank.scala`: `Account`, `User`, `ProxyDelay`, `Simple`, `WithProxy` |
| `simultaneity` | LF handbook "Superdense Time" | `simultaneity/Simultaneity.scala`: `Simultaneity`, `Microsteps`, `NotSimultaneous` |
| `causality` | LF handbook "Causality Loops" | `causality/Causality.scala`: `loop`, `delayed`, `reordered` |
| `modal` | lfc test `ModalActions` | `modal/Modal.scala`: `Modal`, `ModalActions` |
| `bully` | playground `HeartbeatBully` | `bully/HeartbeatBully.scala`: `Node`, `HeartbeatBully` |
| `reflex` | playground `ReflexGame` | `reflex/ReflexGame.scala`: `RandomSource`, `User`, `GetUserInput`, `ReflexGame` |
| `deadlines` | handbook, playground | `deadlines/Deadlines.scala`: `WithDeadline`, `DeadlineTest`, `PeriodicDeadline` |
| `traindoor` | playground `TrainDoor` | `traindoor/TrainDoor.scala`: `TrainDoorSimplest`, `TrainDoorWithDeadlines` |
| `watchdog` | Asch et al., Fig. 3 | `watchdog/Watchdog.scala`: `SometimesSlowSource`, `Watcher`, `WatchdogDemo` |
| `cal` | CAL theorem, playground | `cal/Cal.scala`: `Sense`, `Process`, `Actuate`, `Cal` |
| `aircraftdoor` | decentralized coordination papers | `aircraftdoor/AircraftDoor.scala`: `Door`, `Camera`, `AircraftDoor` |
| `carbrake` | playground `CarBrake` 1–3 | `carbrake/CarBrake.scala`: `Timing`, `Wiring`, `Braking`, `CarBrake` |

Helpers: `Run.scala`, object `Run` (`fast`, `realTime`, `interactive`, `federation`, `print`);
`Spend.scala`, `spend(d)` (a body takes `d` of physical time).

## Decisions

- **Not a feature.** The 1:1:1 rule ([Allium Features](allium-features.md)) is for runtime
  behaviour. This module adds none; it is documentation that uses existing features. So it has no
  Allium spec and no Gherkin scenarios.
- **ZIO family only.** A module depends on one family; the user asked for the ZIO DSL. The code
  uses only the shared DSL, so a `literature-typelevel` twin would need only a new `Run`.
- **`log` output ports, not `println`.** Tests read `RunResult.valuesOf("main.x.log")`. Federated
  ports also start with `main.`. Safe mode will make a `println` in a body a compile error
  ([Functional DSL with a Capability Layer](functional-capability-layer.md), E3).
- **Fast mode** where physical time does not matter; real time, `interactive` or `federation`
  only where the example is about physical time.
- **Mains are `<name>Main`.** `@main def relay()` next to `class Relay` warns (names differ only
  in case) and `-Werror` fails the build.
- `Deadline` is renamed `WithDeadline`: `reactors.Deadline` exists.
- **Functional DSL (2026-12-29).** All examples use the definition style of the
  [Migration Guide](functional-dsl-migration.md): elements as `val`s, listed in overridden members,
  one `Rec` state per reactor, pure `(S, View) => (S, Effects)` bodies, `mode = Some(m)` instead of
  `inMode`. `relay/Relay.scala` is the reference example.
- **Body time is a platform cost; no example body is impure (2026-12-29).** The physical run time
  of a body (vision analysis, CAL latency, slow startup, slow source) is the subject of the
  aircraft door, CAL, car brake, deadline and watchdog examples. It is not code in the body: each
  example names the slow reaction (`.named`) and gives its cost with the run, `Run.costs("main.v.vision"
  -> 50.ms, ...)` (`modules/literature-zio/src/literature/Run.scala`), which is a
  `BodyTime.Virtual` that runtime-zio takes (`Runtime.run(main, cfg, bodyTime)`,
  `start`, `runFederation`) and waits on the real clock (for example `CarBrakeCosts.analysis(tm)` in
  the car brake federation). `literature.spend` is gone. Console output is the driver's job:
  `ReflexGame` bodies write only to the `g.log` port, and the interactive main prints it through a
  `Runtime.Watch` (`Runtime.start(main, cfg, bodyTime, watch)`). Since 2026-12-30 (design step 6)
  each `X.scala` holds only reactors, on the typed builder, capture-checked and in safe mode; the
  `@main`, costs (`*Costs`), threads and console sources (`keyboard`, `pedalPresses`) are in a
  non-cc `XMain.scala`, and a reactor takes such a source as a parameter. See
  [Migration Guide](functional-dsl-migration.md), "`sleep` replacement".
- **Pure random source.** `RandomSource` keeps a SplitMix64 seed in its state instead of a mutable
  `scala.util.Random`.
- **Physical sources are values.** The car brake pedal (`pedalPresses`) and the reflex keyboard
  (`keyboard`) are `Source` values on their `PhysicalAction`. The pedal times its presses from
  `PhysicalHandle.startTime`, added to `core` for this (a source had no way to know the start
  time, which the old startup reaction read).

## Findings

- **Watchdog: follow the paper, not the playground.** The playground version schedules a logical
  action from the watchdog handler. Our watchdog expires at `(expiration, 0)`
  ([Watchdogs](../../features/014-watchdogs/014-watchdogs.md), as reactor-c's generated code), so the
  checker saw value 5 before the backup 4. Asch et al. Fig. 3 sends the backup in the watchdog
  reaction itself, at the expiration tag; then the order is right.
- **Bully is not federated.** The playground `HeartbeatBully` is a federation of a bank; our
  `link` does not take banks. Here it is a plain `bank` with
  `(nodes.ports(_.out) ~> interleaved(nodes.ports(_.in))).after(period)`. Open: `link` for
  banks.
- **Starvation adds a microstep.** `Microsteps` ends at `Tag(0, 5)`: shutdown runs one microstep
  after the last event, as in reactor-c.
- **What checks an example.** Scala types: port value types. `Assembly.of`, at program start:
  causality loops, one driver per channel, trigger/source/effect scopes, connection directions,
  one initial mode, watchdog effects. A write to an undeclared effect fails at run time; the
  capability layer makes it a compile error ([Functional DSL with a Capability Layer](functional-capability-layer.md), E2). A
  width mismatch is only a warning (lfc too): channels pair from the start (`zip`, or repeated
  for iterated connections) and the rest stay unconnected; deterministic, no crash, but a silent
  logic bug. `AssemblySuite` (`modules/literature-zio/test/src/literature/AssemblySuite.scala`)
  requires zero warnings for every example. Feature 027 (`EveryLfFileValidates`) requires the same for the 131 LF
  examples (all clean on 2026-12-19, checked with `lfs check`, which exits 0 on warnings). The LF `Validator` adds only checks of LF text
  (names, imports, target, time units) on top of the same assembly, so it adds nothing for DSL
  programs; a construction cycle fails every test at start (stack overflow).
- **Causality errors are `AssemblyError`**, with the reaction cycle in the message.
- **Cold JVM.** The first real-time tag was 31 ms late cold, 3 ms warm, and over 100 ms with 12
  JVMs starting at once. Timing suites do a warm-up run and scale times (×4 CAL, ×10 deadlines,
  car brake). See [Scala Implementation Gotchas](../scala/implementation-gotchas.md), "JVM
  warm-up".
- **Name clash with `reactors.Source`.** A class `Source` in the same package as a call
  `Source(...)` is an error with `import reactors.*` ("constructor proxy ... shadows outer
  reference"); `simultaneity` keeps the LF name with `import reactors.{Source as _, *}`.
- **`-Wsafe-init` in munit suites.** A `test(...)` closure that calls a member, registered before a
  later `val` of the suite, warns (the closure leaks a partly initialized `this`). Declare the
  suite's `val`s before the first `test`.
- **Reading stdin.** A thread that loops on `System.in.read()` must stop at -1, or it schedules
  EOF in a tight loop (`ReflexGame` `User`).
- **Conjecture, not verified:** the ZIO runtime runs blocking reaction bodies (`spend`) on the
  common pool, so parallel suites with blocking bodies may contend.
- Upstream mismatch: the playground CarBrake README says the `after` delay is 10 ms; `CarBrake3.lf`
  uses 20 ms. The code follows the `.lf` file.

## Port to the safe DSL

The examples were written on `main` against the old DSL, while this branch made the DSL safe
([Safe Scala for scala-reactors](safe-scala-for-reactors.md)). The merge broke 36 call sites. The
port kept every test expectation; what each example needed:

| Example | Change | Rule |
|---------|--------|------|
| `aircraftdoor`, `cal`, `carbrake`, `deadlines`, `watchdog` | `.withPhysicalTime` on each reaction that calls `sleep` or reads physical time | physical time needs `ClockCtx` |
| `deadlines` | `physicalNow - startTime` became `physicalElapsed` | `PhysicalTime` is opaque; minus a raw `Long` does not compile |
| `bank`, `bully` | helpers take `(using Ctx[log.type])`, `(using Ctx[out.Key])`, not `ReactionContext` | a helper names the effects it writes |
| `bully`, `traindoor` | `enum Kind`, `enum Command` `derives CanEqual` | `==` under `strictEquality` inside a body |
| `reflex` | `Random` state became `uses[Rng]` + `Rng.nextLong()`; the seed moved from the reactor to `Run.interactive(..., seed)` (`RunConfig.seed`); echo is `uses[Io]` + `Io.println`; the stdin thread is `physicalSource(key)` | `BodyCheck` rejects `Random`, `println`, `Thread` |
| `carbrake` | the pedal thread is `physicalSource(pedal)`; it reads the start time from its handle | `BodyCheck` rejects `Thread` |

**Finding: a physical source needs the start time.** First the pedal thread timed its presses
from its own start. In a federation the startup reaction (which starts the thread) ran about 60 ms
after the start time, so each press came about 60 ms late. Under parallel test load the press
then fell after the frame analysis, and the "every pedal deadline is missed" test failed. Fix in
core: `PhysicalHandle.startTime` (`modules/core/src/reactors/Context.scala`, implemented in
`Engine.scala` `handleOf`), LF `lf_time_start()`, which reactor-c lets any thread call. With it the
presses land at 540, 870 and 1200 ms, as designed. Feature 007 rule `OutsideReadsStartTime`
(spec, [document](../../features/007-physical-actions/007-physical-actions.md) "Start time for source threads",
and a scenario on both families) covers it. The handle's start time is wall-clock ns since the
epoch (`Engine.wallNanos`), not `System.nanoTime`: compare it with `System.currentTimeMillis`.

**Gotcha:** after the core change, an incremental `./mill core.compile` reported 10
capture-checking errors in unchanged code of `Engine.scala` ("capability `m.rd` cannot flow into
capture set {}"). `./mill clean core` fixed them: stale class files, see
[Scala Project Setup](../scala/project-setup.md).

## See Also

- [Runtime Implementation](runtime-implementation.md)
- [Functional DSL and Model: Review and Proposal](functional-dsl-proposal.md): the relay example shows the registration style the review criticizes
- [Federation Implementation](federation-implementation.md)
- [Deflake Real-Time Scenarios](../skills/deflake-real-time-scenarios.md)
- [Scala Project Setup](../scala/project-setup.md)
