# Deterministic Supervision

> Sources: First-hand implementation and tests, 2026-12-06; typed faults (E6), 2026-12-30; Erlang/OTP docs (living); Apache Pekko docs (living); Lee & Li, 2026-08-25; Asch et al., 2025-04-01; Schulz-Rosengarten et al., 2023-01-23
> Raw: [E6 typed-fault probes](../../raw/scala/2026-12-30-e6-typed-faults-probes.md); [OTP supervisor](../../raw/concurrency/2026-12-06-erlang-otp-supervisor-behaviour.md); [Pekko supervision](../../raw/concurrency/2026-12-06-pekko-supervision-and-monitoring.md); [Pekko typed fault tolerance](../../raw/concurrency/2026-12-06-pekko-typed-fault-tolerance.md); [Replacing quorums with time](../../raw/distributed/2026-08-25-lee-li-replacing-quorums-with-time.md); [Watchdog timers](../../raw/papers/2025-04-01-asch-et-al-software-defined-watchdog-timers.md); [Modal reactors](../../raw/papers/2023-01-23-schulz-rosengarten-et-al-modal-reactors.md)

## Overview

Decision record: ADR [0003 Supervise faults as logical events](../../docs/adr/0003-supervise-faults-as-logical-events.md).

Erlang/Pekko-style supervision for the Scala reactor runtime, without giving up determinism.
A fault (exception, missed deadline, watchdog expiry, tardy message) is a **logical event**:
it is detected at a tag, delivered to a supervisor one microstep later, and the supervisor's
directive (restart, stop, ...) applies at defined tags. Traces are equal on both runtimes and
for any worker count. This answers "what reactors offer instead" in
[Dynamism, Location Transparency and Supervision](../concurrency/dynamism-location-supervision.md)
with code. Own design (2026-12-06); LF has no supervision, the LF form is an own extension.

## API (`modules/core/src/reactors/Supervision.scala`, `Model.scala`)

```scala
final class Controller extends Stateless:
  val p: Child.One[Primary] = Child(Primary())
  val b: Child.One[Backup] = Child(Backup())
  val normal: Mode[Rec] = Mode[Rec](initial = true)
  val degraded: Mode[Rec] = Mode[Rec]()
  val sup: Supervisor = Supervisor(
    Strategy.oneForOne
      .intensity(3, 1.sec)                 // logical time
      .restartAfter(10.ms)
      .watching(p(_.wd))
      .on(FaultKind.WatchdogExpired, Directive.Switch(degraded.reset)),
    p
  )
  val log: Output[String] = Output[String]
  override def children = Vector(p, b)
  override def modes = Vector(normal, degraded)
  override def supervisors = Vector(sup)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S].on(sup.faults).effects(log) { (s, v) =>
      (s, log := v.get(sup.faults).mkString("; "))
    }
  )
```

Shape as `Controller` in `modules/core/test/src/reactors/SupervisionReactors.scala`.

- `Fault` (plain data, no `Throwable`, no physical times): `Crashed(reactor, reaction, error)`
  (`error: Thrown` = the exception's `toString` and its type names, class first, then the
  superclasses up to `java.lang.Throwable`; prints as the text; since 2026-12-30, E6), `DeadlineMissed`, `WatchdogExpired`,
  `Tardy(reactor, port, intended, actual)`, `TooManyRestarts(..., last)`, `Escalated(..., fault)`.
