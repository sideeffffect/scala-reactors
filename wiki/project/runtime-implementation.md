# Runtime Implementation

> Sources: First-hand implementation, tests and benchmarks, 2026-12-02 and 2026-12-06; functional DSL migration, 2026-12-29
> Raw: [reactor-c and reactor-cpp worker dispatch](../../raw/runtimes/2026-12-06-reactor-c-cpp-worker-dispatch.md)

## Overview

Decision record: ADR [0002 One engine, two library families](../../docs/adr/0002-one-engine-two-library-families.md).

The Scala 3 Reactor runtime is an embedded DSL with run-time graph analysis (option A of
[Design Options](scala-design-options.md)). Since 2026-12-29 every reaction body is pure (option
C); the imperative form is removed. A program is a tree of immutable `Reactor` definitions.
`Assembly.of(main)` elaborates it into an immutable `Instance` tree, checks it and computes levels.
Module `core` (package `reactors`, no dependencies) holds the DSL, assembly and the effect-free
**engine**; two runtime modules drive the engine (see Engine and drivers below):
`runtime-typelevel` (`reactors.typelevel.Runtime`, cats-effect + fs2) and `runtime-zio`
(`reactors.zio.Runtime`, zio-blocks; on `main` since commit `03355f9`).
Tests: since 2026-12-06 Gherkin scenarios of features 001–019 and 027–029 on both families
([Allium Features](allium-features.md), [Property-Based Testing](../skills/property-based-testing.md));
the munit suites (`RuntimeSuite`, `StructureSuite`, `NetworkPropertySuite`, `TimePropertySuite`, …)
are ported and deleted.

## Engine and drivers

- Why two library families (owner, 2026-12-30): support both ecosystems, for a potentially broader
  user base and integration with other libraries of each ecosystem
  ([ADR 0002](../../docs/adr/0002-one-engine-two-library-families.md)).
- Decision (2026-12-02, owner): one shared engine, one small driver per effect system, instead
  of two full schedulers (duplicated coordinator with 4 fixed races) or one thread-based engine
  with thin adapters (loses `TestControl` virtual time).
- `modules/core/src/reactors/Engine.scala`: `Engine.Program` (one `Scheduler` per enclave and
  the `Coordinator`), `Platform` (what the engine needs: `submit(f: Long => Unit)` and
  `submitBlocking`, run `f` soon on another thread with the physical time then).
- A driver reads the clock and calls, per loop turn: `resetSignal`, `next(now)` →
  `Next.Step(t, last) | Await | Finish(t)`, `canProcess(t, now)`, physical wait (until `t` or
  `onWake`), `begin(t)`, then `beginTag`, `nextBatch`/`runOne`/`commit` per level, `endOfTag`,
  and `finishRun`. The full loop is in the `Engine` scaladoc.
- The clock is the driver's: the Typelevel driver uses `IO.realTime`, so `TestControl` still
  runs whole programs in virtual time. Reactions see time only through the engine.
- `PhysicalHandle.schedule` returns `Unit` (thread-safe, non-blocking; it was `IO[Unit]` plus
  `unsafeSchedule`). `Running.schedule` of each runtime returns its own effect type.
- `LfOptions` (core) parses the flags of generated `main` objects; each runtime has an `LfMain`.
- **Typelevel driver** (`modules/runtime-typelevel/src/reactors/typelevel/Runtime.scala`): one
  fiber per enclave, `IO.race(IO.sleep, awaitSignal)` for the physical wait, `Platform` through a
  `Dispatcher` (work submitted after release is dropped). In real time (`BodyTime.Real`) each
  enclave's loop runs on its own thread (`Runtime.onOwnThreads`, `evalOn` a pool whose thread ends
  after 1 s idle; never shut down, see [Implementation Gotchas](../scala/implementation-gotchas.md)),
  as reactor-c runs reactions on its worker threads: a body may block without holding compute
  workers. Since 2026-12-06; it replaced `IO.blocking` per body (see Benchmarks). A level in real
  time is one `IO` step: `LevelPool.run` on that thread, with up to `workers - 1` helper threads
  (see Parallel levels). `BodyTime.Virtual` (`TestControl`) keeps `IO.parTraverseN(workers)`
  per level, so bodies with a virtual cost overlap in virtual time. API: `Runtime.run: IO[RunResult]`, `Runtime.start: Resource[IO, Running]`,
  `Running.schedule: IO[Unit]`, `Running.feed(fs2.Stream)`.
