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
| Spec | [`features/013-supervision/013-supervision.allium`](013-supervision.allium) |
| Scenarios | [`features/013-supervision/supervision.feature`](supervision.feature) |
| Code | `modules/core/src/reactors/Supervision.scala` (`Thrown`, `Fault`, `Directive`, `RestartScope`, `Strategy`: `decide`, `onCrash`); `Throwing.scala` (`.throws[X]`); `Model.scala` (`Supervisor`, `Reaction.deadlineFault`, `Child(r, enclave = true, maxwait = ...)`); `Engine.scala` (`raise`, `raiseTo`, `tardy`, `affected`, `deliver`, `plan`, `stopTree`, `startTree`); LF form in `modules/lf/src/reactors/tools/SupervisionLf.scala` |
| ADR | [0003 Supervise faults as logical events](../../docs/adr/0003-supervise-faults-as-logical-events.md) |
| Wiki | [Deterministic Supervision](../../wiki/project/deterministic-supervision.md), [Dynamism, Location Transparency and Supervision](../../wiki/concurrency/dynamism-location-supervision.md), [Actors vs Reactors](../../wiki/concurrency/actors-vs-reactors.md) |
| Sources | [OTP supervisor](../../raw/concurrency/2026-12-06-erlang-otp-supervisor-behaviour.md), [Pekko supervision](../../raw/concurrency/2026-12-06-pekko-supervision-and-monitoring.md), [Pekko typed fault tolerance](../../raw/concurrency/2026-12-06-pekko-typed-fault-tolerance.md) |

## Declaring a supervisor

```scala
final class Controller extends Stateless:
  val pR: Primary = Primary()
  val p: Child.One[Primary] = Child(pR)
  val bR: Backup = Backup()
  val b: Child.One[Backup] = Child(bR)
  val normal: Mode[Rec] = Mode[Rec](initial = true)
  val degraded: Mode[Rec] = Mode[Rec]()
  val sup: Supervisor = Supervisor(
    Strategy.oneForOne
      .intensity(3, 1.sec)        // at most 3 restarts within 1 s of logical time
      .restartAfter(10.ms)        // restart 10 ms after the fault
      .watching(pR.wd)            // expiry of pR.wd is a fault
      .on(FaultKind.WatchdogExpired, Directive.switch(degraded.reset))
      .onCrash[DeviceError](Directive.Resume), // a crash by a DeviceError: resume
    p
  )
  val log: Output[Vector[Fault]] = Output[Vector[Fault]]
  override def children = Vector(p, b)
  override def modes = Vector(normal, degraded)
  override def supervisors = Vector(sup)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S].on(sup.faults).effects(log)((s, v) => (s, log := v.get(sup.faults)))
  )
```

```lf
@supervise(children = "p", max_restarts = 3, within = 1 sec, restart_after = 10 ms,
  watch = "p.wd", on_watchdog_expired = "reset(Degraded)")
logical action sup: Vector<Fault>
reaction(sup) -> log {= (s, v) => (s, log := v.get(sup)) =}
```

`sup.faults` is an ordinary logical action of type `Vector[Fault]`: all faults of one tag. A
reaction can read it, and modes stash it like other actions.

| Strategy part | Default (OTP) | Meaning |
|---|---|---|
| scope | `OneForOne` | which children a restart or stop affects |
| default directive | `Restart` | the directive for a fault kind without a rule |
| rules (`on(kind, d)`) | none | a directive per fault kind |
| crash rules (`onCrash[X](d)`) | none | a directive for a crash by the type of its exception (`X` or a subclass) |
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
  deliver --> decide{"directive<br/>(crash rule, kind rule, default)"}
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

## Typed faults

Owner decision E6 ([design](../../wiki/project/functional-capability-layer.md)): a body declares
the checked exceptions it may throw, and a strategy can decide by the exception type.

```scala
import language.experimental.saferExceptions

class DeviceError(message: String) extends Exception(message)
final class DeviceTimeout(message: String) extends DeviceError(message)

final class Sensor extends Reactor:
  // ...
  override def reactions = Vector(
    Reaction[S].on(t).effects(out).throws[DeviceError] { (s, v) =>
      if broken then throw DeviceTimeout("no answer") // a DeviceError: declared
      (s.withN(s.n + 1), out := s.n + 1)
    }
  )

val strategy = Strategy.oneForOne
  .otherwise(Directive.Stop)
  .on(FaultKind.Crashed, Directive.Restart)  // other crashes: restart
  .onCrash[DeviceError](Directive.Resume)    // a DeviceError or a subclass: resume
```