- `Directive`: `Resume`, `Restart`, `Stop`, `Escalate`, `Switch(modeTransition)` (fallback mode
  of the supervisor's owner).
- `RestartScope` (named so to avoid a clash with `zio.blocks.scope.Scope`): `OneForOne`,
  `OneForAll`, `RestForOne` (children after the failed one, in `supervise` order).
- `Strategy`: scope, default directive, rules by `FaultKind`, `restartDelay`, `maxRestarts`,
  `within`, `watched` watchdogs, `crashRules` by exception type (`onCrash[X](d)`, `onCrashOf(name,
  d)`; E6, 2026-12-30). Rules are data, not a function: the LF form can express them (not the
  crash rules: exception types belong to the target language; the exporter reports them).
  Precedence: the crash rule of the nearest exception type (class, then superclasses; rule order
  does not matter), then the kind rule, then the default. Defaults as OTP: 1 restart within 5 s.
  A body declares its checked exceptions with `.throws[X]`; details in feature 013
  (`features/013-supervision/013-supervision.md`, "Typed faults").
- `Supervisor.faults` is an ordinary logical action of type `Vector[Fault]` (all faults of one
  tag, in commit order). It can trigger reactions, be stashed by modes, and be scheduled by hand
  to inject faults in tests.
- `Reaction[S].on(...).deadlineFault(d)(body)` (`Builder.scala` `ReactionBuilder.deadlineFault`): a miss is `Fault.DeadlineMissed`; the body does not run.
- `enclave(r, maxwait)`: see Tardy below.

## Semantics (`Engine.scala`: `runOne`, `commit`, `raise`, `raiseTo`, `stopTree`, `startTree`)

- **Which supervisor**: the nearest one whose child contains the reactor (`Assembly.cover`).
  The walk stops at an enclave root. None: the exception propagates as before (run fails).
- **Failed reaction**: runs normally, but under a supervisor a `NonFatal` throw gives a buffer
  with only the fault. State writes are buffered in `Buffer.states` (all reactions, not only
  supervised) and applied when the body returns, under the owner's lock; physical schedules and
  real-time watchdog start/stop are deferred the same way (`Buffer.after`). So a failed reaction
  leaves no trace except a `TraceEntry(tag, reaction, Vector("!" -> fault))`.
- **Delivery**: fault detected at tag g → `faults` present at (g, m+1).
- **Restart** = stop at (g, m+1) + start at `g.delay(restartDelay)` (same microstep if 0).
  Stop: reactors of the subtree no longer trigger (`stopped` set), their queued events, stashed
  mode events and armed watchdogs are dropped (an edge event only if both ends are inside).
  Start: initial state for **all** state variables (not only `reset` ones), initial modes,
  `everActive` cleared, `startupDone` cleared, timers from the start tag (offset 0 → this tag),
  supervisor restart histories in the subtree cleared, startup reactions triggered.
  A plan is the event `Key.Supervision` of a tag; `beginTag` applies it before other events.
- **Intensity**: a `Restart` when `maxRestarts` restarts already happened within `within`
  (logical time, `now - t < within`) stops all children and escalates `TooManyRestarts` (OTP).
  OneForAll counts once.
- **Escalate**: `Escalated` goes to the supervisor covering the owner. At the top: run fails
  with `ReactorError("unsupervised fault ...")`, like an OTP application terminating.
- **Watchdogs**: a `watched` watchdog's expiry raises `WatchdogExpired` (it still triggers its
  reactions). A handler that throws in a supervised reactor is `Crashed(…, watchdog fqn, …)`; its
  state writes and schedules are buffered and dropped. Real time: the handler thread passes the
  error through `wdInbox`.
- **Tardy** (`@maxwait`, real time only): an enclave may start tag t once physical time passes
  t + maxwait (`Coordinator.maxwaitPassed`; a wake is scheduled through `Platform.wakeAfter`, so a test
  virtual clock sees it). A
  message for a tag it already passed is delivered one microstep later (old behaviour) and is a
  `Tardy` for each supervised reactor the value reaches inside the enclave through undelayed
  connections. Unsupervised: no error. A message whose delivery tag would be after the
  receiver's stop or timeout tag is dropped without a fault (`deliverRemote`, `afterStop`), like
  LF after stop; scenario "rule MessageCrosses — a message after the receiver's last tag is
  dropped, without a Tardy fault for a supervised sink" (feature 015, moved from 013 on 2026-12-06).
  Fast mode ignores maxwait. This is decentralized
  coordination for enclaves, the local analogue of LF federates' `@maxwait`
  ([Maxwait Coordination Patterns](../scheduling/maxwait-patterns.md)).

## LF form (`modules/lf/src/reactors/tools/SupervisionLf.scala`)

```lf
@supervise(children = "p", max_restarts = 2, within = 1 sec, watch = "p.alive",
  on_watchdog_expired = "reset(Degraded)")
logical action sup: Vector<Fault>
reaction(sup) -> log.msg {= (s, v) => (s, log.reactor.msg := v.get(sup).mkString("; ")) =}
```

- Parameters: `children` (instances or banks of the same body), `scope` (`one_for_one`, ...),
  `default`, `restart_after`, `max_restarts`, `within`, `watch` (`child.watchdog`), rules
  `on_crashed`, `on_deadline_missed`, `on_watchdog_expired`, `on_tardy`,
  `on_too_many_restarts`, `on_escalated`. Directives `resume|restart|stop|escalate|reset(M)|history(M)`.
- `@deadline_fault` on a reaction with a handler-less deadline; `@enclave @maxwait(10 ms)` on an
  instance (error without `@enclave`).
- Generated Scala: `val sup_supervisor = reactors.Supervisor.named("sup", p.members,
  reactors.Strategy(...))` and `val sup = sup_supervisor.faults`, emitted after the instances, so supervisor and children must be in the same body (top level or the
  same mode). Exporter writes the attribute back (default parameters left out).
- Example: `modules/examples-common/lf/PrimaryBackup.lf` (crash at 40 ms → restart; hang from
  120 ms → watchdog expiry at 135 ms → backup from 140 ms), test in feature 027
  (`features/027-examples/`, with the round trip); both-runtime traces in feature 028.
- Example with all features: `modules/examples-common/lf/ResilientFederation.lf` (a supervised
  dynamic bank in one federate, Primary/Backup in another); see
  [Feature Interplay](feature-interplay.md).

## Decisions and rejected alternatives

- Faults as a **logical action** of the supervisor, not a new trigger kind: no change in
  assembly levels, triggers or mode stashing. Rejected: a `Supervisor` trigger type (more engine
  code, same behaviour).