- **zio-blocks driver** (`modules/runtime-zio/src/reactors/zio/Runtime.scala`): direct style since
  2027-01-01 (owner decision). One plain blocking `while` loop per enclave (`Driver.loop`) on its
  own daemon platform thread. A wait parks the thread (`LockSupport`); a wake unparks it. Levels
  run with `LevelPool` on that thread (see Parallel levels). `Platform.submit` runs inline (it only
  enqueues and wakes). Clock: `Instant.now()`. API: `Runtime.run: RunResult`,
  `Runtime.start: zio.blocks.scope.Resource[Running]`, `Running.schedule: Unit`,
  `Running.feed(zio.blocks.streams.Stream): Either[E, Unit]`, `Running.join: Async[RunResult]`.
  `run` and `feed` block the caller. Who may cancel and why `join` is an `Async`: ADR
  [0007](../../docs/adr/0007-let-the-resource-own-running-work.md) (owner decision, 2027-01-02).
  - End of a run: the last driver to end calls `Program.release`, also after a failure or a
    cancel, so physical sources stop, then it completes the `Completer` behind `join`. A failed
    enclave cancels the others.
  - Cancel (both families): only the release of the `Resource`. It sets a flag and unparks: no
    interrupt, so a running body finishes; then it joins the threads. `join` fails with
    `RunCancelled`. An interrupt of the thread in `run` cancels the program. Tests: rule
    `ReleaseCancelsProgram` (feature 007, class `LifetimeSteps`) and
    `modules/features-zio/test/src/reactors/features/zio/DriverSuite.scala`.
  - Gotcha: a mutation check (old bugs put back) showed that each lifetime scenario fails on the
    right family. Every wait in them has a limit, because the bugs are hangs.
  - Platform threads, not virtual ones: a body may block or compute long, and on JDK 21
    `synchronized` in the engine pins a virtual thread to its carrier. Federates of one process
    wait on virtual threads (`inParallel`).
  - Replaced: one `Async.async` loop per enclave on `ForkJoinPool.commonPool()`. Why: `Async` is a
    value for a result that comes later, not an effect type: right for `join`, wrong for the loop ([ZIO Blocks](../scala/zio-blocks.md)).
    Only 3 of the 8 `Async` methods in `Driver` were real waits, every caller ended in `.block`,
    and a blocking body held a shared pool worker. The old driver also did not release the program
    after a failure or a cancel. Measurements: see Benchmarks, "Direct-style zio driver".

  No virtual time in the zio driver (real threads, clock `Instant.now()`). The
  feature scenarios (`Family.runVirtual`) run the Typelevel runtime under `TestControl` and, for
  the ZIO family, drive the shared engine with `VirtualClock`
  (`modules/features/test/src/reactors/features/VirtualTime.scala`): one thread, virtual
  physical time that jumps to the earliest wanted tag or outside step when no task can progress,
  a seed that permutes ready tasks, enclaves and the reactions of a batch (`workers > 1`). It
  needs only the public `Engine.Program`/`Scheduler` API; federates and real-time watchdogs are
  not supported (2026-12-06).
- **Shared tests**: until 2026-12-06 the abstract `RuntimeContract` (deleted); its cases are
  scenarios on both families: random networks vs the reference simulator and workers (004),
  error propagation (002), real time = fast mode (008), physical actions from outside (007), the
  enclave stress test (100 runs, 8 in parallel, with timeouts) and the busy-wait test (015).
- **Cross-check** (feature 028, `features/028-cross-family-conformance/028-cross-family-conformance.md`; was
  `crosscheck/CrossRuntimeSuite`, deleted 2026-12-06): each family runs the 86 conformance
  programs, the 8 examples, and the deterministic supervision and interplay programs in fast mode
  and compares the trace and final tag with a stored reference
  (`features/028-cross-family-conformance/golden/traces/`); equal references imply equal
  runtimes. Programs with `@enclave` or physical actions have no reference (fast-mode trace
  depends on thread timing; the 13 `Enclave*.lf`); they must only run without error. 2026-12-06:
  the 73 deterministic conformance programs give the 1-worker reference also with 4 workers, on
  both runtimes (the old suite compared them only at 1 worker).

## DSL (`modules/core/src/reactors/Model.scala`)

Since 2026-12-29 the DSL follows [Functional DSL and Model](functional-dsl-proposal.md) (decisions
D1–D9); the step-by-step mapping from the old API is in the
[Migration Guide](functional-dsl-migration.md).

- `trait Reactor` is an **immutable definition**. Elements are values (`val out = Output[Int]`,
  `Timer(...)`, `LogicalAction[T](...)`, `PhysicalAction[T](source = ...)`, `Watchdog(...)`,
  `Mode[S](...)`, `Child(...)`, `Bank(n)(...)`, `Supervisor(...)`), listed in overridden members:
  `inputs`, `outputs`, `timers`, `actions`, `watchdogs`, `modes`, `children`, `connections`
  (`a ~> b`, `.after(d)`, `.asPhysical`, `.asBroadcast`), `reactions`, `supervisors`. Names come
  from the enclosing `val` (macro `ValName`, a naming device, not a registration); `X.named(...)`
  gives an explicit name (generated code).
- State: one record per reactor, the abstract type member
  `type S <: Rec { val n: Int; def withN(n: Int): S }`, built by `def initial: S = Rec.of[S](n = 0)`
  (`modules/core/src/reactors/Rec.scala`). `Stateless` fixes `S = Rec` with no fields.
- A reaction body is pure: `Reaction[S].on(...).uses(...).effects(...) { (s, v) => (s1, effects) }`
  (the typed builder, `Builder.scala`; the body may use only the declared elements) takes the state and a read-only `View` and returns the new state and `Effects` (`out := x`,
  `a.scheduled(v)`, `w.started()`, `m.reset.effect`, `Effects.stop`). A body does not see its own
  writes. A mutation body returns `(state, Mutation[Any])`. Deadline and tardy handlers and
  watchdog handlers are pure bodies too.
