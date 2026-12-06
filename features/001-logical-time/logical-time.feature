Feature: Logical time
  A tag (time, microstep) orders events. Delay 0 gives the next microstep; a positive delay gives
  (time + delay, 0). Time values have LF units and an LF source form.
  Spec: specs/001-logical-time.allium. Document: docs/features/001-logical-time.md.

  @obligation:rule-success.ZeroDelayIsNextMicrostep @obligation:rule-entity-creation.ZeroDelayIsNextMicrostep.1
  Scenario: rule ZeroDelayIsNextMicrostep — delay 0 gives the next microstep at the same time
    Given a tag at time 5 ms and microstep 2
    When that tag is delayed by 0 ms
    Then the delayed tag is at time 5 ms and microstep 3

  @obligation:rule-failure.ZeroDelayIsNextMicrostep.1
  Scenario: rule ZeroDelayIsNextMicrostep — a positive delay does not keep the time
    Given a tag at time 5 ms and microstep 2
    When that tag is delayed by 1 ns
    Then the delayed tag is at time 5000001 ns and microstep 0

  @obligation:rule-success.PositiveDelayResetsMicrostep @obligation:rule-entity-creation.PositiveDelayResetsMicrostep.1
  Scenario: rule PositiveDelayResetsMicrostep — a positive delay adds the time and resets the microstep
    Given a tag at time 5 ms and microstep 2
    When that tag is delayed by 10 ms
    Then the delayed tag is at time 15 ms and microstep 0

  @obligation:rule-failure.PositiveDelayResetsMicrostep.1
  Scenario: rule PositiveDelayResetsMicrostep — delay 0 does not reset the microstep
    Given a tag at time 5 ms and microstep 2
    When that tag is delayed by 0 ms
    Then the delayed tag is at time 5 ms and microstep 3

  @obligation:rule-failure.PositiveDelayResetsMicrostep.2 @obligation:rule-success.ForeverDelayNeverArrives @obligation:rule-entity-creation.ForeverDelayNeverArrives.1
  Scenario: rule ForeverDelayNeverArrives — a delay of forever gives the tag forever
    Given a tag at time 5 ms and microstep 2
    When that tag is delayed by forever
    Then the delayed tag is the tag forever
    And for any tag, a delay of forever gives the tag forever

  @obligation:rule-failure.ForeverDelayNeverArrives.1
  Scenario: rule ForeverDelayNeverArrives — a finite delay gives a finite tag
    Given a tag at time 5 ms and microstep 2
    When that tag is delayed by 1 week
    Then the delayed tag is at time 604800005 ms and microstep 0

  Scenario: for any tag and delay, the delayed tag follows the two delay rules
    Then for any tag and delay, delay 0 is the next microstep and a positive delay resets the microstep

  @obligation:derived.TimeValue.is_zero
  Scenario: derived TimeValue.is_zero — only 0 is zero
    Then the time value 0 ms is zero
    And the time value 1 ns is not zero
    And the time value forever is not zero

  @obligation:invariant.Tag.MicrostepNotNegative
  Scenario: invariant MicrostepNotNegative — a delay never makes a negative microstep
    Then for any tag and delay, the delayed tag has a microstep of at least 0

  @obligation:invariant.TagOrderIsTotal
  Scenario: invariant TagOrderIsTotal — the tag order is the lexicographic order, total and equal to equality
    Given a tag at time 5 ms and microstep 2
    Then that tag is before the tag at time 5 ms and microstep 3
    And that tag is before the tag at time 6 ms and microstep 0
    And that tag is after the tag at time 4 ms and microstep 9
    And for any two tags, the order is the lexicographic order on time and microstep
    And for any two tags, the order is total and agrees with equality

  @obligation:invariant.TagOrderIsTransitive
  Scenario: invariant TagOrderIsTransitive — the tag order is transitive
    Then for any three tags, the tag order is transitive

  @obligation:invariant.DelayIncreasesTag
  Scenario: invariant DelayIncreasesTag — every delay gives a strictly later tag
    Then for any tag and delay, the delayed tag is strictly later

  @obligation:invariant.DelayIsMonotone
  Scenario: invariant DelayIsMonotone — a delay keeps the order of events
    Then for any two tags and one delay, the delayed tags keep their order

  @obligation:invariant.DelayGrowsWithDuration
  Scenario: invariant DelayGrowsWithDuration — a longer delay never gives an earlier tag
    Then for any tag and two delays, the longer delay gives a tag that is not earlier

  @obligation:rule-success.TimeLiteralRead @obligation:rule-entity-creation.TimeLiteralRead.1
  Scenario: rule TimeLiteralRead — a time literal is its number times its unit
    Then the time literal "30 ms" is 30000000 nanoseconds
    And the time literal "2 seconds" is 2000000000 nanoseconds
    And the time literal "1 week" is 604800000000000 nanoseconds
    And the time literal "0 ns" is 0 nanoseconds

  @obligation:rule-failure.TimeLiteralRead.1
  Scenario: rule TimeLiteralRead — an unknown unit gives no time value
    Then the time literal "3 fortnights" is not a time value

  @obligation:invariant.AliasesEqualCanonicalUnit
  Scenario: invariant AliasesEqualCanonicalUnit — every alias has the value of its canonical unit
    Then the time units are exactly these, with their aliases:
      | unit | aliases                    |
      | ns   | nsec, nsecs                |
      | us   | usec, usecs                |
      | ms   | msec, msecs                |
      | s    | sec, secs, second, seconds |
      | min  | mins, minute, minutes      |
      | h    | hour, hours                |
      | d    | day, days                  |
      | week | weeks                      |
    And every alias has the nanoseconds of its canonical unit

  @obligation:invariant.ScalaLiteralsEqualLfLiterals
  Scenario: invariant ScalaLiteralsEqualLfLiterals — Scala time literals equal LF time literals
    Then for any number, the Scala literal of each unit equals the LF literal

  @obligation:rule-success.TimeValueShown @obligation:rule-entity-creation.TimeValueShown.1
  Scenario: rule TimeValueShown — show uses the largest unit that divides the value
    Then the time value 120 s is shown as "2 min"
    And the time value 90 s is shown as "90 s"
    And the time value 1500 us is shown as "1500 us"
    And the time value 7 d is shown as "1 week"
    And for any non-zero time value, show uses the largest unit that divides it

  @obligation:rule-failure.TimeValueShown.1
  Scenario: rule TimeValueShown — zero is shown as 0, without a unit
    Then the time value 0 ms is shown as "0"

  @obligation:rule-failure.TimeValueShown.2
  Scenario: rule TimeValueShown — forever is shown as forever, without a number
    Then the time value forever is shown as "forever"

  @obligation:invariant.ShowThenReadIsIdentity
  Scenario: invariant ShowThenReadIsIdentity — reading what show printed gives the same time value
    Then for any time value, reading its shown form gives the same time value

  @obligation:invariant.ForeverAbsorbsAddition
  Scenario: invariant ForeverAbsorbsAddition — forever plus any time value is forever
    Then for any time value, adding forever on either side gives forever

  @obligation:invariant.AdditionIsCommutativeAndAssociative
  Scenario: invariant AdditionIsCommutativeAndAssociative — addition of time values is commutative and associative
    Then for any three time values, addition is commutative and associative
