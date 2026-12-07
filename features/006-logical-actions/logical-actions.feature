Feature: Logical actions
  A reaction schedules a logical action of its reactor; the action is present at a later tag with
  the payload of the call. min_delay, min_spacing and the spacing policy give the tag.
  Spec: specs/006-logical-actions.allium. Document: docs/features/006-logical-actions.md.

  @obligation:rule-success.ScheduleProposesTag
  Scenario: rule ScheduleProposesTag — the tag is the current time + min delay + extra delay
    Given a logical action with min delay 20 ms
    And at startup a reaction schedules the logical action with extra delays 30 ms
    When the program runs in fast mode with timeout 1 sec
    Then the logical action delivers 0@(50 ms, 0)

  @obligation:rule-success.ScheduleProposesTag
  Scenario: rule ScheduleProposesTag — a delay of 0 gives the next microstep, never the current tag
    Given a reaction to startup and to a logical action that schedules the action with delay 0 until it ran 5 times
    When the program runs in fast mode with timeout 1 sec
    Then the looping reaction runs at time 0 with the microsteps "0, 1, 2, 3, 4"

  @obligation:rule-success.ScheduleProposesTag
  Scenario: rule ScheduleProposesTag — a negative extra delay counts as 0
    Given a logical action with min delay 0 ms
    And at startup a reaction schedules the logical action with an extra delay of minus 5 ms
    When the program runs in fast mode with timeout 1 sec
    Then the logical action delivers 0@(0 ms, 1)

  @obligation:rule-success.SpacingRespected @obligation:rule-failure.SpacingViolated.3
  Scenario: rule SpacingRespected, SpacingViolated — calls at least min_spacing apart keep their own tags
    Given a logical action with min delay 0 ms, min spacing 10 ms and policy drop
    And at startup a reaction schedules the logical action with extra delays 10 ms, 30 ms, 40 ms
    When the program runs in fast mode with timeout 1 sec
    Then the logical action delivers 0@(10 ms, 0), 1@(30 ms, 0), 2@(40 ms, 0)

  @obligation:rule-failure.SpacingViolated.1 @obligation:derived.LogicalAction.has_min_spacing
  Scenario: rule SpacingViolated — without min_spacing, two events at one tag pile up (case A)
    Given a logical action with min delay 0 ms
    And at startup a reaction schedules the logical action with extra delays 100 ms, 100 ms
    When the program runs in fast mode with timeout 1 sec
    Then the logical action delivers 0@(100 ms, 0), 1@(100 ms, 1)

  @obligation:rule-failure.SpacingViolated.1
  Scenario: rule SpacingViolated — without min_spacing, two zero delays pile up after the current tag (case I)
    Given a logical action with min delay 0 ms
    And at startup a reaction schedules the logical action with extra delays 0 ms, 0 ms
    When the program runs in fast mode with timeout 1 sec
    Then the logical action delivers 0@(0 ms, 1), 1@(0 ms, 2)

  @obligation:rule-failure.SpacingRespected.1
  Scenario: rule SpacingRespected — a call closer than min_spacing to the last event does not keep its own tag
    Given a logical action with min delay 0 ms, min spacing 10 ms and policy defer
    And at startup a reaction schedules the logical action with extra delays 100 ms, 99 ms
    When the program runs in fast mode with timeout 1 sec
    Then the logical action delivers 0@(100 ms, 0), 1@(110 ms, 0)

  @obligation:rule-failure.DropDiscardsEvent.1 @obligation:rule-failure.ReplaceOverwritesQueued.1
  @obligation:rule-failure.UpdateRemovesPrevious.1
  Scenario: rule DropDiscardsEvent, ReplaceOverwritesQueued, UpdateRemovesPrevious — with policy defer a call too close neither is discarded nor replaces or removes the queued event
    Given a logical action with min delay 0 ms, min spacing 10 ms and policy defer
    And at startup a reaction schedules the logical action with extra delays 100 ms, 105 ms
    When the program runs in fast mode with timeout 1 sec
    Then the logical action delivers 0@(100 ms, 0), 1@(110 ms, 0)

  @obligation:rule-success.SpacingViolated @obligation:rule-success.DeferMovesEvent
  Scenario: rule DeferMovesEvent, SpacingViolated — min_spacing 10 ms, defer: 100, 99, 101 ms become 100, 110, 120 ms
    Given a logical action with min delay 0 ms, min spacing 10 ms and policy defer
    And at startup a reaction schedules the logical action with extra delays 100 ms, 99 ms, 101 ms
    When the program runs in fast mode with timeout 1 sec
    Then the logical action delivers 0@(100 ms, 0), 1@(110 ms, 0), 2@(120 ms, 0)

  @obligation:rule-success.TagAfterCurrent @obligation:rule-failure.TagMovedAfterCurrent.1
  Scenario: rule TagAfterCurrent, TagMovedAfterCurrent — min_spacing 0, defer: an event that schedules its own action with delay 0 goes to L + (0, 1)
    Given a logical action with min delay 0 ms, min spacing 0 ms and policy defer
    And at startup a reaction schedules the logical action with extra delays 0 ms
    And each event of the logical action schedules it again with extra delay 0 ms, until 3 events ran
    When the program runs in fast mode with timeout 1 sec
    Then the logical action delivers 0@(0 ms, 1), 1@(0 ms, 2), 2@(0 ms, 3)

  @obligation:rule-success.TagMovedAfterCurrent @obligation:rule-failure.TagAfterCurrent.1
  Scenario: rule TagMovedAfterCurrent, TagAfterCurrent — a deferred tag at or before the current tag moves to the next microstep
    # L = (0, 1); at (0, 3) the call is deferred to L + (0, 1) = (0, 2), which has passed: (0, 4).
    Given a logical action with min spacing 0 ms and policy defer that another action schedules again after 2 microsteps
    When the program runs in fast mode with timeout 1 sec
    Then the logical action delivers 0@(0 ms, 1), 1@(0 ms, 4)

  @obligation:rule-failure.SpacingViolated.2
  Scenario: rule SpacingViolated — the first call has no last event, so even policy drop keeps it
    Given a logical action with min delay 0 ms, min spacing 50 ms and policy drop
    And at startup a reaction schedules the logical action with extra delays 10 ms
    When the program runs in fast mode with timeout 1 sec
    Then the logical action delivers 0@(10 ms, 0)

  @obligation:rule-success.DropDiscardsEvent @obligation:rule-failure.DeferMovesEvent.1
  @obligation:rule-failure.ReplaceDefersWhenGone.1
  Scenario: rule DropDiscardsEvent, DeferMovesEvent, ReplaceDefersWhenGone — drop keeps the first event and discards the one too close
    Given a logical action with min delay 0 ms, min spacing 50 ms and policy drop
    And at startup a reaction schedules the logical action with extra delays 10 ms, 20 ms
    When the program runs in fast mode with timeout 1 sec
    Then the logical action delivers 0@(10 ms, 0)

  @obligation:rule-success.ReplaceOverwritesQueued @obligation:rule-failure.ReplaceDefersWhenGone.2
  Scenario: rule ReplaceOverwritesQueued, ReplaceDefersWhenGone — replace gives the queued event the new payload (case D)
    Given a logical action with min delay 0 ms, min spacing 0 ms and policy replace
    And at startup a reaction schedules the logical action with extra delays 100 ms, 100 ms
    When the program runs in fast mode with timeout 1 sec
    Then the logical action delivers 1@(100 ms, 0)

  @obligation:rule-success.ReplaceDefersWhenGone @obligation:rule-failure.ReplaceOverwritesQueued.2
  @obligation:rule-failure.UpdateDefersWhenGone.1
  Scenario: rule ReplaceDefersWhenGone, ReplaceOverwritesQueued, UpdateDefersWhenGone — replace after the last event has run defers the new one
    Given a logical action with min delay 0 ms, min spacing 100 ms and policy replace
    And at startup a reaction schedules the logical action with extra delays 10 ms
    And each event of the logical action schedules it again with extra delay 0 ms, until 2 events ran
    When the program runs in fast mode with timeout 1 sec
    Then the logical action delivers 0@(10 ms, 0), 1@(110 ms, 0)

  @obligation:rule-success.UpdateRemovesPrevious @obligation:rule-success.UpdateKeepsTag
  @obligation:rule-failure.UpdateDefersFromPrior.1
  Scenario: rule UpdateRemovesPrevious, UpdateKeepsTag, UpdateDefersFromPrior — LastTimeUpdate: calls at 0, 100, 200 ms give one event at 301 ms
    Given a logical action with min delay 101 ms, min spacing 300 ms and policy update
    And a timer with period 100 ms schedules the logical action at its first 3 events
    When the program runs in fast mode with timeout 1 sec
    Then the logical action delivers 2@(301 ms, 0)

  @obligation:rule-success.UpdateDefersFromPrior @obligation:rule-failure.UpdateKeepsTag.1
  @obligation:rule-failure.UpdateDefersWhenGone.2
  Scenario: rule UpdateDefersFromPrior, UpdateKeepsTag, UpdateDefersWhenGone — update removes the queued event and defers against the one before it (case F)
    # reactor-c merges the third call into the event at 20 ms and loses its value.
    Given a logical action with min delay 0 ms, min spacing 10 ms and policy update
    And at startup a reaction schedules the logical action with extra delays 20 ms, 50 ms, 20 ms
    When the program runs in fast mode with timeout 1 sec
    Then the logical action delivers 0@(20 ms, 0), 2@(30 ms, 0)

  @obligation:rule-success.UpdateKeepsTag @obligation:rule-failure.UpdateDefersFromPrior.2
  Scenario: rule UpdateKeepsTag, UpdateDefersFromPrior — update keeps the proposed tag when it is far enough from the event before the removed one
    Given a logical action with min delay 0 ms, min spacing 10 ms and policy update
    And at startup a reaction schedules the logical action with extra delays 20 ms, 50 ms, 40 ms
    When the program runs in fast mode with timeout 1 sec
    Then the logical action delivers 0@(20 ms, 0), 2@(40 ms, 0)

  @obligation:rule-success.UpdateDefersWhenGone @obligation:rule-failure.UpdateRemovesPrevious.2
  Scenario: rule UpdateDefersWhenGone, UpdateRemovesPrevious — update after the last event has run defers the new one
    Given a logical action with min delay 0 ms, min spacing 100 ms and policy update
    And at startup a reaction schedules the logical action with extra delays 10 ms
    And each event of the logical action schedules it again with extra delay 0 ms, until 2 events ran
    When the program runs in fast mode with timeout 1 sec
    Then the logical action delivers 0@(10 ms, 0), 1@(110 ms, 0)

  @obligation:rule-success.EventQueued @obligation:rule-entity-creation.EventQueued.1
  @obligation:rule-success.ActionPresent
  Scenario: rule ActionPresent — the reaction to the action reads the payload at the event tag
    Given at startup a reaction schedules a logical action with payload "hello" and extra delay 5 ms
    When the program runs in fast mode with timeout 1 sec
    Then the reaction to the logical action reads "read hello at (5000000, 0)"

  @obligation:rule-success.ActionPresent
  Scenario: rule ActionPresent — the action is absent at startup and present only at its event (LF test ActionIsPresent.lf)
    Given a reaction to startup and to a logical action that schedules the action 1 ns later if it is absent
    When the program runs in fast mode with timeout 1 sec
    Then the reaction to startup and to the action logs "absent at (0, 0); present at (1, 0)"

  @obligation:rule-failure.EventQueued.1
  Scenario: rule EventQueued — an event after the final tag is discarded
    Given a logical action with min delay 0 ms
    And at startup a reaction schedules the logical action with extra delays 30 ms
    And each event of the logical action schedules it again with extra delay 0 ms, until 2 events ran
    When the program runs in fast mode with timeout 30 ms
    Then the logical action delivers 0@(30 ms, 0)

  @obligation:rule-success.EventQueued
  Scenario: rule EventQueued — the same event one microstep later is kept before the final tag
    Given a logical action with min delay 0 ms
    And at startup a reaction schedules the logical action with extra delays 30 ms
    And each event of the logical action schedules it again with extra delay 0 ms, until 2 events ran
    When the program runs in fast mode with timeout 100 ms
    Then the logical action delivers 0@(30 ms, 0), 1@(30 ms, 1)

  @obligation:rule-success.SpacingViolated
  Scenario Outline: rule SpacingViolated — same-tag collisions follow the thesis algorithm (case <case>)
    Given a logical action with min delay 0 ms, min spacing <spacing> and policy <policy>
    And at startup a reaction schedules the logical action with extra delays <delays>
    When the program runs in fast mode with timeout 1 sec
    Then the logical action delivers <events>

    Examples:
      | case | spacing | policy  | delays              | events                       |
      | B    | 0 ms    | defer   | 100 ms, 100 ms      | 0@(100 ms, 0), 1@(100 ms, 1) |
      | C    | 0 ms    | drop    | 100 ms, 100 ms      | 0@(100 ms, 0)                |
      | D    | 0 ms    | replace | 100 ms, 100 ms      | 1@(100 ms, 0)                |
      | E    | 10 ms   | defer   | 100 ms, 100 ms      | 0@(100 ms, 0), 1@(110 ms, 0) |
      | F    | 10 ms   | update  | 20 ms, 50 ms, 20 ms | 0@(20 ms, 0), 2@(30 ms, 0)   |
      | G    | 0 ms    | update  | 100 ms, 100 ms      | 1@(100 ms, 0)                |
      | H    | 0 ms    | defer   | 0 ms, 0 ms          | 0@(0 ms, 1), 1@(0 ms, 2)     |

  @obligation:invariant.OneEventPerTag @obligation:invariant.NoEventLost @obligation:invariant.SpacingHolds
  Scenario: invariants OneEventPerTag, NoEventLost, SpacingHolds — for any calls, the model of the thesis
    Then for any min spacing, policy and extra delays, the events follow the thesis algorithm