- `sleep` is removed: execution time is a property of the test platform (`BodyTime.Virtual(cost)`),
  not of the body. Physical inputs are data: a `Source` on a `PhysicalAction`.
- Output to the outside (console, a test thread that follows the run) is the driver's job: both
  runtimes have `Runtime.start(main, cfg, bodyTime, watch)` (since 2026-12-29 also
  runtime-typelevel), whose `watch` sees each port write (relative tag, port fqn, value) when its
  level commits, on a driver thread (`Driver(s, seen)`). Not for programs with mutations.
- Each body keeps its **source text** (macro `SourceText.of`) for Scala→LF export.
- `Duration` is an opaque `Long` (ns) with `10.ms`, `1.sec`, ...; `Tag(time, microstep)`.

## Assembly (`modules/core/src/reactors/Assembly.scala`)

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
- Levels: Kahn's algorithm on a DAG of reactions (weight 1) and ports (weight 0), recomputed
  incrementally after mutations; on a cycle `findCycle` reports the loop path
  ([Mutations](../reactors/mutations.md)).
  Delayed and physical connections break edges. Deadlines are inferred backwards
  ([Precedence Graph](../reactors/precedence-graph.md)).

## Parallel levels (`modules/core/src/reactors/LevelPool.scala`)

Since 2026-12-06, both runtimes (Typelevel in real time) run a level with `LevelPool.run(batch, f)`,
one pool per enclave driver. Model: reactor-c's NP scheduler and reactor-cpp
(`raw/runtimes/2026-12-06-reactor-c-cpp-worker-dispatch.md`).

- The driver's thread runs reactions itself. Helpers (`workers - 1` daemon threads, `reactor-worker-N`,
  end after 1 s idle) and the driver claim reactions from one `AtomicInteger`; the last one to
  finish unparks the driver (`ForkJoinPool.managedBlock`, so a commonPool driver is compensated).
  No task, fiber or thread per reaction or per group.
- Wake only for work that pays: a helper costs a queue hand-off and a futex wake (5–50 µs here).
  The pool keeps a smoothed duration per reaction id (`est`, unknown = one grain) and wakes
  `min(workers - 1, n - 1, sum / Grain - 1)` helpers, `Grain` = 20 µs. If the level runs longer
  than predicted, the driver wakes the rest after one grain on it. So trivial levels stay on one
  thread, heavy ones go parallel, and a first run is parallel.
- Upstream: reactor-c `_lf_sched_notify_workers` wakes `min(idle, reactions - 1)` workers (the
  distributing worker runs one itself); the last idle worker advances the level
  (`_lf_scheduler_try_advance_tag_and_distribute`), no coordinator thread. reactor-cpp `fill_up` wakes
  `min(waiting, new_size - running)`; the worker that finishes the last reaction calls
  `schedule()`; `using_workers_` is false for 1 worker. Neither looks at body cost: a level of 10
  trivial reactions wakes all workers there too. The cost estimate is this project's addition;
  it changes only speed (effects commit in a fixed order).
- Spin, then park (since 2026-12-07; `Spin` = 50 µs): a helper that finishes a level spins on
  `current` for the next level and joins it without a wake; the driver spins for the end of the
  level before it parks. `wake` sets `current`, then reads `spinning`; a helper lowers `spinning`,
  then looks at `current` once more, so a helper that `wake` counts as awake always sees the
  level. Upstream does not spin: reactor-c and reactor-cpp workers wait on a semaphore
  (`lf_semaphore_acquire`, raw above); rayon, which reactor-rs uses, spins before it sleeps. Cost: at most 50 µs of
  CPU per helper after a heavy level. Probe (10 × 31 µs on 4 threads, quiet machine, median per
  level): 105 µs → 96 µs, ideal 93; helper start 7 → 1.4 µs, end barrier 4.3 → 0.5 µs.
- A failure in a reaction: unclaimed reactions of the level do not run; the first failure is
  rethrown on the driver, also a fatal one from a helper (no hang).
- Gotcha (2026-12-30): the pool records a failure some time after the throw. If the OS pauses the
  thread in between, helpers correctly start more reactions. The test "the first failure reaches the
  caller" bounded that number by time and failed in CI. The other reactions now wait until the
  thrower parks (`spinNs = 0`), which happens only after the record. Checked: the old test fails
  with a 10 ms pause before the throw, the new one passes; it fails if the pool ignores the failure.
- Tests: `modules/core/test/src/reactors/LevelPoolSuite.scala` (order, heavy level uses helpers,
  back-to-back heavy levels with spinning helpers, no spin, 1000 trivial levels start no thread
  and stay on the caller, failure and fatal error).
  The back-to-back test counted levels with helpers (more than 100 of 200) and failed on a busy
  machine: with 4 cores and 8 busy loops the count was 19 to 101. Since 2026-12-30 each level waits for
  a second thread, so all 200 must have a helper, at any load; a pool whose helpers do not work
  fails it at level 1.

## Scheduler (`modules/core/src/reactors/Engine.scala`)

