Feature: Watchdogs
  A reaction starts a watchdog; if no reaction restarts or stops it in time, it expires at its
  logical expiration: its handler runs and it triggers reactions there.
  Spec: specs/014-watchdogs.allium. Document: docs/features/014-watchdogs.md.

  @obligation:rule-success.WatchdogStarts @obligation:rule-success.WatchdogExpires
  @obligation:rule-entity-creation.WatchdogExpires.1
  Scenario: rule WatchdogStarts, WatchdogExpires — the expiry is at the last start + timeout
    # Starts at 0, 10 and 20 ms; the handler runs before the reaction of the expiry.
    Given a watcher that restarts a 25 ms watchdog every 10 ms for 3 ticks
    When the program runs in fast mode with timeout 200 ms
    Then the watchdog fires only at "45 ms" with 1 handler run before

  @obligation:rule-failure.WatchdogExpires.1
  Scenario: rule WatchdogExpires — a restart replaces the earlier expiration, which does not fire
    # Without the restarts at 10 and 20 ms the watchdog would expire at 25 ms.
    Given a watcher that restarts a 25 ms watchdog every 10 ms for 3 ticks
    When the program runs in fast mode with timeout 200 ms
    Then the watchdog fires only at "45 ms" with 1 handler run before

  @obligation:rule-failure.UndeclaredWatchdogUseFailsRun.1
  Scenario: rule UndeclaredWatchdogUseFailsRun — a reaction that declares its watchdog starts it without an error
    Given a watcher that restarts a 25 ms watchdog every 10 ms for 3 ticks
    When the program runs in fast mode with timeout 200 ms
    Then the watchdog fires only at "45 ms" with 1 handler run before

  @obligation:rule-success.WatchdogStops @obligation:rule-failure.WatchdogExpires.1
  Scenario: rule WatchdogStops, WatchdogExpires — stop disarms; start with extra delays the expiry
    Given a watchdog "w" started at startup and stopped at 5 ms, and a watchdog "v" started at startup with 7 ms extra, both of 10 ms
    When the watchdog program runs in fast mode until it stops
    Then only watchdog "v" fires, at 17 ms

  @obligation:rule-success.WatchdogStarts
  Scenario: rule WatchdogStarts — the pure start effect arms the watchdog
    Given a 3 ms watchdog started at startup with the pure start effect
    When the watchdog program runs in fast mode until it stops
    Then the expiry reaction sees an elapsed time of 3 ms

  @obligation:rule-success.WatchdogStarts
  Scenario: rule WatchdogStarts — a watchdog that expired can be started again
    Given a 15 ms watchdog started at startup and started again at 30 ms
    When the watchdog program runs in fast mode until it stops
    Then the watchdog fires at "15 ms, 45 ms"

  @obligation:rule-failure.WatchdogExpires.2
  Scenario: rule WatchdogExpires — an armed watchdog alone does not keep the program alive (reactor-c)
    Given a 3 ms watchdog started at startup and no other event
    When the watchdog program runs in fast mode until it stops
    Then the program stops at 0 ms microstep 1 and the watchdog never fires

  @obligation:rule-success.WatchdogExpires
  Scenario: rule WatchdogExpires — with keepalive an armed watchdog expires
    Given a 3 ms watchdog started at startup and no other event
    When the watchdog program runs in fast mode with keepalive and timeout 10 ms
    Then the watchdog fires at "3 ms"

  @obligation:rule-success.UndeclaredWatchdogUseFailsRun @obligation:rule-failure.WatchdogStarts.1
  Scenario: rule UndeclaredWatchdogUseFailsRun, WatchdogStarts — a dynamic reaction cannot start a watchdog it does not declare
    Given a reaction that starts a watchdog it does not declare as an effect
    When the watchdog program runs in fast mode until it stops
    Then the run fails with an error that the watchdog "is not among its effects"

  @obligation:rule-success.UndeclaredWatchdogUseFailsRun @obligation:rule-failure.WatchdogStops.1
  Scenario: rule UndeclaredWatchdogUseFailsRun, WatchdogStops — a dynamic reaction cannot stop a watchdog it does not declare
    Given a reaction that stops a watchdog it does not declare as an effect
    When the watchdog program runs in fast mode until it stops
    Then the run fails with an error that the watchdog "is not among its effects"

  @obligation:invariant.HandlerEffectsAreOwnActions
  Scenario: invariant HandlerEffectsAreOwnActions — handler effects must be actions of the same reactor
    Given a watchdog whose handler declares an action of a child as its effect
    When the watchdog program runs in fast mode until it stops
    Then assembly fails because the watchdog handler effect "is not an action of"

  @obligation:invariant.HandlerEffectsAreOwnActions
  Scenario: invariant HandlerEffectsAreOwnActions — a port as a handler effect does not compile
    Given the safe source:
      """
      class Dog extends Reactor:
        val out = output[Int]
        val w = watchdog(3.ms).effects(out)(())
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Required: reactors.cap.Action"

  @obligation:rule-failure.WatchdogExpires.1
  Scenario: rule WatchdogExpires — in real time a watchdog restarted in time never expires
    # Physical by nature: each restart must take effect less than 300 - 20 = 280 ms late.
    Given a watcher that restarts a 300 ms watchdog every 20 ms for 100 ticks
    When the watchdog program runs in real time with timeout 400 ms
    Then the watchdog never fires

  @obligation:invariant.ExpiryAtLogicalExpiration
  Scenario: invariant ExpiryAtLogicalExpiration — a slow reaction elsewhere delays the restart; the expiry tag is logical
    # The reaction elsewhere waits for the handler, so the restart at 100 ms is late on any machine
    # (a 400 ms sleep at 250 ms needed timely restarts at 100 and 200 ms: 50 ms of slack).
    Given a watcher that restarts a 150 ms watchdog every 100 ms, and a reaction elsewhere that blocks at 50 ms until the watchdog handler has run
    When the watchdog program runs in real time with timeout 400 ms
    Then the nested watcher first fires at 150 ms, after 1 or 2 handler runs

  @obligation:invariant.ExpiryAtLogicalExpiration
  Scenario: invariant ExpiryAtLogicalExpiration — a blocked watchdog timer thread neither loses nor moves the expiry
    # No handler thread fires: the loop claims the expiry before it begins a later tag. A start
    # whose arming runs after its expiration fires at once, without the timer thread; so the
    # restarts at 10 and 20 ms must be less than 200 - 10 = 190 ms late (a 25 ms watchdog left
    # 15 ms: it fired at 35 ms under CPU load).
    Given a watcher that restarts a 200 ms watchdog every 10 ms for 3 ticks
    And the watchdog timer thread is blocked during the run
    When the watchdog program runs in real time with timeout 400 ms
    Then the watchdog fires only at "220 ms" with 1 handler run before

  @obligation:invariant.ExpiryAtLogicalExpiration
  Scenario: invariant ExpiryAtLogicalExpiration — in real time the expiry is at the tag of fast mode
    # Physical by nature: a restart at 10 or 20 ms must take effect before the previous start
    # expires, so the loop may lag at most 200 - 10 = 190 ms (a 25 ms watchdog left 15 ms: too
    # little under CPU load). The blocked-timer scenario above is the logical check.
    Given a watcher that restarts a 200 ms watchdog every 10 ms for 3 ticks
    When the watchdog program runs in real time with timeout 400 ms
    Then the watchdog fires only at "220 ms" with 1 handler run before

  @obligation:invariant.HandlerExcludesOwnerReactions
  Scenario: invariant HandlerExcludesOwnerReactions — in real time the handler waits for the owner's running reaction
    # keepalive: an armed watchdog is no event, so without it the program may stop before the expiry.
    Given a 1 ms watchdog started by a startup reaction that then blocks 100 ms
    When the watchdog program runs in real time with keepalive and timeout 300 ms
    Then the expiry reaction sees the state the handler wrote after the startup reaction

  @obligation:rule-success.StaticWatchdogUseChecked @obligation:rule-entity-creation.StaticWatchdogUseChecked.1
  Scenario: rule StaticWatchdogUseChecked — a static reaction that starts an undeclared watchdog does not compile
    Given the capture-checked source:
      """
      final class UndeclaredUse extends Reactor:
        val w: Watchdog^ = watchdog(3.ms)(())
        reaction(startup)(w.start())
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Reference `UndeclaredUse.this.w` is not included in the allowed capture set"

  @obligation:rule-success.StaticWatchdogUseChecked @obligation:rule-entity-creation.StaticWatchdogUseChecked.1
  Scenario: rule StaticWatchdogUseChecked — a static reaction that stops an undeclared watchdog does not compile
    Given the capture-checked source:
      """
      final class UndeclaredUse extends Reactor:
        val w: Watchdog^ = watchdog(3.ms)(())
        reaction(startup)(w.stop())
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Reference `UndeclaredUse.this.w` is not included in the allowed capture set"

  @obligation:rule-failure.StaticWatchdogUseChecked.1
  Scenario: rule StaticWatchdogUseChecked — a static reaction that declares its watchdog compiles
    Given the capture-checked source:
      """
      final class Declared extends Reactor:
        val t: Timer^ = timer(Duration.Zero, 10.ms)
        val handled: State.Of[Int, this.type]^ = state(0)
        val w: Watchdog^ = watchdog(25.ms).writes(handled)(handled.update(_ + 1))
        reaction(t).effects(w)(w.start())
        reaction(startup).effects(w)(w.stop())
      """
    When the source is compiled
    Then it compiles without errors
