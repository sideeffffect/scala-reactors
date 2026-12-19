# Watchdogs

A watchdog detects that something did not happen in time. A reaction **starts** it; another
start before the expiration **restarts** it ("kicks" it). If no reaction restarts or stops it in
time, it **expires**: its handler runs and the watchdog triggers reactions at its expiration
tag. The expiration is logical time: start tag + timeout + extra.

| Artefact | Path |
|---|---|
| Spec | [`specs/014-watchdogs.allium`](../../specs/014-watchdogs.allium) |
| Scenarios | [`features/014-watchdogs/`](../../features/014-watchdogs/) |
| Code | `modules/core/src/reactors/cap/Reactor.scala` (`Reactor.watchdog`), `cap/Builders.scala` (`WatchdogBuilder`), `Model.scala` (`Watchdog`); `Engine.scala` (`watchdogStart`, `watchdogStop`, `claimExpired`, `handlerError`, `HandlerCtx`, `armedOnly`); `Assembly.scala` (handler effects) |
| Wiki | [Runtime Implementation](../../wiki/project/runtime-implementation.md) (Watchdogs), [LF Advanced Features](../../wiki/reactors/lf-advanced-features.md) (Watchdogs), [Feature Interplay](../../wiki/project/feature-interplay.md) |
| Sources | [reactor-c watchdog.c and CWatchdogGenerator](../../raw/runtimes/2026-12-02-reactor-c-watchdog.md), [starvation](../../raw/runtimes/2026-12-03-reactor-c-watchdog-starvation.md), [Asch et al. 2025](../../raw/papers/2025-04-01-asch-et-al-software-defined-watchdog-timers.md) |

## Declaring a watchdog

```scala
final class Watcher extends Reactor:
  val t: Timer^ = timer(Duration.Zero, 10.ms)
  val handled: State.Of[Int, this.type]^ = state(0)
  val fired: Output[Int]^ = output[Int]
  val w: Watchdog^ = watchdog(25.ms).writes(handled)(handled.update(_ + 1)) // handler
  reaction(t).effects(w)(w.start())                                          // start or restart
  reaction(w).effects(fired).reads(handled)(fired.set(handled.get))
```

```lf
watchdog w(25 ms) {= self->handled++; =}
reaction(t) -> w {= lf_watchdog_start(w, 0); =}
reaction(w) -> fired {= lf_set(fired, self->handled); =}
```

| Operation | Scala | LF (C) | Effect |
|---|---|---|---|
| start | `w.start(extra)` or pure `w.started(extra)` | `lf_watchdog_start(w, extra)` | expiration = now + timeout + extra |
| stop | `w.stop()` or pure `w.stopped` | `lf_watchdog_stop(w)` | disarmed |
| react | `reaction(w)` | `reaction(w)` | runs at the expiry tag |

A reaction must declare the watchdog as an effect to start or stop it. In a static reaction this is
a compile-time check: without `.effects(w)`, `w.start()` is a capture-checking error
(``Reference `UndeclaredUse.this.w` is not included in the allowed capture set``). A dynamic reaction
is checked at run time. The handler may read and write the state that it declares
(`.reads(s)`, `.writes(s)`), schedule the actions it declares (`watchdog(d).effects(a)(...)`), read
physical time and request a stop. Its context is a `ClockCtx` (034), and its effects are typed
`Action[?]`: a port, a mode transition or a watchdog as a handler effect, a port write, a mode
switch, a watchdog start and `updateDeadline` are compile errors. A handler reads no port: no port
is in its capture set. The engine still checks all of these at run time, for code the types do not
see (dynamic reactions, LF programs elaborated at run time).

## Life of a watchdog

```mermaid
stateDiagram-v2
  [*] --> Idle
  Idle --> Armed: start (expiration = now + timeout + extra)
  Armed --> Armed: start again (new expiration)
  Armed --> Idle: stop
  Armed --> Expired: expiration reached,\nnot restarted, program not starved
  Expired --> Idle: handler ran,\nw present at (expiration, 0)
```

A watchdog that expired can be started again. reactor-c does the same: after the handler the
expiration is `NEVER` and the watchdog thread waits for the next start.

## Example: kicks every 10 ms, timeout 25 ms

```mermaid
gantt
  title Watcher: kicks at 0, 10, 20 ms; timeout 25 ms
  dateFormat x
  axisFormat %L ms
  section kicks
  start (exp 25) :milestone, 0, 0
  start (exp 35) :milestone, 10, 0
  start (exp 45) :milestone, 20, 0
  section watchdog
  expiry at 45 ms :crit, milestone, 45, 0
```

Only the last start counts: the expiry is at (45 ms, 0), in fast mode and in real time.

