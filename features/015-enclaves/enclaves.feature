Feature: Enclaves
  An enclave runs a part of the program in parallel, with its own event queue and scheduler.
  Coordination (next event tags, last completed tags, earliest output tags) keeps the result
  equal to the result without enclaves.
  Spec: specs/015-enclaves.allium. Document: docs/features/015-enclaves.md.

  @obligation:rule-success.EnclaveStartsTag @obligation:rule-success.MessageCrosses
  @obligation:invariant.OneTracePerProgram @obligation:invariant.NoLateMessageWithoutMaxwait
  Scenario: invariant OneTracePerProgram — enclaves give the tags and values of the program without enclaves
    Then the sink sees 11 values, and the same tags and values with the source an enclave, the sink an enclave, or both

  @obligation:rule-success.MessageCrosses
  Scenario: rule MessageCrosses — delayed and microstep connections between enclaves
    Then across enclaves, a connection after 50 ms delivers at 50 ms and 150 ms
    And across enclaves, a connection after 0 delivers one microstep later, at 0 ms microstep 1 and 100 ms microstep 1

  @obligation:invariant.OneTracePerProgram
  Scenario: invariant OneTracePerProgram — in real time enclaves give the values and tags of fast mode
    Then with both enclaves and a 10 ms delay, real time gives the values and tags of fast mode without enclaves

  @obligation:rule-success.StopAllEnclaves
  Scenario: rule StopAllEnclaves — enclaves stop at the first requested stop tag (C EnclaveRequestStop)
    Given two enclaves that request stop at 500 ms and at 50 ms
    When the program runs in real time with timeout 1000 ms
    Then both enclaves stop at 50 ms microstep 1, and so does the program

  @obligation:rule-success.EnclaveStartsTag
  Scenario: rule EnclaveStartsTag — a cycle between enclaves with a delay runs
    Given two ping enclaves in a cycle with 10 ms delays, and a sink enclave
    When the enclave program runs in fast mode with timeout 1 s
    Then the first ping enclave outputs at 0 ms, 10 ms, 20 ms and 30 ms

  @obligation:invariant.OneTracePerProgram
  Scenario: invariant OneTracePerProgram — parallel repeated runs give one trace (coordination races)
    Then 100 runs of the ping cycle and of the source and sink enclaves, 8 at a time, give the trace of one run

  @obligation:invariant.OneTracePerProgram
  Scenario: invariant OneTracePerProgram — parallel repeated runs of four enclaves give one trace
    Then 100 runs of four enclaves with a 5 ms source, a sink and a ping cycle, 8 at a time, give the trace of one run

  @obligation:rule-failure.EnclaveStartsTag.1 @obligation:invariant.NoLateMessageWithoutMaxwait
  Scenario: rule EnclaveStartsTag — without maxwait a receiver waits for a blocked sender; nothing is late
    Given a sender enclave that blocks 80 ms at 50 ms and a supervised receiver enclave with "no maxwait"
    When the program runs in real time with timeout 160 ms
    Then the receiver gets every message at its own tag: 0 ms, 50 ms, 100 ms and 150 ms
    And no message is late

  Scenario: fast mode ignores maxwait
    Given a sender enclave that blocks 80 ms at 50 ms and a supervised receiver enclave with "maxwait 5 ms"
    When the program runs in fast mode with timeout 160 ms
    Then no message is late

  @obligation:invariant.WaitingEnclaveDoesNotSpin
  Scenario: invariant WaitingEnclaveDoesNotSpin — an enclave that waits for its upstream does not busy-wait
    Then a 1 s real-time run of a 100 ms source enclave and an idle sink enclave uses less than 1000 ms of CPU

  @obligation:invariant.NoZeroDelayCycleBetweenEnclaves
  Scenario: invariant NoZeroDelayCycleBetweenEnclaves — a zero-delay cycle between enclaves is rejected
    Given two echo enclaves connected both ways without delay
    When the enclave program runs in fast mode with timeout 1 s
    Then assembly fails with an enclave error that mentions "zero-delay cycle between enclaves"

  @obligation:invariant.ReactionsStayInOwnEnclave
  Scenario: invariant ReactionsStayInOwnEnclave — a reaction cannot use a port of another enclave
    Given a reaction that writes the input port of a sink enclave directly
    When the enclave program runs in fast mode with timeout 1 s
    Then assembly fails with an enclave error that mentions "another enclave"
