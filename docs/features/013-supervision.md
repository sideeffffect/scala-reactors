# Supervision

Supervision lets a program survive faults, as Erlang/OTP and Pekko supervisors do. A **fault** is
an exception in a reaction or handler, a missed deadline fault, a watched watchdog expiry or a
tardy message. In this runtime a fault is a **logical event**. The nearest supervisor gets it one
microstep after the tag of the fault. The supervisor then resumes, restarts, stops or escalates,
or switches its owner to a fallback mode. Every one of these actions happens at a defined tag, so
supervision keeps the program deterministic.

Lingua Franca has no supervision. This feature is an extension of this project. See
[Deviations from upstream](#deviations-from-upstream).

| Artefact | Path |
|---|---|
| Spec | [`specs/013-supervision.allium`](../../specs/013-supervision.allium) |
| Scenarios | [`features/013-supervision/`](../../features/013-supervision/) |
| Code | `modules/core/src/reactors/Supervision.scala` (`Fault`, `Directive`, `RestartScope`, `Strategy`); `Model.scala` (`Reactor.supervise`, `Reaction.deadlineFault`, `Reactor.enclave(r, maxwait)`); `Engine.scala` (`raise`, `raiseTo`, `tardy`, `affected`, `deliver`, `plan`, `stopTree`, `startTree`); LF form in `modules/lf/src/reactors/tools/SupervisionLf.scala` |
| Wiki | [Deterministic Supervision](../../wiki/project/deterministic-supervision.md), [Dynamism, Location Transparency and Supervision](../../wiki/concurrency/dynamism-location-supervision.md), [Actors vs Reactors](../../wiki/concurrency/actors-vs-reactors.md) |
| Sources | [OTP supervisor](../../raw/concurrency/2026-12-06-erlang-otp-supervisor-behaviour.md), [Pekko supervision](../../raw/concurrency/2026-12-06-pekko-supervision-and-monitoring.md), [Pekko typed fault tolerance](../../raw/concurrency/2026-12-06-pekko-typed-fault-tolerance.md) |

## Declaring a supervisor

```scala
final class Primary extends Reactor:
  val wd: Watchdog^ = watchdog(50.ms)(())
  reaction(startup).effects(wd)(wd.start())

final class Backup extends Reactor:
  reaction(startup)(())

final class Controller extends Reactor:
  val p: Primary^ = child(Primary())
  val b: Backup^ = child(Backup())
  val normal: Mode^ = initialMode
  val degraded: Mode^ = mode
  val sup: Supervisor^ = supervise(
    Strategy.oneForOne
      .intensity(3, 1.sec)        // at most 3 restarts within 1 s of logical time
      .restartAfter(10.ms)        // restart 10 ms after the fault
      .watch(p.wd)                // expiry of p.wd is a fault
      .on(FaultKind.WatchdogExpired, Directive.Switch(degraded.reset)),
    p
  )
  val log: Output[Vector[Fault]]^ = output[Vector[Fault]]
  reaction(sup.faults).effects(log)(log.set(sup.faults.get))
```

```lf
@supervise(children = "p", max_restarts = 3, within = 1 sec, restart_after = 10 ms,
  watch = "p.wd", on_watchdog_expired = "reset(Degraded)")
logical action sup: Vector<Fault>
reaction(sup) -> log {= log.set(sup.get) =}
```

`sup.faults` is an ordinary logical action of type `Vector[Fault]`: all faults of one tag. A
reaction can read it, and modes stash it like other actions.

| Strategy part | Default (OTP) | Meaning |
|---|---|---|
| scope | `OneForOne` | which children a restart or stop affects |
| default directive | `Restart` | the directive for a fault kind without a rule |
| rules | none | a directive per fault kind |
| `restartAfter` | 0 | the restart is this long after the fault |
| `intensity(n, within)` | 1 within 5 s | more restarts escalate `TooManyRestarts` |
| `watching` | none | expiry of these watchdogs is a fault |

## From fault to directive

```mermaid
flowchart TD
  crash["reaction or handler throws"] --> raised
  miss["@deadline_fault reaction starts late"] --> raised
  wd["watched watchdog expires"] --> raised
  tardy["message late for a supervised receiver<br/>(enclave with maxwait)"] --> raised
  raised{"nearest supervisor?"}
  raised -- no --> fail["run fails: unsupervised fault"]
  raised -- yes --> deliver["Fault present at sup.faults<br/>one microstep later"]
  deliver --> decide{"directive"}
  decide -- Resume --> resume["child keeps its state"]
  decide -- Restart --> intensity{"restarts within window<br/>below max?"}
  intensity -- yes --> restart["stop at (g, m+1),<br/>start at g + restart delay"]
  intensity -- no --> tmr["stop all children,<br/>raise TooManyRestarts at owner"]
  decide -- Stop --> stop["stop at (g, m+1)"]
  decide -- Escalate --> esc["raise Escalated at owner"]
  decide -- Switch --> mode["owner takes the mode transition"]
  tmr --> raised
  esc --> raised
```

A failed reaction commits **no** effect. Its port writes, state writes and schedules are
discarded. The trace shows only `"!" -> fault`. So the result does not depend on the line where
the exception happened.

## Tags of a restart

A worker counts the ticks of a 10 ms timer. It throws at 20 ms. With `one-for-one` and the
defaults, the restart is at (20 ms, 1): the state is new and the timer fires again there.

```mermaid
sequenceDiagram
  participant W as worker a
  participant S as supervisor
  Note over W: (0 ms, 0) count 1
  Note over W: (10 ms, 0) count 2
  W->>S: (20 ms, 0) throws: effects discarded
  S-->>W: (20 ms, 1) Crashed delivered; stop + start
  Note over W: (20 ms, 1) fresh state, timer fires: count 1
  Note over W: (30 ms, 0) count 2
```

With `restartAfter(15 ms)` the worker is stopped from (20 ms, 1) and starts at (35 ms, 0).

### Restart scopes

Worker `b` of `a`, `b`, `c` fails at 20 ms. The siblings already ran at (20 ms, 0), so a
restarted sibling runs again at (20 ms, 1).

| Scope | Restarted | Outputs of `a` | Outputs of `c` |
|---|---|---|---|
| `one-for-one` | b | 1, 2, 3, 4, 5 | 1, 2, 3, 4, 5 |
| `one-for-all` | a, b, c | 1, 2, 3, 1, 2, 3 | 1, 2, 3, 1, 2, 3 |
| `rest-for-one` | b, c | 1, 2, 3, 4, 5 | 1, 2, 3, 1, 2, 3 |

### Restart intensity in logical time

```mermaid
gantt
  title inner: at most 2 restarts within 100 ms; worker a fails at 20, 40, 60 ms
  dateFormat x
  axisFormat %L ms
  section inner supervisor
  restart 1         :milestone, 20, 0
  restart 2         :milestone, 40, 0
  TooManyRestarts   :crit, milestone, 60, 0
  section outer supervisor
  restarts the team :milestone, 60, 0
```

The window is logical time: `now - t < within`. A restart of the whole team by the outer
supervisor drops the inner fault event of (60 ms, 1), as a dying OTP supervisor loses its
mailbox.

### A restart restores the declared structure

As OTP starts a child from its child spec, a restart starts the child from its class: dynamic
children that mutations created are dropped (without shutdown reactions), declared children
that mutations deleted come back. All state variables get their initial values, modes their
initial mode, timers start from the restart tag, and startup reactions run.

## Fallback mode

A watched watchdog that expires at 45 ms is a `WatchdogExpired` fault at (45 ms, 1). The rule
`on(WatchdogExpired, Switch(degraded.reset))` switches the owner to its `degraded` mode, so from
50 ms the controller forwards the backup.

```mermaid
stateDiagram-v2
  [*] --> normal
  normal --> degraded: WatchdogExpired\n(Switch(degraded.reset))
  degraded --> degraded: backup output
```

## Rules

- **ThrowingReactionNeedsSupervisor**: a reaction or mutation that declares a checked exception
  (`.throws[X]`, 033) expects to fail, so its fault needs a handler. The engine rejects the program
  when it assembles it (at start and after each mutation) if the reactor of that reaction has no
  supervisor and is not in a federate: "reaction ... declares throws, but reactor ... has no
  supervisor".
- **BodyCrashes**: a reaction body, deadline handler or watchdog handler throws. Its effects are
  discarded and a `Crashed` fault is raised at the tag of the run.
- **DeadlineMissIsFault**: a reaction with `deadlineFault(d)` (LF `@deadline_fault`) starts late.
  Its body does not run; a `DeadlineMissed` fault is raised. A plain deadline runs its handler
  and raises no fault.
- **WatchedWatchdogExpiryIsFault**: a watchdog in `watching(...)` of the supervisor of its owner
  expires: a `WatchdogExpired` fault. An unwatched or unsupervised watchdog is no fault.
- **TardyMessageIsFault**: an enclave with `maxwait` gets a message for a tag it passed. For a
  supervised receiver this is a `Tardy` fault at the tag of the late delivery. Unsupervised: the
  value is delivered late; no error.
- **FaultDelivered**: the nearest supervisor gets the fault one microstep after its tag.
- **UnsupervisedFaultFailsRun**: a fault without a supervisor (also an escalation at the top)
  fails the run.
- **ResumeChild**, **RestartChildren**, **RestartIntensityExceeded**, **StopChildren**,
  **EscalateFault**, **SwitchToFallbackMode**: the directives, as above.
- **ChildStopsReacting**: a stopped child drops its pending events, stashed mode events and armed
  watchdogs, and no longer reacts.
- **ChildStartsFresh**: a restarted child starts from its declaration.

Invariants:

- **FaultOneMicrostepLater**: a fault detected at (t, m) is present at (t, m + 1).
- **SupervisedAreOwnChildren** and **OneSupervisorPerChild**: assembly rejects a supervisor of a
  grandchild and a child with two supervisors.
- **TraceIndependentOfWorkers**: supervised programs give one trace for 1 and 4 workers.

## Real time

Whether a deadline miss, a tardy message or a real-time watchdog expiry happens depends on
physical time, as in LF. Its tag does not. The scenarios for these cases use wide margins (80 ms
watchdog with 10 ms kicks, 25 ms block for a 10 ms deadline) or force the outcome. The
TardyMessageIsFault scenario forces it: the sender enclave sends only one message, at 50 ms. It
waits on a latch, and the receiver enclave opens the latch when `maxwait` lets it begin 50 ms. So
the message is late on any machine. The receiver then waits at 100 ms on a second latch, which the
sender opens at (50 ms, 1), after the end of its tag 50 ms put the message in the receiver's
queue. So the late message is delivered before the receiver leaves 100 ms, never dropped after
the last tag. An earlier version sent at every tick: under CPU load the sender's 0 ms and 100 ms
messages were also late (two or three `Tardy` faults), 2 of 20 runs.

## Deviations from upstream

- **The whole feature is an extension.** Lingua Franca and its runtimes (reactor-c, -cpp, -ts,
  -rs, -uc) have no supervision. In LF an exception in a reaction ends the program; a deadline
  violation runs a handler; a tardy message runs a `tardy` handler or prints an error. The
  sources are Erlang/OTP (strategies, intensity, escalation, child specs) and Pekko
  (resume/restart/stop/escalate, backoff).
- **Why it keeps determinism.** A fault is detected at a tag. It is delivered at the next
  microstep, and every directive applies at tags computed from the fault's tag and from logical
  durations (restart delay, intensity window) only. Faults are plain data (names and the error
  text, no `Throwable`, no physical time), so they are equal across runs and runtimes. A failed
  reaction commits nothing, so partial effects cannot depend on scheduling. The restart window
  counts logical time, not wall-clock time as OTP does. Hence the trace of a program with given
  inputs is one, for any worker count and both runtimes (scenario
  "TraceIndependentOfWorkers"; cross-family equality in `crosscheck`). Only *whether* a physical
  fault happens depends on physical time, which is already so in LF.
- A reaction that declares a checked exception (`.throws[X]`) must be supervised (or in a
  federate). LF has no checked exceptions; this ties Scala's `CanThrow` to OTP supervision, so a
  declared failure always has a handler.
- Unsupervised tardiness is no error (as LF, which prints and goes on); an unsupervised crash
  stays an error.
- Supervised children may not be or contain enclaves: a restart would change another enclave's
  scheduler from the wrong thread. Supervise inside the enclave.