- **Discard the failed reaction's effects** (transaction-like): otherwise half-done imperative
  writes would depend on where the exception was thrown. Cost: state writes are buffered for all
  reactions (same results; reads see the reaction's own writes).
- Restart at **fault tag + delay**, not at once: Lee & Li schedule a reset "at a fixed logical
  time in the future"; it also gives a backoff (Pekko `restartWithBackoff`) for free.
- Restart **replays timers from the restart tag**: a restart at (t, 1) fires an offset-0 timer at
  (t, 1) again. A body that fails at time t then crashes again: the intensity limit catches such
  a crash loop (test programs fail only at microstep 0).
- **Strings in faults**, not `Throwable`: equality across runs and runtimes; serializable for a
  future federation.
- **Rules as data** (`Vector[(FaultKind, Directive)]`) instead of a Pekko-style decider
  function: expressible in LF attributes; a custom function remains possible later.
- Unsupervised **tardy** is no error (LF prints an error and goes on); unsupervised crash stays
  an error (backward compatible).
- Supervised children may not be or contain enclaves: a restart would change another
  enclave's scheduler state from the wrong thread. Supervise inside the enclave.
- Since 2026-12-06 (see [Feature Interplay](feature-interplay.md)): dynamic children
  (`Mutation.supervise`), deleted children leave the supervisor, a failed mutation is a fault,
  **a restart restores the declared structure** (OTP child spec), rest-for-one uses start order
  (declared, then dynamic). In a federate, a fault without a supervisor (also after Escalate at
  the top) stops the federation by stop consensus and is reported in `RunResult.unhandled`
  (default policy). With `OnUnhandledFault.FailFederate` (LF `@on_unhandled_fault("fail_federate")`)
  only that federate fails, as reactor-c; the others run on (spec 019
  `UnhandledFaultFailsOnlyItsFederate`, [Federation Implementation](federation-implementation.md)).

## Gotchas

- A fault at a tag where an outer supervisor restarts the inner supervisor's owner: the inner
  fault event is purged with the subtree (like a dying OTP supervisor's mailbox). Test
  "restart intensity" expects only two inner fault events.
- Siblings already ran at the fault tag; with OneForAll they restart one microstep later.
- Tests: the scenarios of `features/013-supervision` (both families; spec
  `features/013-supervision/013-supervision.allium`, document `features/013-supervision/013-supervision.md`). They replaced
  `SupervisionContract` on 2026-12-06. Programs stay in `SupervisionPrograms` (shared with
  `crosscheck`).
- Real-time tests need wide margins (80 ms watchdog with 10 ms kicks; maxwait 20 ms with an
  80 ms block): under `./mill __.test` CPU load and on a cold JVM 5–15 ms margins failed.
- A real-time test must not infer the outcome from a proxy. The Tardy test used to read "the
  receiver's tick at 50 ms started ≥ 80 ms late" as "the message was on time". The tick lag is
  read after the maxwait decision, and under load the message can also arrive after the
  receiver's last tag (dropped). It failed once in 13 full runs on main 8ea3f21. A later
  version gated the 50 ms message with a latch, but the sender still sent at every tick, and
  under load the 0 ms and 100 ms messages were late too (2 of 20 runs). Since 2026-12-06 the
  sender sends only at 50 ms, and the receiver waits at 100 ms on a second latch until the
  message is queued: exactly one Tardy fault on any machine. Since 2026-12-29 (pure bodies) the
  sender's body costs 300 ms instead, and the scenario checks that the message left after the
  receiver began 50 ms (both physical times on ports). The SwitchToFallbackMode lag oracle
  reads the lag with `physicalNow` in a second reaction, after the `wd.started()` effect took effect. See
  [Deflake Real-Time Scenarios](../skills/deflake-real-time-scenarios.md).
- Deadline misses and tardiness depend on physical time: the fault *tag* is defined, *whether*
  it happens is not (as in LF).
- Found and fixed on the way: captured multi-line code whose first line is not on its own line
  lost the relative indentation of nested lines, in `SourceText` (column of the first line) and
  in `LfExporter.body` (multi-line code must start with a newline for `Code.normalize`).

## Open questions

- Federation: faults stay inside the federate (tested); restart plans across processes would
  need serialization of state (Jerad & Lee transient federates).
- LF `tardy {= =}` reaction handlers are still ignored; a supervisor rule covers the case.
- A user decider function (Pekko style) in addition to rules; how to export it to LF.
- Restart of a child in an inactive mode: today it restarts at once; should it wait for entry?

## See Also

- [Runtime Implementation](runtime-implementation.md)
- [Dynamism, Location Transparency and Supervision](../concurrency/dynamism-location-supervision.md)
- [Actors vs Reactors](../concurrency/actors-vs-reactors.md)
- [LF Advanced Features](../reactors/lf-advanced-features.md)
- [Maxwait Coordination Patterns](../scheduling/maxwait-patterns.md)
- [LF Tools](lf-tools.md)
- [Scala Implementation Gotchas](../scala/implementation-gotchas.md)
