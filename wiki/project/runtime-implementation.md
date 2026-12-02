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
- **Watchdogs** (2026-12-02, `Watchdog` in `Model.scala`, `watch`/`HandlerCtx` in
  `Runtime.scala`): `watchdog(timeout, actions*) { handler }`; reactions start it with
  `w.start(extra)` (expiration = current logical time + timeout + extra) and stop it with
  `w.stop()`, both declared as effects; `reaction(w)` reacts to the expiry.
  - Real-time mode, as reactor-c ([raw](../../raw/runtimes/2026-12-02-reactor-c-watchdog.md)):
    `start` bumps a generation counter and starts a fiber that sleeps until physical time passes
    the expiration. If the generation is unchanged, the handler runs under the owner's lock
    (reactions of a reactor with watchdogs also take it), then the expiry is queued at
    `(expiration, 0)`, or the next microstep if that tag has passed. So the handler detects a slow
    reaction elsewhere, but the trigger tag is still logical.
    Order differs from reactor-c, which queues the trigger first and then runs the handler. Both
    happen under the owner's lock, and reactions of that reactor take the same lock, so no
    reaction can observe the difference.
    The fiber sleeps on `Runtime.watchdogTimer` (a daemon thread outside the compute pool), so a
    blocking reaction body cannot delay the expiry
    ([Implementation Gotchas](../scala/implementation-gotchas.md)). An armed watchdog is no event:
    without `keepalive` the program may starve and stop before the expiry, as in reactor-c.
  - Fast mode: physical time has no meaning, so the expiry is a logical event that a restart or
    stop replaces. The handler runs in the loop at the expiry tag. Deterministic.
  - The handler may read and write its reactor's state, schedule actions in its effects (logical
    ones relative to the expiry tag) and request stop; ports and modes are refused.
  - Tests: `core/test/src/reactors/WatchdogSuite.scala`; LF ports `Watchdog*.lf` in the
    conformance suite. Removing the lock makes the mutual-exclusion test fail.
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

- No benchmarks yet. Effects are boxed (`Any` values in maps); performance unknown.
- No federation, no mutations.
- `min_spacing` plus a collision (an event of the same action already at the final tag): the
  runtime piles up to the next microstep. reactor-c `lf_schedule_trigger` piles up **only without**
  `min_spacing`; with it, it inserts a second event at the same tag, so the action fires once
  ([raw](../../raw/lingua-franca/reactor-c-schedule-trigger.md), lines with
  `pqueue_tag_find_equal_same_tag`). Cases: `update` landing on an older pending event, or
  `min_spacing 0` with `defer` landing on the previous event at `(T, 0)`. The handbook says tags
  "still increase monotonically", which supports our rule. Owner decision needed; the
  `ActionPropertySuite` models assume our rule.

## See Also

- [LF Tools](lf-tools.md)
- [Property-Based Testing](../skills/property-based-testing.md)
- [Reactor Model](../reactors/reactor-model.md)
- [reactor-cpp Runtime](../scheduling/reactor-cpp-runtime.md)
- [Embedded Reactor APIs](../scheduling/embedded-reactor-apis.md)
- [Scala Implementation Gotchas](../scala/implementation-gotchas.md)
