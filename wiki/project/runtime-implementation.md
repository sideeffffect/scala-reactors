# Runtime Implementation

> Sources: First-hand implementation and tests, 2026-12-02
> Raw: none (first-hand experience)

## Overview

The Scala 3 Reactor runtime lives in module `core` (package `reactors`). It is an embedded DSL
with run-time graph analysis (option A of [Design Options](scala-design-options.md)), with the
pure reaction form (option C) as the primary API. A program is a tree of `Reactor` objects.
`Assembly.of(main)` checks it and computes levels. `Runtime.run` executes it on cats-effect.
Tests: `core/test/src/reactors/RuntimeSuite.scala` (18), `StructureSuite.scala` (9) and the
property suites `NetworkPropertySuite.scala`, `ActionPropertySuite.scala`, `TimePropertySuite.scala`
([Property-Based Testing](../skills/property-based-testing.md)).

## DSL (`core/src/reactors/Model.scala`)

- `abstract class Reactor`. Members are created by protected builders in the class body:
  `input/output/multiInput/multiOutput`, `timer`, `logicalAction/physicalAction`, `state`,
  `param`, `child/bank`, `connect` (optional `after` delay), `connectPhysical`, `broadcast`,
  `connectAll`, `mode/initialMode`, `inMode(m){...}`, `reaction(triggers*)`, `method`,
  `preamble`. Names come from the enclosing `val` (macro `ValName`).
- Reaction forms:
  - imperative: `reaction(t).effects(out) { out.set(1) }`; the body is a context function
    `ReactionContext ?=> Unit`; the runtime checks that it only writes declared effects;
  - pure: `reaction(in).effects(out).pure { v => out := v(in).get * 2 }`; gets a read-only
    `View`, returns `Effects` (set port, schedule, set state, set mode, stop).
- Each reaction body keeps its **source text** (macro `SourceText.of`) for Scala→LF export.
- `Duration` is an opaque `Long` (ns) with `10.ms`, `1.sec`, ...; `Tag(time, microstep)`.
- After construction the reactor is **sealed**; builders then throw `ReactorError`.

## Assembly (`core/src/reactors/Assembly.scala`)

- Checks: one initial mode per modal reactor, port directions, connection widths (banks and
  multiports; mismatch is a warning, as in LF), at most one source per port, reaction refs.
- Precedence edges: reactions of the same reactor in declaration order (except across
  different modes); data edges from a writer to the readers of the connected port.
  Data edges use only **triggers and sources** (`depPorts`). Counting effects as reads gave a
  false causality loop between two reactions that write the same output.
- A reaction that reaches **its own** trigger through an undelayed connection (parent connects
  `e.out -> e.in`, reaction `(in) -> out`) is a causality loop. Before 2026-12-02 the code skipped
  all self edges and accepted it; the property tests found this. Only reading a port the reaction
  writes itself is exempt.
- Levels: Kahn's algorithm; on a cycle `findCycle` reports the loop path.
  Delayed and physical connections break edges. Deadlines are inferred backwards
  ([Precedence Graph](../reactors/precedence-graph.md)).

## Scheduler (`core/src/reactors/Runtime.scala`)

- `RunConfig(fast, timeout, keepalive, workers, trace)`. `fast = true` skips waits for physical
  time. `workers > 1` runs the reactions of one level in parallel (`IO.parTraverseN`), then
  commits their effects in reaction-id order, so traces do not depend on thread timing.
- Event queue: `TreeMap[Tag, LinkedHashMap[Key, Any]]`; keys are startup, timer, action,
  delayed edge, mode entry. One key per tag gives the LF rule "one value per action per tag".
- Actions follow the reactor-c rules for `min_delay`, `min_spacing` and the policies
  defer/drop/replace/update ([Actions and Timers](../reactors/actions-and-timers.md)).
  Physical actions are fed through a thread-safe inbox (`PhysicalHandle`, `Running.feed` for
  fs2 streams) and a `Deferred` wake signal.
- Ports are cleared per tag with an epoch counter. Last write in a tag wins.
- A delayed connection (`after d`) is flushed **once per tag at the end of the tag**, with the
  final value. Scheduling on every write piled up microsteps.
- Stop: `requestStop()` ends at the next microstep. With an empty queue and no `keepalive` the
  program stops (starvation) at `current.nextMicrostep`, which runs shutdown reactions.
- Modes: reset/history transitions; mode-local timers and actions are stashed while inactive;
  entry happens at `(t, m+1)`; startup reactions run on the first activation; reset reactions
  and reset state on reset entry; shutdown only for modes that were ever active.
- Deadlines: checked lazily against physical time before a reaction runs; the handler runs
  instead of the body on a violation.
- `RunResult.valuesOf("main.x.out")` gives `(elapsed tag, value)` pairs from the trace.

## Determinism notes

- Reaction order inside a level does not change results: effects commit in a fixed order.
  A property checks that `workers = 1` and `workers = 2/4/8` give equal traces on random networks.
- Logical results do not depend on physical time: real-time mode under `TestControl` gives the
  same trace as fast mode, for random scheduler seeds and 1/2/4 workers (property test).
- Delayed connections pile up: an event that meets an event of the same edge at the same tag moves
  to the next free microstep (`pileUp` in `flushDelayed`), as the handbook says for actions.
- Physical actions and real-time waits are the only source of nondeterminism, as in LF
  ([Determinate vs Deterministic](../determinism/determinate-vs-deterministic.md)).

## Open questions

- `TestControl` is used with its default seed only ([TestControl](../scala/cats-effect-testcontrol.md)).
- No benchmarks yet. Effects are boxed (`Any` values in maps); performance unknown.
- No federation, no mutations, no watchdog runtime support (watchdogs elaborate to physical actions).

## See Also

- [LF Tools](lf-tools.md)
- [Property-Based Testing](../skills/property-based-testing.md)
- [Reactor Model](../reactors/reactor-model.md)
- [reactor-cpp Runtime](../scheduling/reactor-cpp-runtime.md)
- [Embedded Reactor APIs](../scheduling/embedded-reactor-apis.md)
- [Scala Implementation Gotchas](../scala/implementation-gotchas.md)
