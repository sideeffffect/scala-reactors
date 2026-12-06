Feature: Deadlines
  A deadline bounds how far physical time may lag behind the tag when a reaction starts. If the
  lag is larger, the deadline handler runs instead of the body. A deadline passes upstream to the
  reactions the reaction depends on (inferred deadline).
  Spec: specs/009-deadlines.allium. Document: docs/features/009-deadlines.md.

  @obligation:rule-success.DeadlineHandlerRuns @obligation:rule-failure.ReactionBodyRuns.1
  Scenario: rule DeadlineHandlerRuns — the handler runs when the reaction starts too late (real clock)
    Given a reaction to a timer at 0 ms with a deadline of 1 ns and a handler
    When the program runs in real time with timeout 100 ms
    Then the reaction with the deadline writes "late"

  Scenario: rule DeadlineHandlerRuns — a slow reaction before it makes the reaction late (real clock)
    Given a reaction to a timer at 0 ms with a deadline of 10 ms and a handler
    And before it, a reaction to the same timer blocks for 20 ms of real time
    When the program runs in real time with timeout 100 ms
    Then the reaction with the deadline writes "late"

  @obligation:rule-failure.DeadlineHandlerRuns.1
  Scenario: rule DeadlineHandlerRuns — without a deadline the body runs, however late
    Given a reaction to a timer at 0 ms without a deadline
    And before it, a reaction to the same timer blocks for 20 ms of real time
    When the program runs in real time with timeout 100 ms
    Then the reaction with the deadline writes "on time"

  @obligation:rule-failure.DeadlineHandlerRuns.2 @obligation:rule-success.ReactionBodyRuns
  Scenario: rule ReactionBodyRuns — in fast mode logical time runs ahead, so the deadline holds
    Given a reaction to a timer at 10 sec with a deadline of 1 sec and a handler
    When the program runs in fast mode with timeout 20 sec
    Then the reaction with the deadline writes "on time"

  Scenario: rule ReactionBodyRuns — a reaction within its deadline runs its body (real clock)
    Given a reaction to a timer at 0 ms with a deadline of 1 sec and a handler
    When the program runs in real time with timeout 100 ms
    Then the reaction with the deadline writes "on time"

  @obligation:rule-failure.DeadlineHandlerRuns.3
  Scenario: rule ReactionBodyRuns — a deadline without a handler is only a hint: the body runs when late
    Given a reaction to a timer at 0 ms with a deadline of 10 ms and no handler
    And before it, a reaction to the same timer blocks for 20 ms of real time
    When the program runs in real time with timeout 100 ms
    Then the reaction with the deadline writes "on time"

  @obligation:rule-success.DeadlinePassesUpstream @obligation:invariant.InferredNotLonger
  Scenario: rule DeadlinePassesUpstream — a reaction inherits the shorter deadline of the reaction it triggers
    Given a reaction "a" whose output triggers a reaction "b" with a deadline of 10 ms
    And reaction "a" has a deadline of 20 ms
    Then the inferred deadline of reaction "a" is 10 ms
    And the inferred deadline of reaction "b" is 10 ms

  Scenario: rule DeadlinePassesUpstream — a reaction without a deadline inherits one
    Given a reaction "a" whose output triggers a reaction "b" with a deadline of 10 ms
    Then the inferred deadline of reaction "a" is 10 ms

  @obligation:rule-failure.DeadlinePassesUpstream.1
  Scenario: rule DeadlinePassesUpstream — a logical delay stops the inference
    Given a reaction "a" whose output triggers a reaction "b" with a deadline of 10 ms
    And the connection from "a" to "b" has a logical delay of 5 ms
    Then reaction "a" has no inferred deadline
    And the inferred deadline of reaction "b" is 10 ms

  @obligation:invariant.NeverLateWithoutLag
  Scenario: invariant NeverLateWithoutLag — deadlines are never missed when the runtime keeps up with a virtual clock
    Then for any network with deadlines on every reaction, under a virtual clock in real time, no handler runs and the trace is that of the network without deadlines