- `RunConfig(fast, timeout, keepalive, workers, trace)`. `fast = true` skips waits for physical
  time. `workers > 1` runs the reactions of one batch (one level) in parallel (`LevelPool`; Typelevel
  under `TestControl`: `IO.parTraverseN`), then
  commits their effects in batch order (deadline priority, then reaction id), so traces do not depend on thread timing.
- Event queue: `TreeMap[Tag, LinkedHashMap[Key, Any]]`; keys are startup, timer, action,
  delayed edge, mode entry. One key per tag gives the LF rule "one value per action per tag".
- Actions follow the reactor-c rules for `min_delay`, `min_spacing` and the policies
  defer/drop/replace/update ([Actions and Timers](../reactors/actions-and-timers.md)), except
  for same-tag collisions: there the runtime piles up as in the thesis, not as reactor-c
  ([Action Collision Semantics](../reactors/action-collision-semantics.md)).
  Physical actions are fed through a thread-safe inbox (`PhysicalHandle`, `Running.feed` for
  fs2 streams) and a wake signal (flag plus `IO.async` callback; see Enclaves below).
- Ports are cleared per tag with an epoch counter. Last write in a tag wins.
- A delayed connection (`after d`) is flushed **once per tag at the end of the tag**, with the
  final value. Scheduling on every write piled up microsteps.
- Stop: `requestStop()` ends at the next microstep. With an empty queue and no `keepalive` the
  program stops (starvation) at `current.nextMicrostep`, which runs shutdown reactions.
- Modes: reset/history transitions; mode-local timers and actions are stashed while inactive;
  entry happens at `(t, m+1)`; startup reactions run on the first activation; reset reactions
  and reset state on every reset entry (also the first, as reactor-c; fixed 2026-12-06); shutdown
  for every mode that was ever active, active now or not (fixed 2026-12-06, before only the
  active mode's shutdown ran).
- Deadlines: checked lazily against physical time before a reaction runs; the handler runs
  instead of the body on a violation. A deadline of 0 is always violated (reactor-c).
  `Scheduler.deadlineOf` reads `updatedDeadlines` (set by `updateDeadline`) before
  `Reaction.deadline`. `View.deadlineMissed` (implemented by `Engine.Ctx`) reports a violation
  inside the body (LF `lf_check_deadline`); for LF `invoke = true` the body calls the handler
  itself.
- Deadline priority (2026-12-06, `Scheduler.Priority`): `nextBatch` sorts the triggered
  reactions by (inferred deadline, rid), no deadline last, and returns the run with the head's
  level; `commit` uses the same order. Without deadlines nothing changes (one whole level per
  batch, rid order). With mutations it orders only inside a level. `ready` (federates) flushes
  links below the lowest triggered level and waits for links read up to the head's level.
- Body time (2026-12-06; `sleep` removed 2026-12-29): `Platform.bodyTime` is `BodyTime.Real`
  (body code takes real time) or `BodyTime.Virtual(cost)` (body code takes no time except
  `cost(fqn, tag)`, stored in `Buffer.cost`; the driver waits that long after the reaction:
  `IO.sleep` under `TestControl`, `now += cost` in the virtual clock, the maximum of a parallel
  batch). `physicalNow` is the start physical time plus the elapsed real time, or plus the cost.
  So scenarios can make an exact lag (deadline boundaries 9/10/11 ms against 10 ms).
- A physical action scheduled in a reaction reads `physicalNow()` at the call.
- Timers: a first event after the timeout is not queued (`afterStop`, as reactor-c), so a timer
  with an offset after the timeout lets the run starve at (0, 1).
- **Watchdogs** (2026-12-02, `Watchdog` in `Model.scala`, `watch` in `Engine.scala`):
  `Watchdog(timeout).handler[S].effects(e) { (s, v) => (s1, effects) }` (a pure handler); reactions
  start it with the effect `w.started(extra)` (expiration = current logical time + timeout +
  extra) and stop it with `w.stopped`, both declared as effects; a reaction triggered by `w`
  reacts to the expiry.
  - Real-time mode, as reactor-c ([raw](../../raw/runtimes/2026-12-02-reactor-c-watchdog.md)):
    `start` bumps a generation counter and starts a fiber that sleeps until physical time passes
    the expiration. If the generation is unchanged, the handler runs under the owner's lock
    (reactions of a reactor with watchdogs also take it), then the expiry is queued at
    `(expiration, 0)`, or the next microstep if that tag has passed. So the handler detects a slow
    reaction elsewhere, but the trigger tag is still logical.
    Order differs from reactor-c, which queues the trigger first and then runs the handler. Both
    happen under the owner's lock, and reactions of that reactor take the same lock, so no
    reaction can observe the difference.
    The fiber sleeps on `Engine.watchdogTimer` (a daemon thread outside the compute pool), so a
    blocking reaction body cannot delay the expiry
    ([Implementation Gotchas](../scala/implementation-gotchas.md)).
    The loop claims lagging expiries (since 2026-12-06): `Scheduler.begin(t, now)` runs after the
    physical wait for `t`; it claims every armed expiry with `(expiration, 0) ≤ t` that no
    handler thread fired yet (`claimExpired`: generation CAS under the owner's lock, handler on the
    loop thread, expiry queued at `(expiration, 0)`) and returns false, so the driver goes back to
    `next`. The handler thread claims with the same CAS under the same lock and queues before it
    releases the lock; `begin` also refuses while `wdInbox` is non-empty. Result: unless the loop
    itself is stuck in a reaction (a real hang, which only the handler thread can detect), an
    expiry is at `(expiration, 0)`, as in fast mode. Before, a starved handler thread (35 ms
    under full test load) lost the expiry at the end of a run or moved it to a later tag.
  - Starvation rule (decided 2026-12-03, both modes): an armed watchdog is no event. Without
    `keepalive`, a program whose only pending work is armed watchdogs stops at the next microstep;
    the handler does not run. Evidence: reactor-c `lf_watchdog_start` queues nothing, and the
    starvation check in `_lf_next_locked` reads only `event_q` and `keepalive`; every upstream C
    watchdog test adds a timer or `keepalive`
    ([raw](../../raw/runtimes/2026-12-03-reactor-c-watchdog-starvation.md)). An expiry that has
    fired is a real event in both runtimes.
  - Fast mode: physical time has no meaning, so the expiry is a logical event that a restart or
    stop replaces. The handler runs in the loop at the expiry tag. Deterministic. The queue holds
    the unfired expiry, so `Engine.Scheduler.armedOnly` makes a queue of only expiries count as
    empty for starvation; fast and real-time mode then end at the same tag.
  - The handler may read and write its reactor's state, schedule actions in its effects (logical
    ones relative to the expiry tag) and request stop; ports and modes are refused.
  - Tests: scenarios of `features/014-watchdogs` (both families, since 2026-12-06; the old
    Typelevel-only `WatchdogSuite` is gone); LF ports `Watchdog*.lf` in the conformance suite.
    Removing the lock makes the mutual-exclusion scenario fail.
