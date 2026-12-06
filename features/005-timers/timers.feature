Feature: Timers
  A timer makes events at fixed logical times: the first at its offset, then one per period.
  Spec: specs/005-timers.allium. Document: docs/features/005-timers.md.

  @obligation:rule-success.TimerArmsAtStart
  Scenario: rule TimerArmsAtStart — the first event is at the offset
    Given a timer "t" with offset 30 ms and period 100 ms
    When the program runs in fast mode with timeout 250 ms
    Then timer "t" fires at the times 30 ms, 130 ms, 230 ms

  @obligation:rule-success.TimerArmsAtStart
  Scenario: rule TimerArmsAtStart — an offset after the timeout arms no event; the run starves at (0, 1)
    Given a timer "t" with offset 50 ms and period 10 ms
    When the program runs in fast mode with timeout 30 ms
    Then timer "t" never fires
    And the run ends at the tag (0 ms, 1)

  @obligation:rule-success.TimerFires @obligation:derived.Timer.is_periodic
  Scenario: rule TimerFires — a periodic timer fires once per period
    Given a timer "t" with offset 0 ms and period 10 ms
    When the program runs in fast mode with timeout 35 ms
    Then timer "t" fires at the times 0 ms, 10 ms, 20 ms, 30 ms

  @obligation:rule-failure.TimerFires.1
  Scenario: rule TimerFires — a timer without a period fires only once
    Given a timer "t" with offset 5 ms and no period
    When the program runs in fast mode with timeout 50 ms
    Then timer "t" fires at the times 5 ms
    And timer "t" fires only once

  @obligation:rule-failure.TimerFires.1 @obligation:derived.Timer.is_periodic
  Scenario: rule TimerFires — a period of 0 is one-shot, as no period
    Given a timer "t" with offset 5 ms and period 0 ms
    When the program runs in fast mode with timeout 50 ms
    Then timer "t" fires at the times 5 ms
    And timer "t" fires only once

  @obligation:rule-failure.TimerFires.2
  Scenario: rule TimerFires — a timer fires no more after the program stops
    Given a timer "t" with offset 0 ms and period 10 ms
    And the program requests stop at the first timer event at or after 20 ms
    When the program runs in fast mode with timeout 100 ms
    Then timer "t" fires at the times 0 ms, 10 ms, 20 ms

  @obligation:rule-failure.TimerFires.3
  Scenario: rule TimerFires — no event after the timeout; an event at the timeout fires
    Given a timer "t" with offset 0 ms and period 10 ms
    When the program runs in fast mode with timeout 30 ms
    Then timer "t" fires at the times 0 ms, 10 ms, 20 ms, 30 ms

  @obligation:rule-entity-creation.TimerFires.1 @obligation:invariant.TimerEvent.AtMicrostepZero
  Scenario: rule TimerFires — every timer event is at microstep 0
    Given a timer "t" with offset 0 ms and period 10 ms
    When the program runs in fast mode with timeout 30 ms
    Then every event of timer "t" is at microstep 0

  @obligation:rule-success.TimerArmsAtStart @obligation:rule-failure.TimerFires.1
  Scenario: rule TimerArmsAtStart, TimerFires — a timer without arguments fires once, with startup
    Given a timer "t" without arguments
    When the program runs in fast mode with timeout 10 ms
    Then timer "t" fires only once
    And timer "t" fires at the tag of startup

  @obligation:rule-success.TimerFires
  Scenario: rule TimerFires — in real time a timer fires at the tags of fast mode
    Given a timer "t" with offset 2 ms and period 5 ms
    When the program runs in real time with timeout 20 ms
    Then timer "t" fires at the times 2 ms, 7 ms, 12 ms, 17 ms

  @obligation:invariant.NoEventBeforeOffset
  Scenario: invariant NoEventBeforeOffset — for any schedule, the events are exactly offset + k × period
    Then for any offset and period, the timer fires exactly at offset + k × period up to the timeout

  @obligation:invariant.SameScheduleSameTags
  Scenario: invariant SameScheduleSameTags — two timers with one schedule are simultaneous
    Given a timer "a" with offset 3 ms and period 7 ms
    And a timer "b" with offset 3 ms and period 7 ms
    When the program runs in fast mode with timeout 30 ms
    Then timers "a" and "b" fire at the same tags
    And for any offset and period, two timers with that schedule fire at the same tags

  @obligation:rule-success.TimerFires @obligation:rule-failure.TimerFires.1
  Scenario: rule TimerFires — a timer is present only at its own events (LF test TimerIsPresent.lf)
    Given timers "a" (0, 5 ms), "b" (1 ms, 5 ms) and "c" (1 ms, one-shot) trigger one reaction that logs which are present
    When the program runs in fast mode with timeout 7 ms
    Then the reaction logs the present timers "0 ms: a; 1 ms: b c; 5 ms: a; 6 ms: b"
