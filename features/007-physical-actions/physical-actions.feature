Feature: Physical actions
  Code outside the program (another thread, a callback) schedules a physical action. The tag of
  the event is the physical time of the call plus the delay. The outside can also stop the run.
  Spec: 007-physical-actions.allium. Document: 007-physical-actions.md.
  Most scenarios run under a virtual clock: physical time starts at 0 and moves only when every
  task waits, so physical tags are exact.

  @obligation:rule-failure.PhysicalTagNotInPast.1
  Scenario: rule PhysicalTagNotInPast — a call tag after the current tag stays at microstep 0
    Given a physical action with min delay 5 ms
    And the outside world waits 100 ms
    And the outside world schedules the physical action with payload 7
    When the program runs under a virtual clock in real time with keepalive and timeout 1 sec
    Then the physical action delivers 7@(105 ms, 0)

  @obligation:rule-success.PhysicalEventQueued @obligation:rule-entity-creation.PhysicalEventQueued.1
  Scenario: rule PhysicalEventQueued — an event before the final tag is queued
    Given a physical action with min delay 5 ms
    And the outside world waits 100 ms
    And the outside world schedules the physical action with payload 7
    When the program runs under a virtual clock in real time with keepalive and timeout 1 sec
    Then the physical action delivers 7@(105 ms, 0)

  @obligation:rule-success.OutsideSchedules @obligation:rule-success.PhysicalWithoutSpacing
  @obligation:rule-success.PhysicalTagInFuture
  Scenario: rule OutsideSchedules — a call at physical time 100 ms with min delay 5 ms gives the tag (105 ms, 0)
    Given a physical action with min delay 5 ms
    And the outside world waits 100 ms
    And the outside world schedules the physical action with payload 7
    When the program runs under a virtual clock in real time with keepalive and timeout 1 sec
    Then the physical action delivers 7@(105 ms, 0)
    And the run ends at the tag (1 sec, 0)

  @obligation:rule-failure.OutsideSchedules.1
  Scenario: rule OutsideSchedules — a logical action cannot be scheduled from outside
    Given a physical action with min delay 0 ms
    And the outside world waits 10 ms
    And the outside world schedules the logical action with payload 1
    When the program runs under a virtual clock in real time with keepalive and timeout 1 sec
    Then the call fails with "is not a physical action"

  @obligation:rule-success.ReactionSchedulesPhysical
  Scenario: rule ReactionSchedulesPhysical — a reaction schedules a physical action at the physical time of the call
    Given a physical action with min delay 5 ms
    And a startup reaction schedules the physical action with payload 3
    When the program runs under a virtual clock in real time with keepalive and timeout 100 ms
    Then the physical action delivers 3@(5 ms, 0)

  @obligation:rule-success.ReactionSchedulesPhysical
  Scenario: rule ReactionSchedulesPhysical — a slow reaction: the tag is the time of the call, not the end of the reaction
    # reactor-c reads lf_time_physical() in lf_schedule_trigger; a read after the reaction gives 30 ms.
    # A pure body calls when it returns: the work after the call is a second reaction (its cost).
    Given a physical action with min delay 0 ms
    And a startup reaction takes 10 ms and schedules the physical action with payload 3, and a second startup reaction takes 20 ms
    When the program runs under a virtual clock in real time with keepalive and timeout 100 ms
    Then the physical action delivers 3@(10 ms, 0)

  @obligation:rule-success.PhysicalTagNotInPast @obligation:rule-failure.PhysicalTagInFuture.1
  Scenario: rule PhysicalTagNotInPast, PhysicalTagInFuture — a call at the start instant gives (0, 1): the start tag has run
    Given a physical action with min delay 0 ms
    And the outside world schedules the physical action with payload 7
    When the program runs under a virtual clock in real time with keepalive and timeout 1 sec
    Then the physical action delivers 7@(0 ms, 1)

  @obligation:rule-failure.PhysicalEventQueued.1
  Scenario: rule PhysicalEventQueued — an event after the final tag is discarded
    Given a physical action with min delay 20 ms
    And the outside world waits 90 ms
    And the outside world schedules the physical action with payload 1
    When the program runs under a virtual clock in real time with keepalive and timeout 100 ms
    Then the physical action delivers nothing
    And the run ends at the tag (100 ms, 0)

  @obligation:rule-failure.PhysicalWithSpacing.1
  Scenario: rule PhysicalWithSpacing — without min_spacing, calls at one instant pile up in call order
    Given a physical action with min delay 0 ms
    And the outside world waits 50 ms
    And the outside world schedules the physical action with payload 1
    And the outside world schedules the physical action with payload 2
    When the program runs under a virtual clock in real time with keepalive and timeout 1 sec
    Then the physical action delivers 1@(50 ms, 0), 2@(50 ms, 1)

  @obligation:rule-success.PhysicalWithSpacing @obligation:rule-failure.PhysicalWithoutSpacing.1
  Scenario: rule PhysicalWithSpacing, PhysicalWithoutSpacing — with min_spacing 10 ms and defer, the second call at one instant moves 10 ms
    Given a physical action with min delay 0 ms, min spacing 10 ms and policy defer
    And the outside world waits 50 ms
    And the outside world schedules the physical action with payload 1
    And the outside world schedules the physical action with payload 2
    When the program runs under a virtual clock in real time with keepalive and timeout 1 sec
    Then the physical action delivers 1@(50 ms, 0), 2@(60 ms, 0)

  @obligation:rule-success.PhysicalWithSpacing
  Scenario: rule PhysicalWithSpacing — for any spacing and policy, physical calls follow the rules of logical actions
    Then for any min spacing, policy and gaps between calls, under a virtual clock, the events follow the lf_schedule_trigger rules

  @obligation:rule-success.OutsideRequestsStop
  Scenario: rule OutsideRequestsStop — the final tag is one microstep after the current tag
    Given a physical action with min delay 0 ms
    And the outside world waits 30 ms
    And the outside world schedules the physical action with payload 1
    And the outside world waits 30 ms
    And the outside world requests stop
    When the program runs under a virtual clock in real time with keepalive and timeout 5 sec
    Then the physical action delivers 1@(30 ms, 0)
    And the run ends at the tag (30 ms, 1)

  @obligation:rule-success.OutsideRequestsStop
  Scenario: rule OutsideRequestsStop — another thread feeds the physical action, then stops the run
    Given a physical action with min delay 0 ms
    # The thread waits until the reaction read each payload: a stop ends one microstep after the
    # loop's current tag, so a stop that outran a loop lagging under CPU load dropped them.
    When the program runs in real time with keepalive and timeout 5 sec, while another thread schedules the physical action with payloads "1, 2" 20 ms apart, each after the last was handled, and then requests stop
    Then the reaction to the physical action reads the payloads "1, 2"
    And the run ends before the timeout

  @obligation:invariant.TagNotBeforeCall @obligation:invariant.SameInstantKeepsCallOrder
  Scenario: invariants TagNotBeforeCall, SameInstantKeepsCallOrder — for any feed of calls
    Then for any min delay and gaps between calls, under a virtual clock and any scheduler seed, each event is at the call time + min delay, and calls at one instant pile up in call order

  @obligation:rule-success.ReleaseCancelsProgram
  Scenario: rule ReleaseCancelsProgram — the release waits for the running body, then nothing of the program runs
    When a program is released while its reaction body of 300 ms runs
    Then the body had finished when the release returned
    And the source of its physical action has stopped
    And its end is reported as cancelled

  @obligation:rule-failure.ReleaseCancelsProgram.1
  Scenario: rule ReleaseCancelsProgram — a program that has ended keeps its result
    When a program is released after it has ended
    Then its end is reported with its result