- `RunResult.valuesOf("main.x.out")` gives `(elapsed tag, value)` pairs from the trace.

## Enclaves (2026-12-02)

- DSL: `Child(r, enclave = true, maxwait = ...)`, `Bank(n, enclave = true)(make)` (generated:
  `Child.named`, `Bank.named`). Assembly gives each reactor an
  enclave id (0 = main, then enclave roots in instance order) and lists `crossEdges`. Errors:
  an enclave inside a mode, a reaction that uses a port of another enclave, a cross-enclave
  connection inside a mode, and a cycle between enclaves without delay (`after 0`, one microstep,
  is a delay).
- Runtime: one `Scheduler` per enclave, each on its own fiber; traces merge by tag. A
  `Coordinator` (local RTI) keeps per enclave: `net` (next event tag), `ltc` (last completed),
  `granted` (started), `done`, and the stop tag.
- Rule: enclave `me` may process `t` if, for each logical upstream `(u, d)`: `u` is done, or
  `ltc(u) + d >= t`, or `t < EOT(u) + d`. EOT is a fixed point of `min(net(u), EOT(up) + d)`.
  Enclaves with physical sources (physical actions, watchdogs, physical connections in) get the
  floor `Tag(now, 0)` in real time.
- Values cross at the end of the sender's tag (`flushRemote`, `coord.send`), before
  `completed`. A connection without `after` keeps the tag (microstep 0, C `ConnectionNoDelay`).
- Stop, as reactor-c `lf_request_stop`: the max started tag over all enclaves, plus one
  microstep, and not earlier than the requested tag
  ([raw](../../raw/runtimes/2026-12-02-reactor-c-enclave-stop.md)), in real time; it matches C
  `EnclaveRequestStop` (stop at `(50 ms, 1)`). In fast mode that tag depended on timing (a
  free-running enclave could be far ahead; reproduced: 1 of 40 parallel runs differed). Since
  2026-12-07 (owner decision) fast mode has a **stop window**: a request at g stops at
  g delayed by `RunConfig.stopLookahead` (default 0: g + 1 microstep), and `canProcess` lets no
  enclave start a tag at or after another live enclave's earliest tag (`eot`, or LTC + 1
  microstep) delayed by it, as if a connection with that delay ran from every enclave to every
  other one (`Coordinator.stopWindow`, `stopWindowAllows`, `stopRequestTag` in
  `modules/core/src/reactors/Engine.scala`). Deadlock-free: the enclave with the least tag is
  always allowed. Only local enclaves (`link.isEmpty`): federations stop by RTI consensus.
  Rejected: lockstep (same as lookahead 0 but without a knob); failing runs whose enclaves passed
  the stop (deterministic verdict, but valid programs fail).
- Races found with a parallel stress test (300 runs, 8 at a time) and fixed:
  1. `net` started as `None` ("no events"), so a receiver ran the start tag before its sender
     published a tag. Fix: every `net` starts at the start tag.
  2. The receiver's `current` starts at the start tag before it is processed; a message for that
     tag was treated as late (moved to microstep 1). Fix: a `begun` flag.
  3. Drain, then `canProcess`: a message that came between them was missed, or `canProcess`
     published a queue head later than that message and so overstated `net`; the other enclave
     then ran to the final tag and finished. Fix: `canProcess`, `begin` and `noMoreInput` refuse
     while the receiver's `remote` queue is not empty (`send` holds the same lock).
  4. `granted` was set before the physical wait, so a sleeping enclave pushed the stop tag
     forward. Fix: `begin(me, t)` after the wait sets it.