## Real time: handler thread and loop

In real time the expiry is physical time passing the expiration. A handler thread sleeps until
then. The engine loop also checks: before it begins a tag t, it claims every armed expiry at or
before t that no handler thread fired. Both sides use a compare-and-set on the watchdog's
generation under the owner's lock, so exactly one of them fires the expiry.

```mermaid
sequenceDiagram
  participant R as reaction (kick)
  participant H as handler thread
  participant L as engine loop
  R->>H: start: generation g, expiration 45 ms
  Note over H: thread lags (CPU load) or is blocked
  L->>L: next tag 50 ms: physical time passed 45 ms
  L->>L: CAS generation g→g+1 under owner lock: won
  L->>L: run handler, queue expiry at (45 ms, 0)
  L->>L: go back: process (45 ms, 0) first
  H-->>H: later: CAS fails, nothing happens
```

So a lagging handler thread neither loses an expiry nor moves it to a later tag. Only a real
hang of the loop itself (a reaction that blocks) lets the handler thread decide alone; then the
expiry is still at (expiration, 0) when that tag is in the future.

A start whose arming runs after its expiration (the loop lags) fires at once, on a handler
thread, without the timer thread. So whether a real-time watchdog that is restarted every period
expires early depends on the lag of the restarts; the real-time scenarios give the restarts
190 ms of slack (200 ms watchdog, 10 ms period), also the one with the blocked timer thread.

The scenario "a slow reaction elsewhere delays the restart" forces that hang without a time
margin: a reaction at 50 ms blocks until the watchdog handler has run (a latch), so the restart at
100 ms comes after physical time passed the expiration at 150 ms on any machine. An earlier version
slept 400 ms at 250 ms and needed the restarts at 100 and 200 ms to be less than 50 ms late; under
CPU load the first expiry came at 150 ms instead of 350 ms (1 of 30 runs with 64 busy processes).

## Rules

- **WatchdogStarts**: expiration = current logical time + timeout + extra. A new start replaces
  the old expiration.
- **WatchdogStops**: the watchdog is disarmed.
- **StaticWatchdogUseChecked**: a static reaction that starts or stops a watchdog it does not
  declare as an effect does not compile.
- **UndeclaredWatchdogUseFailsRun**: a dynamic reaction that starts or stops a watchdog it does
  not declare as an effect fails the run.
- **WatchdogExpires**: the expiration is reached and the watchdog was not restarted or stopped.
  The handler runs, then the watchdog is present at (expiration, 0). An armed watchdog is no
  event: without keepalive and without other events the program stops first (reactor-c).

Invariants:

- **ExpiryAtLogicalExpiration**: the expiry is at the expiration, also in real time.
- **HandlerEffectsAreOwnActions**: a handler effect that is not an action does not compile
  (`Required: reactors.cap.Action`); assembly rejects an action of another reactor.
- **HandlerExcludesOwnerReactions**: the handler never runs while a reaction of its reactor runs.

## Deviations from upstream

- **Undeclared watchdog use is a compile error.** reactor-c rejects it in the code generator, so
  a C program never runs with it. Here a static reaction gets the same check from capture checking
  (StaticWatchdogUseChecked). The run-time check stays for dynamic reactions and for LF programs
  that are elaborated at run time, which the compiler does not see.

- **The handler sees physical time** (034): it gets a `ClockCtx` (physical time, no deadline).
  Starting or stopping a watchdog needs the watchdog among the reaction's effects at compile time.
- **Handler effects are actions only.** reactor-c (`CWatchdogGenerator`) also accepts modes as
  handler effects. Here a mode switch from a handler thread is not supported: the handler
  schedules an action, and a reaction to it switches the mode (034 deviation 7).
- **Fast mode** has no physical time, so the expiry is a logical event: logical time reaches the
  expiration. reactor-c supports watchdogs only in the threaded runtime with physical time. Fast
  and real-time runs give the same expiry tag (scenario "in real time the expiry is at the tag
  of fast mode").
- **Order of handler and trigger.** reactor-c queues the trigger first, then runs the handler;
  this runtime runs the handler first, then queues the trigger. Both happen under the owner's
  lock, and the owner's reactions take the same lock, so no reaction can see the difference.
- **The loop claims lagging expiries** (generation compare-and-set). In reactor-c a starved
  watchdog thread can make the expiry late (at "current tag + 1 microstep"). Here the expiry
  stays at (expiration, 0) unless the loop itself is blocked in a reaction. This only removes a
  source of timing dependence.
- **Handler errors.** A handler that throws in a supervised reactor is a `Crashed` fault and its
  writes are lost ([Supervision](013-supervision.md)). Unsupervised, the run fails. reactor-c has
  no exceptions.