- **`.throws[X]`** gives the body a `CanThrow[X]` (Scala's `saferExceptions`). A body that throws
  a checked exception it does not declare does not compile: "The capability to throw exception
  Overheated is missing". `.throws` comes last in the builder chain and may repeat
  (`.throws[A].throws[B]`).
- **A crash is plain data.** `Fault.Crashed(reactor, reaction, error)` has `error: Thrown`:
  `text` (the exception's `toString`) and `types` (its class name and the names of its
  superclasses, nearest first, up to `java.lang.Throwable`). The kernel computes them where it
  catches the exception. `Thrown` prints as its text, so traces stay short; `types` follow from
  the class name.
- **`onCrash[X](d)`** takes the class name from a `ClassTag[X]`; `onCrashOf(name, d)` takes the
  JVM binary name, for strategies built from data.

```mermaid
flowchart TD
  f["fault"] --> k{"kind = Crashed?"}
  k -- no --> kr
  k -- yes --> t["for each type of the exception,<br/>nearest first: class, superclass, ..."]
  t --> m{"a crash rule<br/>for this type?"}
  m -- yes --> d1["that rule's directive"]
  m -- "no, next type" --> t
  t -- "no type left" --> kr{"a rule for the kind?"}
  kr -- yes --> d2["the kind rule's directive"]
  kr -- no --> d3["the default directive"]
```

Precedence: the crash rule of the nearest type, then the rule for the fault kind, then the
default. The order in which the rules were added does not matter: for a `DeviceTimeout`, a rule
for `DeviceTimeout` beats a rule for `DeviceError`, which beats one for `Exception`. A later
`onCrash` for the same class replaces the earlier one, as `on` does for a kind. Crash rules apply
only to `Crashed` faults: an `Escalated` crash at the next supervisor is decided by kind.

Limits, with reasons:

- **`.throws` is experimental.** `CanThrow` is `@experimental`, so a file with `saferExceptions`
  is experimental, and so is every definition that refers to it, up to the program's entry point
  (in the feature tests: `TypedFaultSteps`, `AllSteps` and the Typelevel `Glue` are
  `@experimental`; register S8-1).
- **Only checked exceptions are tracked.** A `RuntimeException` or an `Error` needs no
  declaration (Scala's rule), and the check works only in a file that imports `saferExceptions`;
  elsewhere Scala treats every exception as unchecked. The crash is a fault in every case.
- **Safe code cannot make `java.io` exceptions.** Safe mode allows only safe or `@assumeSafe`
  classes; `java.io.IOException` is neither, `java.lang` exceptions are allowed. A reactor's
  checked exceptions are its own classes (as `DeviceError`). A type argument is no reference:
  `.throws[java.io.IOException]` compiles.
- **No LF form.** Exception types belong to the target language (the C target has no
  exceptions). The LF exporter reports a strategy with crash rules as "rules by exception type
  (onCrash) have no LF form" instead of dropping them.

## Rules

- **BodyThrowsCheckedException**: a body may throw a checked exception only if its reaction
  declares it with `.throws[X]`; an undeclared one does not compile.
- **CrashRuleDecides**: for a crash, the crash rule of the nearest type of the exception decides,
  before the kind rule and the default. Not for other fault kinds; without a matching crash rule,
  the kind rule or the default decides.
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
watchdog with 10 ms kicks), run under a virtual clock (a 25 ms body cost for a 10 ms deadline, an
80 ms cost for a late message: a pure body cannot sleep, so a slow body is a cost of the test
platform, `BodyTime.Virtual`). In the TardyMessageIsFault scenario the sender enclave sends only
one message, at 50 ms, from a body that costs 300 ms of virtual time. So the message leaves at
350 ms, after `maxwait` (20 ms) let the receiver enclave begin 50 ms at 70 ms; the receiver is then
at 300 ms and gets the message at (300 ms, 1), long before the last tag (1 s). The scenario checks
both times (the sender's `physicalNow` at the end of the body and the receiver's physical time at
50 ms) and the exact tag of the fault. The scenario for an unsupervised sink checks that the
messages of 50 ms and 100 ms really come late, at (100 ms, 1) and (100 ms, 2), and that no fault is
raised. Both run under the virtual clock: the engine schedules the maxwait wake through the
platform (`Platform.wakeAfter`), so the virtual clock sees it. Earlier versions held the message
with latches in the bodies, then ran on the real clock with a 280 ms margin; bodies are pure now
(D6). A version that sent at every tick had the 0 ms and 100 ms messages late too under CPU load
(two or three `Tardy` faults), 2 of 20 runs.

## Deviations from upstream

- **The whole feature is an extension.** Lingua Franca and its runtimes (reactor-c, -cpp, -ts,
  -rs, -uc) have no supervision. In LF an exception in a reaction ends the program; a deadline
  violation runs a handler; a tardy message runs a `tardy` handler or prints an error. The
  sources are Erlang/OTP (strategies, intensity, escalation, child specs) and Pekko
  (resume/restart/stop/escalate, backoff).
- **Why it keeps determinism.** A fault is detected at a tag. It is delivered at the next
  microstep, and every directive applies at tags computed from the fault's tag and from logical
  durations (restart delay, intensity window) only. Faults are plain data (names, the error
  text and the exception's type names, no `Throwable`, no physical time), so they are equal across runs and runtimes. A failed
  reaction commits nothing, so partial effects cannot depend on scheduling. The restart window
  counts logical time, not wall-clock time as OTP does. Hence the trace of a program with given
  inputs is one, for any worker count and both runtimes (scenario
  "TraceIndependentOfWorkers"; cross-family equality in `crosscheck`). Only *whether* a physical
  fault happens depends on physical time, which is already so in LF.
- **Directives by exception type** (`onCrash`) follow Pekko typed, which decides "when certain
  types of exceptions are thrown" with `supervise(b).onFailure[E](strategy)`. Pekko nests one
  `supervise` per exception type, and the innermost one that matches decides: the order of
  nesting matters. Here the nearest type wins whatever the order of the rules, so adding a rule
  for an unrelated type cannot change a decision.
- Unsupervised tardiness is no error (as LF, which prints and goes on); an unsupervised crash
  stays an error.
- Supervised children may not be or contain enclaves: a restart would change another enclave's
  scheduler from the wrong thread. Supervise inside the enclave.