- Wake signal: a flag plus the callback of a waiting driver (`wakeUnsafe`, `onWake`,
  `cancelWake`; the Typelevel driver wraps it in `IO.async`), callable from any thread. The old `Deferred` completed through a `Dispatcher`; wake tasks still
  queued when the run ended printed `IllegalStateException: supervisor already shutdown`
  (hundreds per test run with enclaves). A watchdog fiber started just before the end can still
  print it once (harmless: `finish` voids its generation).
- Wake rules (fixed 2026-12-02, `Coordinator.locked`, `others`): wakes run **after** the
  coordinator lock is released, wake only **other** enclaves, and only when `net`, `ltc` or
  `done` changed. `noMoreInput(me, next, now)` publishes the final tag (`next = Some(fin)`) when
  input may still come, not `None`. Before: `noMoreInput` set `net(me) = None`, then
  `canProcess(fin)` set it back to `Some(fin)` and woke all enclaves, the caller too, so a waiting
  enclave never slept. Measured (2 enclaves, timer 100 ms, 1 s real time): 2.8 to 7.9 s CPU on
  both runtimes, now 40 to 360 ms (no enclaves: 30 to 50 ms). Side effects: EnclaveSuite 5.3 s
  to 1.0 s, cross-check 12.3 s to 2.0 s. This busy-wait was the root of the zio-blocks livelock.
  Test: scenario "invariant WaitingEnclaveDoesNotSpin" in `features/015-enclaves` (was in
  `RuntimeContract`; fails on the old engine in both runtimes). It counts the CPU time of
  application threads only (limit 1000 ms): the whole-JVM CPU time (`getProcessCpuTime`) counted
  JIT and GC threads and reached 1240 ms once in a full `./mill __.test` (2026-12-03).
- LF: `@enclave` on an instance or a bank ([LF Tools](lf-tools.md)); 13 C enclave tests are in
  the conformance suite.
- Tests: scenarios of `features/015-enclaves`, on both families since 2026-12-06 (same tags as
  without enclaves, delays, cycle with delay, rejected zero-delay cycle, port access, real-time
  stop, 100 parallel repeats, no busy-wait); spec `features/015-enclaves/015-enclaves.allium`.

## Supervision and maxwait (2026-12-06)

- Faults (exception, `deadlineFault` miss, watched watchdog expiry, tardy message) are logical
  events delivered to a supervisor's `faults` action one microstep later; restart/stop plans apply
  at defined tags. Details: [Deterministic Supervision](deterministic-supervision.md).
- State writes of every reaction are buffered (`Buffer.states`) and applied when the body
  returns, under the owner's lock; physical schedules and real-time watchdog start/stop go to
  `Buffer.after`. A failed supervised reaction so leaves no effect.
- `enclave(r, maxwait)`: decentralized coordination in real time. The enclave may start tag t once
  physical time passes t + maxwait; a later message for t is `Fault.Tardy`. Fast mode ignores it.

## Benchmarks (2026-12-06)

Before/after of the capability redesign (2026-12-20, new `QuadBench`):
[Capability Redesign Benchmarks](../scheduling/capability-redesign-benchmarks.md).

JMH via Mill's contrib plugin (`mill-contrib-jmh`, JMH 1.37): module `bench`
(`modules/bench/src/reactors/bench/`). Run `./mill bench.runJmh` (all) or
`./mill bench.runJmh -f 1 'ReactionBench.typelevel'` (JMH options and a regex go straight after
the task; a `--` makes JMH find no benchmark).

- `ReactionBench`: fast mode, `trace = false`, 10 000 tags of a 1 ns timer, so 110 000 trivial
  reactions per op. `chain`: source + 10 levels of 1 reaction. `fan`: source + 1 level of 10.
  `fanW4`: `fan` with `workers = 4`. `typelevelReal` = `BodyTime.Real`; `typelevelVirtual` =
  `BodyTime.Virtual()` (zero cost), which runs bodies as plain `IO` (the pre-`818d291` path).
- `BodyBench`: 100 000 trivial bodies in sequence as `IO.delay` (compute pool), `IO.blocking`, or
  `IO.delay` on an own thread (`evalOn`).

Machine: i7-11800H (8 cores, 16 threads), 125 GB, Linux 6.8, Temurin 21.0.13, cats-effect 3.7.1,
zio-blocks 0.0.57. Shared with another agent's builds (load average 4–14): one run of identical
code varied up to 50 %, so compare only alternating runs.

**`IO.blocking` per body vs own threads per enclave** (`818d291` vs its replacement). Three
alternating pairs, `-f 1`, 5 × 2 s warm-up, 10 × 2 s measurement; mean ms/op (µs/reaction):

| shape | old `IO.blocking` | new own threads | `Virtual` (plain `IO`, 6 runs) |
| --- | --- | --- | --- |
| chain | 177 (1.61) | 155 (1.41) | 146 (1.33) |
| fan | 117 (1.06) | 91 (0.83) | 114 (1.03) |
| fanW4 | 599 (5.45) | 449 (4.08) | 392 (3.56) |

