Feature: Startup, shutdown and the end of a run
  A run starts at the tag (0, 0) with startup and ends at its final tag with shutdown. The final
  tag comes from the timeout, a stop request or starvation; keepalive waits for outside events.
  Real time waits for the physical clock; fast mode does not; both give the same tags and values.
  Spec: specs/008-startup-shutdown-stop.allium. Document: docs/features/008-startup-shutdown-stop.md.

  @obligation:rule-success.StartupAtStartTag @obligation:rule-success.ShutdownAtFinalTag
  Scenario: rule StartupAtStartTag, ShutdownAtFinalTag — startup at (0, 0), shutdown at the final tag
    Given a program with a startup reaction and a shutdown reaction
    And the program has a timer with offset 0 ms and period 10 ms
    When the program runs in fast mode with timeout 30 ms
    Then the startup reaction runs once, at the tag (0 ms, 0)
    And the shutdown reaction runs once, at the tag (30 ms, 0)

  @obligation:rule-success.TimeoutSetsFinalTag @obligation:derived.Program.has_timeout
  Scenario: rule TimeoutSetsFinalTag — the final tag is (timeout, 0)
    Given a program with a startup reaction and a shutdown reaction
    And the program has a timer with offset 0 ms and period 10 ms
    When the program runs in fast mode with timeout 30 ms
    Then the timer reaction runs at the times 0 ms, 10 ms, 20 ms, 30 ms
    And the run ends at the tag (30 ms, 0)

  @obligation:rule-failure.Starvation.1
  Scenario: rule Starvation — a pending timer event keeps the queue non-empty, so the run does not starve
    Given a program with a startup reaction and a shutdown reaction
    And the program has a timer with offset 0 ms and period 10 ms
    When the program runs in fast mode with timeout 30 ms
    Then the timer reaction runs at the times 0 ms, 10 ms, 20 ms, 30 ms
    And the run ends at the tag (30 ms, 0)

  @obligation:rule-failure.KeepaliveWaits.1
  Scenario: rule KeepaliveWaits — with keepalive and a pending timer event the run does not wait for the outside
    Given a program with a startup reaction and a shutdown reaction
    And the program has a timer with offset 0 ms and period 10 ms
    When the program runs under a virtual clock in real time with keepalive and timeout 30 ms
    Then the timer reaction runs at the times 0 ms, 10 ms, 20 ms, 30 ms
    And the run ends at the tag (30 ms, 0)

  @obligation:rule-success.TraceRecorded @obligation:rule-entity-creation.TraceRecorded.1
  Scenario: rule TraceRecorded — the trace has each reaction run with its tag
    Given a program with a startup reaction and a shutdown reaction
    And the program has a timer with offset 0 ms and period 10 ms
    When the program runs in fast mode with timeout 30 ms
    Then the startup reaction runs once, at the tag (0 ms, 0)
    And the timer reaction runs at the times 0 ms, 10 ms, 20 ms, 30 ms
    And the shutdown reaction runs once, at the tag (30 ms, 0)

  @obligation:rule-success.StopRequested @obligation:rule-failure.TimeoutSetsFinalTag.1
  Scenario: rule StopRequested, TimeoutSetsFinalTag — without a timeout a stop request ends the run at the next microstep, with shutdown there
    Given a program with a startup reaction and a shutdown reaction
    And the program has a timer with offset 0 ms and period 1 sec
    And the timer reaction requests stop at its first event at or after 1 sec
    When the program runs in fast mode without timeout
    Then the timer reaction runs at the times 0 ms, 1 sec
    And the shutdown reaction runs once, at the tag (1 sec, 1)
    And the run ends at the tag (1 sec, 1)

  @obligation:rule-failure.StopRequested.1
  Scenario: rule StopRequested — a stop request at the timeout tag does not move the final tag later
    Given a program with a startup reaction and a shutdown reaction
    And the program has a timer with offset 0 ms and period 10 ms
    And the timer reaction requests stop at its first event at or after 30 ms
    When the program runs in fast mode with timeout 30 ms
    Then the timer reaction runs at the times 0 ms, 10 ms, 20 ms, 30 ms
    And the shutdown reaction runs once, at the tag (30 ms, 0)
    And the run ends at the tag (30 ms, 0)

  @obligation:rule-success.Starvation @obligation:rule-failure.KeepaliveWaits.2
  Scenario: rule Starvation, KeepaliveWaits — without keepalive an empty event queue the run ends one microstep after the last tag
    Given a program with a startup reaction and a shutdown reaction
    And the program has a one-shot timer at 5 ms
    When the program runs in fast mode without timeout
    Then the shutdown reaction runs once, at the tag (5 ms, 1)
    And the run ends at the tag (5 ms, 1)

  @obligation:rule-success.Starvation
  Scenario: rule Starvation — with a timeout, the run starves after the last event before it
    Given a program with a startup reaction and a shutdown reaction
    And the program has a timer with offset 0 ms and period 10 ms
    When the program runs in fast mode with timeout 25 ms
    Then the timer reaction runs at the times 0 ms, 10 ms, 20 ms
    And the shutdown reaction runs once, at the tag (20 ms, 1)
    And the run ends at the tag (20 ms, 1)

  @obligation:rule-success.Starvation
  Scenario: rule Starvation — two reactors without events starve before the timeout (LF ShutdownStarvation1 without enclaves; 015 EnclaveStarves waits)
    Given the LF test program "ShutdownStarvation1 + timeout 1 s + no enclaves"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port                | values     |
      | main.e{1,2}.stopped | 0 @ 0 ms/1 |

  @obligation:rule-success.KeepaliveWaits @obligation:rule-failure.Starvation.2
  Scenario: rule KeepaliveWaits, Starvation — with keepalive an empty event queue waits until the timeout
    Given a program with a startup reaction and a shutdown reaction
    And the program has a one-shot timer at 5 ms
    When the program runs under a virtual clock in real time with keepalive and timeout 50 ms
    Then the shutdown reaction runs once, at the tag (50 ms, 0)
    And the run ends at the tag (50 ms, 0)
    And the virtual clock shows 50 ms at the end of the run

  @obligation:rule-success.RealTimeWaits @obligation:rule-failure.FastModeDoesNotWait.1
  Scenario: rule RealTimeWaits, FastModeDoesNotWait — in real time the run waits for the physical clock (virtual clock)
    Given the pipeline program: a counter every second, a doubler and a sink
    When the program runs under a virtual clock in real time with timeout 2 sec
    Then the doubler outputs 3 values
    And the virtual clock shows 2 sec at the end of the run

  @obligation:rule-success.FastModeDoesNotWait @obligation:rule-failure.RealTimeWaits.1
  Scenario: rule FastModeDoesNotWait, RealTimeWaits — fast mode gives the same values without waiting
    Given the pipeline program: a counter every second, a doubler and a sink
    When the program runs under a virtual clock in fast mode with timeout 2 sec
    Then the doubler outputs 3 values
    And the virtual clock shows 0 ms at the end of the run

  @obligation:rule-failure.TraceRecorded.1
  Scenario: rule TraceRecorded — without the trace option the result has no trace
    Given a program with a startup reaction and a shutdown reaction
    And the program has a timer with offset 0 ms and period 10 ms
    When the program runs in fast mode with timeout 30 ms and without a trace
    Then the run has no trace
    And the run ends at the tag (30 ms, 0)

  @obligation:invariant.RealTimeMatchesFastMode
  Scenario: invariant RealTimeMatchesFastMode — with the real clock, real time gives the tags and values of fast mode
    Given the pipeline program with a 5 ms delay between the counter and the doubler
    When the program runs with timeout 30 ms, once in real time and once in fast mode
    Then the run in real time gives the trace and the final tag of the run in fast mode

  @obligation:invariant.RealTimeMatchesFastMode
  Scenario: invariant RealTimeMatchesFastMode — for any network and scheduler seed, under a virtual clock
    Then for any network and scheduler seed, real time under a virtual clock gives the trace of fast mode

  @obligation:invariant.NothingAfterFinalTag @obligation:invariant.ShutdownOnlyAtFinalTag
  Scenario: invariants NothingAfterFinalTag, ShutdownOnlyAtFinalTag — for any timer, stop request and timeout
    Then for any timer, stop request and timeout, the run ends at the expected final tag, shutdown runs once there, and nothing runs after it

  @obligation:rule-failure.Starvation.3
  Scenario: rule Starvation — a timeout of 0 ends the run at (0, 0), not one microstep later (LF test TimeoutZero.lf)
    Given the program of LF test TimeoutZero.lf: a looped action sender to a consumer
    When the program runs in fast mode with timeout 0 ms
    Then the run writes 0 to port "main.c.seen" at the tags (0 ms, 0)
    And the run writes 1 to port "main.c.bye" at the tags (0 ms, 0)
    And the run ends at the tag (0 ms, 0)

  @obligation:rule-success.StopRequested @obligation:rule-failure.StopRequested.1
  Scenario: rule StopRequested — two stop requests at (0, 0) end the run at (0, 1); an action scheduled there still runs (LF test StopZero.lf)
    Given the program of LF test StopZero.lf: a sender and a receiver that both request stop at (0, 0)
    When the program runs in fast mode without timeout
    Then the run writes 42 to port "main.s.out" at the tags (0 ms, 0)
    And the run writes 1 to port "main.s.acted" at the tags (0 ms, 1)
    And the run writes 1 to port "main.s.bye" at the tags (0 ms, 1)
    And the run writes 1 to port "main.r.bye" at the tags (0 ms, 1)
    And the run ends at the tag (0 ms, 1)
