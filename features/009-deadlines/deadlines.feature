Feature: Deadlines
  A deadline bounds how far physical time may lag behind the tag when a reaction starts. If the
  lag is larger, the deadline handler runs instead of the body. A deadline passes upstream to the
  reactions the reaction depends on (inferred deadline). Among the reactions triggered at one tag,
  a shorter inferred deadline runs first (deadline priority).
  Spec: specs/009-deadlines.allium. Document: docs/features/009-deadlines.md.

  @obligation:rule-success.DeadlineHandlerRuns @obligation:rule-failure.ReactionBodyRuns.1
  Scenario: rule DeadlineHandlerRuns, ReactionBodyRuns — the handler runs when the reaction starts too late (real clock)
    Given a reaction to a timer at 0 ms with a deadline of 1 ns and a handler
    When the program runs in real time with timeout 100 ms
    Then the reaction with the deadline writes "late"

  @obligation:rule-success.DeadlineHandlerRuns
  Scenario: rule DeadlineHandlerRuns — a slow reaction before it makes the reaction late (real clock)
    Given a reaction to a timer at 0 ms with a deadline of 10 ms and a handler
    And before it, a reaction to the same timer blocks for 20 ms of real time
    When the program runs in real time with timeout 100 ms
    Then the reaction with the deadline writes "late"

  # "Takes d": the virtual clock gives the body a cost of d (BodyTime.Virtual); a pure body cannot
  # sleep (LF `lf_sleep`), its run time is a property of the test platform.
  Scenario Outline: rule DeadlineHandlerRuns — the check is strict: a lag of <lag> with a deadline of 10 ms (virtual clock)
    Given a reaction to a timer at 0 ms with a deadline of 10 ms and a handler
    And before it, a reaction to the same timer takes <lag>
    When the program runs under a virtual clock in real time with timeout 100 ms
    Then the reaction with the deadline writes "<writes>"

    @obligation:rule-success.ReactionBodyRuns @obligation:rule-failure.DeadlineHandlerRuns.2
    Examples: rule ReactionBodyRuns — a lag up to the deadline
      | lag   | writes  |
      | 9 ms  | on time |
      | 10 ms | on time |

    @obligation:rule-success.DeadlineHandlerRuns
    Examples: a lag over the deadline
      | lag   | writes  |
      | 11 ms | late    |

  @obligation:rule-success.DeadlineHandlerRuns
  Scenario: rule DeadlineHandlerRuns — a slow reaction of higher priority in another reactor makes a reaction of a later level late (virtual clock)
    Given a reactor whose reaction to a timer at 0 ms takes 20 ms with a deadline of 5 ms and no handler, and another reactor whose second reaction to that timer has a deadline of 10 ms and a handler
    When the program runs under a virtual clock in real time with timeout 100 ms
    Then the reaction with the deadline in the other reactor writes "late"

  @obligation:rule-success.DeadlineHandlerRuns
  Scenario: rule DeadlineHandlerRuns — DeadlineZero.lf: a deadline of 0 is always violated, even without lag
    Given the DeadlineZero program: a generator every 100 ms feeds a reaction with deadline 0
    When the program runs under a virtual clock in real time with timeout 1 sec
    Then the detector writes "late" at each of the 11 pulses

  @obligation:rule-failure.DeadlineHandlerRuns.1
  Scenario: rule DeadlineHandlerRuns — without a deadline the body runs, however late
    Given a reaction to a timer at 0 ms without a deadline
    And before it, a reaction to the same timer blocks for 20 ms of real time
    When the program runs in real time with timeout 100 ms
    Then the reaction with the deadline writes "on time"

  @obligation:rule-failure.DeadlineHandlerRuns.2 @obligation:rule-success.ReactionBodyRuns
  Scenario: rule ReactionBodyRuns, DeadlineHandlerRuns — in fast mode logical time runs ahead of physical time: the lag is negative, the deadline is met
    Given a reaction to a timer at 10 sec with a deadline of 1 sec and a handler
    When the program runs in fast mode with timeout 20 sec
    Then the reaction with the deadline writes "on time"

  @obligation:rule-success.ReactionBodyRuns
  Scenario: rule ReactionBodyRuns — a reaction within its deadline runs its body (real clock)
    Given a reaction to a timer at 0 ms with a deadline of 1 sec and a handler
    When the program runs in real time with timeout 100 ms
    Then the reaction with the deadline writes "on time"

  @obligation:rule-failure.DeadlineHandlerRuns.3
  Scenario: rule ReactionBodyRuns, DeadlineHandlerRuns — a deadline without a handler is only a hint: the body runs when late
    Given a reaction to a timer at 0 ms with a deadline of 10 ms and no handler
    And before it, a reaction to the same timer blocks for 20 ms of real time
    When the program runs in real time with timeout 100 ms
    Then the reaction with the deadline writes "on time"

  @obligation:rule-success.DeadlineCheckedInBody
  Scenario: rule DeadlineCheckedInBody — DeadlineAnytime.lf: the body checks until the deadline passes; the handler runs inside it
    Given the DeadlineAnytime program: a startup reaction with a deadline of 10 ms checks it every 1 ms until lf_check_deadline invokes the handler, which schedules an action
    When the program runs under a virtual clock in real time with timeout 100 ms
    Then the deadline log is "handler, 42"

  @obligation:rule-failure.DeadlineCheckedInBody.1
  Scenario: rule DeadlineCheckedInBody — a reaction without a deadline is never late
    Given a startup reaction without a deadline takes 20 ms, then checks its deadline
    When the program runs under a virtual clock in real time with timeout 100 ms
    Then the deadline log is "check false"

  @obligation:rule-failure.DeadlineCheckedInBody.2
  Scenario: rule DeadlineCheckedInBody — the check is strict: a lag equal to the deadline is not late
    Given a startup reaction with a deadline of 10 ms and a handler takes 10 ms, then checks its deadline invoking the handler
    When the program runs under a virtual clock in real time with timeout 100 ms
    Then the deadline log is "check false"

  @obligation:rule-failure.DeadlineCheckedInBody.3
  Scenario: rule DeadlineCheckedInBody — without invoke the check only reports the violation
    Given a startup reaction with a deadline of 10 ms and a handler takes 11 ms, then checks its deadline without the handler
    When the program runs under a virtual clock in real time with timeout 100 ms
    Then the deadline log is "check true"

  @obligation:rule-success.DeadlineUpdated
  Scenario: rule DeadlineUpdated — DeadlineUpdateDecrease.lf: the body checks against the deadline it sets; the update holds at later tags
    Given the DeadlineUpdateDecrease program: a reaction to a timer every 50 ms with deadline 100 ms updates it to 50 ms
    When the program runs under a virtual clock in real time with timeout 50 ms
    Then the deadline log is "handler at 0 ms, check true, handler at 50 ms"

  @obligation:rule-success.DeadlinePassesUpstream @obligation:invariant.InferredNotLonger
  Scenario: rule DeadlinePassesUpstream — a reaction inherits the shorter deadline of the reaction it triggers
    Given a reaction "a" whose output triggers a reaction "b" with a deadline of 10 ms
    And reaction "a" has a deadline of 20 ms
    Then the inferred deadline of reaction "a" is 10 ms
    And the inferred deadline of reaction "b" is 10 ms

  @obligation:rule-success.DeadlinePassesUpstream
  Scenario: rule DeadlinePassesUpstream — a reaction without a deadline inherits one
    Given a reaction "a" whose output triggers a reaction "b" with a deadline of 10 ms
    Then the inferred deadline of reaction "a" is 10 ms

  @obligation:rule-failure.DeadlinePassesUpstream.1
  Scenario: rule DeadlinePassesUpstream — a logical delay stops the inference
    Given a reaction "a" whose output triggers a reaction "b" with a deadline of 10 ms
    And the connection from "a" to "b" has a logical delay of 5 ms
    Then reaction "a" has no inferred deadline
    And the inferred deadline of reaction "b" is 10 ms

  @obligation:rule-success.DeadlinePriority
  Scenario: rule DeadlinePriority — DeadlinePriority.lf: a reaction with a deadline runs before an independent one without
    Given the DeadlinePriority program: a reaction with a deadline and an independent one without
    When the program runs in fast mode with timeout 1 sec
    Then "b.seen" sees the shared counter 0 at each of the 11 tags

  @obligation:rule-success.DeadlinePriority @obligation:rule-failure.LevelBreaksTie.1
  Scenario: rule DeadlinePriority, LevelBreaksTie — DeadlineInherited.lf: the priority passes upstream; a reaction of a later level runs before one of an earlier level
    Given the DeadlineInherited program: the deadline reaction is at level 1, after a reaction of its reactor without a deadline
    When the program runs in fast mode with timeout 1 sec
    Then "b.seen" sees the shared counter 0 at each of the 11 tags

  @obligation:rule-success.DeadlinePriority
  Scenario: rule DeadlinePriority — DeadlineWithAfterDelay.lf: the reaction with a deadline behind a logical delay runs before its source's next reaction
    Given the DeadlineWithAfterDelay program: a source sends after 100 ms to a reaction with a deadline
    When the program runs in fast mode with timeout 1 sec
    Then "b.seen" sees the shared counter 0 at each of the 10 tags

  @obligation:rule-failure.DeadlinePriority.2
  Scenario: rule DeadlinePriority — DeadlineWithBanks.lf: bank members inherit the deadlines of their sinks and run shortest first
    Given the DeadlineWithBanks program: a bank of 4 reactors sends to sinks with deadlines 14, 12, 11 and 13 ms
    When the program runs in fast mode with timeout 300 ms
    Then the bank members see the shared counter "3, 1, 0, 2" at each of the 4 tags

  @obligation:rule-success.DeadlinePriority
  Scenario: rule DeadlinePriority — a reaction with a deadline runs before an independent slow reaction without one, so it is on time (virtual clock)
    Given a reactor whose reaction to a timer at 0 ms takes 20 ms, and another reactor whose second reaction to that timer has a deadline of 10 ms and a handler
    When the program runs under a virtual clock in real time with timeout 100 ms
    Then the reaction with the deadline in the other reactor writes "on time"

  @obligation:rule-failure.DeadlinePriority.1 @obligation:rule-success.LevelBreaksTie
  Scenario: rule LevelBreaksTie, DeadlinePriority — without deadlines, independent reactions of one level run in reaction order
    Given the DeadlinePriority program without the deadline: two independent reactions without deadlines
    When the program runs in fast mode with timeout 1 sec
    Then "b.seen" sees the shared counter 1 at each of the 11 tags

  @obligation:rule-failure.LevelBreaksTie.2
  Scenario: rule LevelBreaksTie — with equal deadlines, a reaction of a higher level runs later, although its reactor is declared first
    Given a reactor declared first whose reaction with a deadline of 10 ms is at level 1, and another whose reaction with a deadline of 10 ms is at level 0
    When the program runs in fast mode with timeout 100 ms
    Then "a.seen" sees the shared counter 1 once

  @obligation:invariant.PriorityKeepsPrecedence
  Scenario: invariant PriorityKeepsPrecedence — priority changes only the order of independent reactions
    Then for any network with deadline hints on random reactions, in fast mode, every reaction writes the same values at each tag as without hints, and no reaction has a higher priority than a reaction it depends on

  @obligation:invariant.NeverLateWithoutLag
  Scenario: invariant NeverLateWithoutLag — deadlines are never missed when the runtime keeps up with a virtual clock; a lag beyond the deadline is
    Then for any network with deadlines on every reaction, under a virtual clock in real time, no handler runs and the trace is that of the network without deadlines
    And for any lag made by the cost of an earlier reaction, under a virtual clock, the handler runs exactly when the lag is larger than the deadline