The new path was faster than the old one in each of the 3 pairs and each shape. `IO.blocking`
cost +21 % (chain) to +53 % (fanW4) per reaction over plain `IO`; own threads +6 % and +14 %
(fan: no cost). Pool creation per run is in the numbers.
Final code (`a2a88f7`, idle-timeout pool), one run `-f 1`, load 4–9: Real/Virtual chain
123/130, fan 90/85, fanW4 345/316 ms.

`BodyBench` (one run, `-f 2`, µs per 100 000 bodies): `computeDelay` 1785 ± 409,
`computeBlocking` 2645 ± 71, `ownThreadDelay` 1469 ± 30. Back-to-back `IO.blocking` costs only
~9 ns: a fiber that is already on a blocker thread skips the hand-off. The hand-off is paid when
the fiber comes back to a compute worker between bodies (the driver's `parTraverseN` fibers start
there), which is why `fanW4` paid most.

**ZIO family for reference** (first full run, `-f 2`, load 5–10): chain 66 ms (0.60 µs/reaction),
fan 39 ms (0.36 µs), fanW4 1843 ms (16.8 µs). zio-blocks is 2–3 × faster with one worker and
4 × slower with 4 workers (`Async.start` per group on the common pool for each level).

**Direct-style zio driver vs `Async` driver** (2027-01-01, zio-blocks `0.0.58+20-8bbf3635`). Three
alternating pairs (old, new, ...; load 4–7), each
`./mill bench.runJmh -f 1 -wi 2 -w 1 -i 4 -r 1 'ReactionBench.zio'`; mean ms/op:

| shape | `Async` | direct | old/new | wins |
| --- | --- | --- | --- | --- |
| chain | 80.2 | 69.2 | 1.16 | 3/3 |
| chainW4 | 81.1 | 67.9 | 1.19 | 3/3 |
| fan | 60.0 | 52.4 | 1.14 | 3/3 |
| fanW4 | 68.5 | 60.5 | 1.13 | 3/3 |
| heavy | 35.3 | 34.7 | 1.02 | 3/3 |
| heavyW4 | 13.0 | 12.8 | 1.01 | 2/3 |

Enclaves (temporary program, not kept): 1000 unconnected enclaves, each a 1 ms timer for 20 ms in
fast mode: direct 25 s and 18 s per run; `Async` did not finish one run in 50 s. A chain of 100
connected enclaves: both about 5.5 s warm; 300: neither finished in 60 s. So one thread per enclave
is not the limit; the EOT fixed point is (see "Enclaves do not scale").

**`LevelPool` vs old dispatch** (`7de9058` vs `83d9e5f`, both with the `91dff83` bench). Shapes
added: `chainW4`; `heavy`/`heavyW4`: 1 + 1 level of 10 bodies of 20 000 xorshift steps (~31 µs),
100 tags, so 1 100 reactions per op. Three alternating pairs (base, new, base, ...; load 4.0–6.7),
each `./mill bench.runJmh -f 1 -wi 3 -w 1 -i 5 -r 1 -rf json 'ReactionBench.(zio|typelevelReal)'`;
mean ms/op of the 3 runs, "wins" = pairs where new < base:

| benchmark | shape | base | new | base/new | wins |
| --- | --- | --- | --- | --- | --- |
| typelevelReal | chain | 136.2 | 103.9 | 1.31 | 3/3 |
| typelevelReal | chainW4 | 159.4 | 101.9 | 1.56 | 3/3 |
| typelevelReal | fan | 100.0 | 60.5 | 1.65 | 3/3 |
| typelevelReal | fanW4 | 357.9 | 67.3 | 5.32 | 3/3 |
| typelevelReal | heavy | 35.7 | 34.6 | 1.03 | 3/3 |
| typelevelReal | heavyW4 | 14.8 | 13.7 | 1.08 | 3/3 |
| zio | chain | 58.6 | 60.2 | 0.97 | 2/3 |
| zio | chainW4 | 62.1 | 60.7 | 1.02 | 2/3 |
| zio | fan | 41.0 | 41.8 | 0.98 | 0/3 |
| zio | fanW4 | 1670.8 | 48.3 | 34.6 | 3/3 |
| zio | heavy | 33.8 | 33.8 | 1.00 | 2/3 |
| zio | heavyW4 | 24.9 | 12.6 | 1.98 | 3/3 |

- `workers = 4` now costs +0.06 µs per trivial reaction over `workers = 1` on both runtimes
  (fanW4 − fan: 6.5 ms per 110 000), was +2.6 µs (Typelevel) and +14.8 µs (ZIO).
- Heavy levels keep the speed-up: 4 workers are 2.5× (Typelevel) and 2.7× (ZIO) faster than
  1. Not 4×: each of the 100 levels pays a helper wake and a barrier (~80 µs of work per thread).
- Typelevel 1 worker is also faster (chain 1.31×, fan 1.65×): a real-time level is one `IO`
  step instead of one per reaction. ZIO 1 worker: same code path, no change (within noise).
