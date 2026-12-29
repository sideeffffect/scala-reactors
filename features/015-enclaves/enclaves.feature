Feature: Enclaves
  An enclave runs a part of the program in parallel, with its own event queue and scheduler.
  Coordination (next event tags, last completed tags, earliest output tags) keeps the result
  equal to the result without enclaves.
  Spec: specs/015-enclaves.allium. Document: docs/features/015-enclaves.md.

  @obligation:rule-success.EnclaveStartsTag @obligation:rule-success.MessageCrosses
  @obligation:invariant.OneTracePerProgram
  Scenario: invariant OneTracePerProgram — enclaves give the tags and values of the program without enclaves
    Then the sink sees 11 values, and the same tags and values with the source an enclave, the sink an enclave, or both

  @obligation:rule-success.MessageCrosses @obligation:rule-failure.EnclaveStarves.3
  Scenario: rule MessageCrosses, EnclaveStarves — delayed and microstep connections between enclaves
    # The sink enclave has no events of its own; it does not starve while its upstream can send.
    Then across enclaves, a connection after 50 ms delivers at 50 ms and 150 ms
    And across enclaves, a connection after 0 delivers one microstep later, at 0 ms microstep 1 and 100 ms microstep 1

  @obligation:invariant.OneTracePerProgram
  Scenario: invariant OneTracePerProgram — in real time enclaves give the values and tags of fast mode
    Then with both enclaves and a 10 ms delay, real time gives the values and tags of fast mode without enclaves

  @obligation:rule-success.StopAllEnclaves @obligation:rule-failure.FastStopAfterLookahead.1
  Scenario: rule StopAllEnclaves, FastStopAfterLookahead — in real time enclaves stop at the first requested stop tag (C EnclaveRequestStop)
    Given two enclaves that request stop at 500 ms and at 50 ms
    When the program runs in real time with timeout 1000 ms
    Then both enclaves stop at 50 ms microstep 1, and so does the program

  @obligation:rule-success.FastStopAfterLookahead @obligation:rule-failure.StopAllEnclaves.1
  @obligation:rule-failure.EnclaveStartsTag.2
  Scenario: rule FastStopAfterLookahead, StopAllEnclaves, EnclaveStartsTag — in fast mode a free-running enclave never runs past a stop of another enclave
    # reactor-c: the stop tag is the largest tag the free runner reached, plus one microstep.
    Given a stopper enclave that requests stop at 50 ms and a free-running enclave with a 1 ms timer
    Then in fast mode, 40 runs, 8 at a time, all stop at 50 ms microstep 1 with one trace, the trace without enclaves

  @obligation:rule-success.FastStopAfterLookahead
  Scenario: rule FastStopAfterLookahead — with a stop lookahead of 10 ms the stop is 10 ms after the request
    Given a stopper enclave that requests stop at 50 ms and a free-running enclave with a 1 ms timer
    Then in fast mode with stop lookahead 10 ms, 40 runs, 8 at a time, all stop at 60 ms microstep 0 with one trace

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
    # "Blocks d": under a virtual clock the sender's reaction at 50 ms has a cost of d; a pure body
    # cannot sleep.
    Given a sender enclave that blocks 80 ms at 50 ms and a supervised receiver enclave with "no maxwait"
    When the program runs under a virtual clock in real time with timeout 160 ms
    Then the receiver gets every message at its own tag: 0 ms, 50 ms, 100 ms and 150 ms
    And no message is late

  @obligation:rule-success.EnclaveStartsTag
  Scenario: rule EnclaveStartsTag — fast mode ignores maxwait: a receiver starts a tag only when its upstream allows
    Given a sender enclave that blocks 80 ms at 50 ms and a supervised receiver enclave with "maxwait 5 ms"
    When the program runs under a virtual clock in fast mode with timeout 160 ms
    Then no message is late

  @obligation:invariant.WaitingEnclaveDoesNotSpin
  Scenario: invariant WaitingEnclaveDoesNotSpin — an enclave that waits for its upstream does not busy-wait
    Then a 1 s real-time run of a 100 ms source enclave and an idle sink enclave uses less than 100 ms of CPU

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

  @obligation:rule-success.PhysicalMessageCrosses @obligation:invariant.PhysicalConnectionIsNoUpstream
  @obligation:rule-failure.EnclaveStarves.2
  Scenario: rule PhysicalMessageCrosses, EnclaveStarves — a physical connection between enclaves does not stall the receiver (LF PhysicalEnclavedConnection)
    # No keepalive, as in C: with a timeout the sink does not starve after its 1 ms timer. The
    # sender takes 100 ms (LF `lf_sleep`; here its virtual cost under a virtual clock).
    Given the LF test program "PhysicalEnclavedConnection"
    When the program runs with the options of its LF target
    Then the sink gets the value 0 at a tag of 100 ms or later, after its 1 ms timer ran

  @obligation:invariant.PhysicalConnectionIsNoUpstream
  Scenario: invariant PhysicalConnectionIsNoUpstream — a blocking enclave does not delay an independent enclave (LF EnclaveBlockingReaction)
    # Each reaction of the blocking enclave takes 500 ms (LF `lf_sleep`; here its virtual cost under
    # a virtual clock); it sends with `~>`. The main enclave ticks every 100 ms with a 300 ms
    # deadline, as in LF.
    Given the LF test program "EnclaveBlockingReaction"
    When the program runs with the options of its LF target
    Then every tick of the main enclave from 0 ms to 1000 ms meets its deadline, and the print reactor gets 42 at 500 ms or later

  @obligation:rule-success.EnclaveStarves
  Scenario: rule EnclaveStarves — two enclaves without events shut down by starvation (LF ShutdownStarvation1)
    Given the LF test program "ShutdownStarvation1"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port                | values     |
      | main.e1.started     | -1 @ 0 ms  |
      | main.e2.started     | 1 @ 0 ms   |
      | main.e{1,2}.stopped | 0 @ 0 ms/1 |

  @obligation:rule-success.EnclaveStarves
  Scenario: rule EnclaveStarves — an enclave that starves first does not shut down the other (LF ShutdownStarvation2)
    Given the LF test program "ShutdownStarvation2"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port              | values     |
      | main.e1.triggered | 1 @ 1 s    |
      | main.e1.stopped   | 1 @ 1 s/1  |
      | main.e2.stopped   | 0 @ 0 ms/1 |

  @obligation:rule-failure.EnclaveStarves.2
  Scenario: rule EnclaveStarves — with a timeout no enclave starves before it (ShutdownStarvation1 with timeout 1 s)
    # reactor-c (LF_ENCLAVES) starves an enclave only when its next tag is FOREVER.
    Given the LF test program "ShutdownStarvation1 + timeout 1 s"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port                | values    |
      | main.e{1,2}.stopped | 0 @ 1 s   |

  @obligation:rule-failure.EnclaveStarves.1
  Scenario: rule EnclaveStarves — with keepalive an enclave without events does not starve (ShutdownStarvation2 with keepalive)
    # The first enclave requests stop at 1 s; the second waits until then.
    Given the LF test program "ShutdownStarvation2 + keepalive + stop at 1 s"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port                | values    |
      | main.e1.triggered   | 1 @ 1 s   |
      | main.e1.stopped     | 1 @ 1 s/1 |
      | main.e2.stopped     | 0 @ 1 s/1 |

  @obligation:rule-success.MessageCrosses @obligation:rule-failure.EnclaveStarves.2
  Scenario: rule MessageCrosses, EnclaveStarves — an enclave inside a container sends to its parent with a delay (LF ContainedEnclaveToParent)
    # No keepalive, as in C: the run ends at the timeout, not by starvation at (975 ms, 1).
    Given the LF test program "ContainedEnclaveToParent"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port           | values |
      | main.r.got     | 0 @ 50 ms; 100 @ 150 ms; 200 @ 250 ms; 300 @ 350 ms; 400 @ 450 ms; 500 @ 550 ms; 600 @ 650 ms; 700 @ 750 ms; 800 @ 850 ms; 900 @ 950 ms |
      | main.r.ordered | true @ 50 ms; true @ 75 ms; true @ 150 ms; true @ 175 ms; true @ 250 ms; true @ 275 ms; true @ 350 ms; true @ 375 ms; true @ 450 ms; true @ 475 ms; true @ 550 ms; true @ 575 ms; true @ 650 ms; true @ 675 ms; true @ 750 ms; true @ 775 ms; true @ 850 ms; true @ 875 ms; true @ 950 ms; true @ 975 ms |
      | main.r.counts  | 10 10 @ 1 s |

  @obligation:rule-success.MessageCrosses
  Scenario: rule MessageCrosses — a message after the receiver's last tag is dropped, without a Tardy fault for a supervised sink
    # The sender's body at 50 ms takes 500 ms (a platform cost on the real clock): the message
    # leaves at 550 ms, after the receiver's last tag (120 ms, reached through maxwait) unless the
    # receiver lags 400 ms; the step checks both physical times. Real time: the virtual
    # clock does not see the maxwait wake.
    Given a sender enclave that sends only at 50 ms, in a body that takes 500 ms, and a receiver enclave with maxwait 20 ms; the sink is supervised
    When the program runs in real time with timeout 120 ms
    Then the message of 50 ms was sent after the receiver's last tag and is dropped without a fault