- Root cause (JFR, `-prof jfr` with `jdk.ThreadPark#threshold=0ms`): see
  [Implementation Gotchas](../scala/implementation-gotchas.md) ("A fiber or task per reaction").
  ZIO was ~5× worse than Typelevel because `Async.start` starts a new OS thread per group
  (3 per level), Typelevel only queued fibers to existing pool threads.

**Spin-then-park** (2026-12-07, `Spin` 0 vs 50 µs, same tree). Three alternating pairs (load
4.7–9.6, noisy), `./mill bench.runJmh -f 1 -wi 3 -w 1 -i 5 -r 1 -rf json -p
shape=chainW4,fan,fanW4,heavy,heavyW4 'ReactionBench.(zio|typelevelReal)'`; mean ms/op:

| benchmark | shape | no spin | spin | ratio | wins |
| --- | --- | --- | --- | --- | --- |
| typelevelReal | heavyW4 | 16.8 | 13.7 | 1.22 | 2/3 |
| zio | heavyW4 | 15.0 | 12.8 | 1.17 | 2/3 |
| typelevelReal | fanW4 | 83.2 | 74.8 | 1.11 | 2/3 |
| zio | fanW4 | 50.2 | 49.1 | 1.02 | 3/3 |
| typelevelReal / zio | chainW4, fan, heavy | — | — | 0.95–1.09 | — |

- 4 workers on `heavy` now 2.8× over 1 worker (both runtimes). The bound for 10 equal reactions
  on 4 threads is 10/3 = 3.3×, not 4×: three rounds per level.
- Under heavy load (50 on 16 CPUs) levels go serial: a woken helper often takes the CPU of the
  driver and runs all 10 reactions (probe: 1168 of 3000 levels on one helper only). Not fixed:
  that is the OS scheduler, and the result stays correct.

## Determinism notes

- Reaction order inside a level does not change results: effects commit in a fixed order.
  A property checks that `workers = 1` and `workers = 2/4/8` give equal traces on random networks.
- Logical results do not depend on physical time: real-time mode under `TestControl` gives the
  same trace as fast mode, for random scheduler seeds and 1/2/4 workers (property test).
- Delayed connections pile up: an event that meets an event of the same edge at the same tag moves
  to the next free microstep (`pileUp` in `flushDelayed`), as the handbook says for actions.
- Enclaves in fast mode give the same trace as one enclave (stress test), also with
  `requestStop()` (stop window, since 2026-12-07).
- Physical actions and real-time waits are the only source of nondeterminism, as in LF
  ([Determinate vs Deterministic](../determinism/determinate-vs-deterministic.md)).

## Open questions

- Effects are boxed (`Any` values in maps). First numbers in Benchmarks; no profile yet.
- Resolved 2026-12-06: `workers > 1` was much slower than `workers = 1` for trivial bodies; now
  +0.06 µs per reaction (`LevelPool`, see Parallel levels and Benchmarks). Still open: the
  `TestControl` path (`BodyTime.Virtual`) keeps a fiber per reaction (virtual costs must overlap),
  so `typelevelVirtual` fanW4 stays ~4× slower than fan; it serves tests only. Heavy levels:
  resolved 2026-12-07, 2.8× on 4 workers with spin-then-park; the bound for this benchmark is
  3.3× (10 reactions, 4 threads).
- Federation exists since 2026-12-06 ([Federation Implementation](federation-implementation.md)).
  Mutations exist since 2026-12-06 ([Mutations](../reactors/mutations.md)) and compose with
  enclaves, watchdogs, supervision and federates ([Feature Interplay](feature-interplay.md));
  connections between enclaves stay static. Supervision stays inside one enclave (no enclave in a
  supervised child).
- Resolved 2026-12-02: `min_spacing` plus a collision piles up to the next microstep. This is
  Lohstroh's thesis, Algorithm 2; reactor-c and reactor-uc merge the events and lose a value;
  C++, Rust and TS overwrite. See [Action Collision Semantics](../reactors/action-collision-semantics.md).
  `update` now keeps min_spacing (it defers against the event before the removed one, since
  2026-12-07).
- Enclaves do not scale: `eot` is a fixed point over all enclaves and runs on each
  `canProcess` / `noMoreInput`. A chain of 1000 enclaves for 5 ms of 1 ms ticks (fast mode) takes
  42 s on cats-effect and 81 s on zio-blocks; 3000 do not finish in 120 s. Fix idea: only the
  upstream cone of `me`, or incremental EOT.

## See Also

- [LF Tools](lf-tools.md)
- [Allium Features](allium-features.md): every feature as Allium spec, doc and Gherkin scenarios
- [Federation Implementation](federation-implementation.md): federates, links, RTI on top of enclaves
- [Deterministic Supervision](deterministic-supervision.md)
- [Property-Based Testing](../skills/property-based-testing.md)
- [Reactor Model](../reactors/reactor-model.md)
- [reactor-cpp Runtime](../scheduling/reactor-cpp-runtime.md)
- [Embedded Reactor APIs](../scheduling/embedded-reactor-apis.md)
- [Scala Implementation Gotchas](../scala/implementation-gotchas.md)
