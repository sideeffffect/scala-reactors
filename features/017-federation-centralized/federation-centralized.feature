Feature: Centralized coordination, the RTI and stop consensus
  In centralized coordination the RTI forwards every link message and grants tag advances: TAG(g)
  when no message at or below g can still come, PTAG(g) when none below g can. In both
  coordinations it fixes the start time and runs stop consensus.
  Spec: specs/017-federation-centralized.allium. Document: docs/features/017-federation-centralized.md.

  The pipeline (src, relay, sink) and the zero-delay loop (counter, doubler) are those of
  features/016-federation-decentralized. "The RTI fed by hand" runs the RTI alone: the scenario
  sends it frames and reads what it sends back; every federate's clock is 0, so tags are relative.
  "TAG just before t" is reactor-c `lf_tag_latest_earlier(t)`: (t - 1 ns, the largest microstep).

  @obligation:invariant.CentralizedEqualsTwin
  Scenario: invariant CentralizedEqualsTwin — fast mode gives the trace of the program without federates
    Given the federated pipeline with centralized coordination
    When the federation runs in memory in fast mode with timeout 100 ms
    Then the federation trace equals the trace of the program without federates
    And every federate ends at the final tag of the program without federates

  @obligation:invariant.CentralizedEqualsTwin
  Scenario: invariant CentralizedEqualsTwin — links without after keep the tag
    Given the federated pipeline with centralized coordination
    And the relay-to-sink link has no after delay
    When the federation runs in memory in fast mode with timeout 100 ms
    Then the federation trace equals the trace of the program without federates
    And every federate ends at the final tag of the program without federates

  @obligation:invariant.CentralizedEqualsTwin
  Scenario: invariant CentralizedEqualsTwin — real time gives the trace of the program without federates
    Given the federated pipeline with centralized coordination
    When the federation runs in memory in real time with timeout 60 ms
    Then the federation trace equals the trace of the program without federates
    And every federate ends at the final tag of the program without federates

  @obligation:invariant.CentralizedEqualsTwin @obligation:rule-success.RtiGrantsProvisionalTag
  Scenario: invariant CentralizedEqualsTwin — a zero-delay cycle between federates progresses with PTAG
    Given the federated loop with centralized coordination
    When the federation runs in memory in fast mode with timeout 100 ms
    Then the federation trace equals the trace of the program without federates
    And every federate ends at the final tag of the program without federates

  @obligation:invariant.FederatesStopAtOneTag
  Scenario Template: invariant FederatesStopAtOneTag — without after delays every federate ends at the stop tag (20 ms, 1) (<coordination>, fast)
    Given the federated pipeline with <coordination> coordination
    And the relay-to-sink link has no after delay
    And the source federate requests stop when it sends its third value
    When the federation runs in memory in fast mode with timeout 100 ms
    Then every federate ends at (20 ms, 1)
    And the federation stopped like the program without federates

    Examples:
      | coordination  |
      | decentralized |
      | centralized   |

  @obligation:invariant.FederatesStopAtOneTag
  Scenario Template: invariant FederatesStopAtOneTag — with after 5 ms every federate ends at one tag from (20 ms, 1) to (25 ms, 1) (<coordination>, fast)
    Given the federated pipeline with <coordination> coordination
    And the source federate requests stop when it sends its third value
    When the federation runs in memory in fast mode with timeout 100 ms
    Then the federation stopped like the program without federates

    Examples:
      | coordination  |
      | decentralized |
      | centralized   |

  @obligation:invariant.FederatesStopAtOneTag
  Scenario Template: invariant FederatesStopAtOneTag — stop consensus in real time matches the program without federates (<coordination>)
    Given the federated pipeline with <coordination> coordination
    And the source federate requests stop when it sends its third value
    When the federation runs in memory in real time with timeout 60 ms
    Then the federation stopped like the program without federates

    Examples:
      | coordination  |
      | decentralized |
      | centralized   |

  @obligation:invariant.FederatesStopAtOneTag
  Scenario Template: invariant FederatesStopAtOneTag — a slow stop consensus (30 ms per frame) still ends at one tag (<coordination>)
    Given the federated pipeline with <coordination> coordination
    And the source federate requests stop when it sends its third value
    And every stop-consensus frame takes 30 ms on the in-memory transport
    When the federation runs in memory in real time with timeout 200 ms
    Then the federation stopped like the program without federates

    Examples:
      | coordination  |
      | decentralized |
      | centralized   |

  @obligation:invariant.CentralizedEqualsTwin @obligation:rule-success.RtiGrantsProvisionalTag
  Scenario Template: invariant CentralizedEqualsTwin — LF LoopDistributedCentralizedPrecedence: in a zero-delay cycle between federates, reaction(in) runs before the later reaction(t) at every tag (<mode>)
    Given the federation LoopDistributedCentralizedPrecedence ported from LF, with centralized coordination
    When the federation runs in memory in <mode> with timeout 50 ms
    Then federated port "main.left.seen" has the values "0: 0, 10 ms: -1, 20 ms: -2, 30 ms: -3, 40 ms: -4, 50 ms: -5"
    And federated port "main.right.seen" has the values "0: 0, 10 ms: 1, 20 ms: 2, 30 ms: 3, 40 ms: 4, 50 ms: 5"
    And the federation trace equals the trace of the program without federates
    And every federate ends at the final tag of the program without federates

    Examples:
      | mode      |
      | fast mode |
      | real time |

  @obligation:invariant.CentralizedEqualsTwin
  Scenario Template: invariant CentralizedEqualsTwin — LF DistributedLoopedAction: ten values per time in superdense time cross the RTI with their microsteps (<mode>)
    Given the federation DistributedLoopedAction ported from LF, with centralized coordination
    When the federation runs in memory in <mode> with timeout 100 ms
    Then federated port "main.receiver.got" has the values "0: 0, 0 microstep 1: 1, 0 microstep 2: 2, 0 microstep 3: 3, 0 microstep 4: 4, 0 microstep 5: 5, 0 microstep 6: 6, 0 microstep 7: 7, 0 microstep 8: 8, 0 microstep 9: 9, 40 ms: 0, 40 ms microstep 1: 1, 40 ms microstep 2: 2, 40 ms microstep 3: 3, 40 ms microstep 4: 4, 40 ms microstep 5: 5, 40 ms microstep 6: 6, 40 ms microstep 7: 7, 40 ms microstep 8: 8, 40 ms microstep 9: 9, 80 ms: 0, 80 ms microstep 1: 1, 80 ms microstep 2: 2, 80 ms microstep 3: 3, 80 ms microstep 4: 4, 80 ms microstep 5: 5, 80 ms microstep 6: 6, 80 ms microstep 7: 7, 80 ms microstep 8: 8, 80 ms microstep 9: 9"
    And the federation trace equals the trace of the program without federates
    And every federate ends at the final tag of the program without federates

    Examples:
      | mode      |
      | fast mode |
      | real time |

  @obligation:invariant.FederatesStopAtOneTag
  Scenario Template: invariant FederatesStopAtOneTag — LF DistributedStop: both federates stop at (1 us, 1) (<coordination>, <mode>)
    Given the federation DistributedStop ported from LF, with <coordination> coordination
    When the federation runs in memory in <mode> until it stops
    Then every federate ends at (1 us, 1)
    And federated port "main.receiver.got" has the values "0: 42, 0 microstep 1: 42, 1 us: 42, 1 us microstep 1: 42"
    And the federation trace equals the trace of the program without federates

    Examples:
      | coordination  | mode      |
      | decentralized | fast mode |
      | centralized   | fast mode |
      | centralized   | real time |

  @obligation:invariant.FederatesStopAtOneTag
  Scenario: invariant FederatesStopAtOneTag — LF DistributedStop: both federates stop at (1 us, 1); at that stop tag the receiver may assume its input absent (decentralized, real time; LF's receiver does not check it)
    Given the federation DistributedStop ported from LF, with decentralized coordination
    When the federation runs in memory in real time until it stops
    Then every federate ends at (1 us, 1)
    And federated port "main.receiver.got" has the values "0: 42, 0 microstep 1: 42, 1 us: 42" before the stop tag
    And the federation trace equals the trace of the program without federates, but at the stop tag inputs may be absent

  @obligation:invariant.FederatesStopAtOneTag
  Scenario Template: invariant FederatesStopAtOneTag — LF DistributedStop with 30 ms stop frames: no federate reaches the proposed stop tag before the grant (<coordination>, <mode>)
    Given the federation DistributedStop ported from LF, with <coordination> coordination
    And every stop-consensus frame takes 30 ms on the in-memory transport
    When the federation runs in memory in <mode> until it stops
    Then every federate ends at (1 us, 1)
    And the federation trace equals the trace of the program without federates

    Examples:
      | coordination  | mode      |
      | decentralized | fast mode |
      | centralized   | fast mode |
      | centralized   | real time |

  @obligation:invariant.FederatesStopAtOneTag
  Scenario: invariant FederatesStopAtOneTag — LF DistributedStop with 30 ms stop frames: no federate reaches the proposed stop tag before the grant; at the stop tag inputs may be absent (decentralized, real time)
    Given the federation DistributedStop ported from LF, with decentralized coordination
    And every stop-consensus frame takes 30 ms on the in-memory transport
    When the federation runs in memory in real time until it stops
    Then every federate ends at (1 us, 1)
    And the federation trace equals the trace of the program without federates, but at the stop tag inputs may be absent

  @obligation:invariant.FederatesStopAtOneTag
  Scenario Template: invariant FederatesStopAtOneTag — LF DistributedStopZero: a stop requested at (0, 0) ends both federates at (0, 1) (<coordination>, <mode>)
    Given the federation DistributedStopZero ported from LF, with <coordination> coordination
    When the federation runs in memory in <mode> until it stops
    Then every federate ends at (0 ms, 1)
    And federated port "main.receiver.got" has the values "0: 42"
    And the federation trace equals the trace of the program without federates

    Examples:
      | coordination  | mode      |
      | decentralized | fast mode |
      | centralized   | fast mode |
      | decentralized | real time |
      | centralized   | real time |

  @obligation:invariant.FederatesStopAtOneTag
  Scenario Template: invariant FederatesStopAtOneTag — LF StopAtShutdown: federates keep alive to the timeout (reactor-c forces keepalive for federates); stop requests in shutdown reactions do not extend the run (<coordination>, <mode>)
    Given the federation StopAtShutdown ported from LF, with <coordination> coordination
    When the federation runs in memory in <mode> with timeout 20 ms
    Then every federate ends at (20 ms, 0)
    And federated port "main.a.got" has the values "10 ms: 1"

    Examples:
      | coordination  | mode      |
      | decentralized | fast mode |
      | centralized   | fast mode |
      | decentralized | real time |
      | centralized   | real time |

  @obligation:invariant.FederatesStopAtOneTag
  Scenario Template: invariant FederatesStopAtOneTag — LF PingPongDistributed: ten round trips in superdense time, then both federates stop at (0, 10) (<coordination>, <mode>)
    Given the federation PingPongDistributed ported from LF, with <coordination> coordination
    When the federation runs in memory in <mode> until it stops
    Then every federate ends at (0 ms, 10)
    And federated port "main.pong.got" has the values "0: 10, 0 microstep 1: 9, 0 microstep 2: 8, 0 microstep 3: 7, 0 microstep 4: 6, 0 microstep 5: 5, 0 microstep 6: 4, 0 microstep 7: 3, 0 microstep 8: 2, 0 microstep 9: 1"
    And the federation trace equals the trace of the program without federates

    Examples:
      | coordination  | mode      |
      | decentralized | fast mode |
      | centralized   | fast mode |
      | decentralized | real time |
      | centralized   | real time |

  @obligation:invariant.CentralizedEqualsTwin
  Scenario Template: invariant CentralizedEqualsTwin — LF DisconnectedInput: a federate loop where one input has no reaction (<mode>)
    Given the federation DisconnectedInput ported from LF, with centralized coordination
    When the federation runs in memory in <mode> with timeout 100 ms
    Then federated port "main.b.got" has the values "0: 42, 25 ms: 42, 50 ms: 42, 75 ms: 42, 100 ms: 42"
    And the federation trace equals the trace of the program without federates
    And every federate ends at the final tag of the program without federates

    Examples:
      | mode      |
      | fast mode |
      | real time |

  # LF StpViolation.lf: thread period 100 ms, timeout 2 s, and the RTI's DELAY_START (1 s). Here
  # the period is 10 ms, the start delay 100 ms (DELAY_START at 1/10) and the timeout 1 s. The
  # program is built before the hello; the start delay absorbs the rest of a cold start (the RTI's
  # first frames, the first tag). Measured 2026-12-06, cold JVM under 16 CPU burners on 16 cores:
  # the startup reaction ran up to 254 ms after the start time, and the ten 10 ms sleeps of the
  # thread overshoot under load. The ten events then end before about 254 + 100 + overshoot ms, so
  # the 1 s timeout leaves more than 500 ms of slack (200 ms failed: 9 of 10 values).
  @obligation:rule-success.RtiGrantsTag @obligation:rule-success.PhysicalEventNotBelowClaimedNet
  Scenario: rule PhysicalEventNotBelowClaimedNet — LF StpViolation: physical actions in two federates of a zero-delay cycle drive messages through the RTI; no NET goes back, and each receiver gets all 10
    Given the federation StpViolation ported from LF, with centralized coordination
    When the federation runs in memory in real time with timeout 1 s and start delay 100 ms
    Then federated port "main.r0.r.count" has the values "1000 ms: 10"
    And federated port "main.r1.r.count" has the values "1000 ms: 10"

  @obligation:rule-success.PhysicalEventNotBelowClaimedNet
  Scenario: rule PhysicalEventNotBelowClaimedNet — a watchdog expiry is a physical event: while its handler runs 8 ms, the NET does not pass the expiry, and the message of its reaction is on time at a downstream federate with a 1 ms timer
    Given the federation WatchdogNet with centralized coordination
    When the federation runs in memory in real time with timeout 50 ms
    Then federated port "main.s.seen" has the values "5 ms: 1, 15 ms: 1, 25 ms: 1, 35 ms: 1, 45 ms: 1"
    And federated port "main.s.late" has no value

  @obligation:rule-success.NetBoundedByPhysicalPath
  Scenario: rule NetBoundedByPhysicalPath — a physical action with min delay 30 ms that reaches an output bounds the NET by the clock plus 30 ms minus 1 ns (reactor-c bounded_NET)
    Given the federation PhysicalActionToOutput with centralized coordination
    And every frame sent is recorded with the sender's clock
    When the federation runs in memory in real time with timeout 100 ms
    Then federate 0 sends a NET above its clock
    And every NET of federate 0 is below its clock plus 30 ms

  @obligation:rule-failure.NetBoundedByPhysicalPath.1
  Scenario: rule NetBoundedByPhysicalPath — a physical action that reaches no output does not bound the NET: it is the next event, the timeout
    Given the federation PhysicalActionWithoutOutput with centralized coordination
    And every frame sent is recorded with the sender's clock
    When the federation runs in memory in real time with timeout 100 ms
    Then federate 0 sends NET 100 ms while its clock is below 50 ms

  @obligation:rule-success.RtiFixesStartTime
  Scenario: rule RtiFixesStartTime — the start time is the latest clock, sent to every federate
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When federate 0 says hello with clock 5 ms
    And federate 1 says hello with clock 9 ms
    And federate 2 says hello with clock 7 ms
    Then the RTI sends the start time 9 ms to every federate, once

  @obligation:rule-failure.RtiFixesStartTime.1
  Scenario: rule RtiFixesStartTime — no start before every federate has said hello
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When federate 0 says hello with clock 5 ms
    And federate 1 says hello with clock 9 ms
    Then the RTI sends no start time

  @obligation:rule-failure.RtiFixesStartTime.2
  Scenario: rule RtiFixesStartTime — a second hello does not restart the federation
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 0 says hello with clock 50 ms
    Then the RTI sends the start time 0 ms to every federate, once

  @obligation:rule-success.RtiCountsMessagesInTransit @obligation:rule-failure.RtiGrantsTag.2 @obligation:rule-failure.RtiGrantsProvisionalTag.2
  Scenario: rule RtiCountsMessagesInTransit, RtiGrantsTag, RtiGrantsProvisionalTag — a message in transit is not hidden by an older NET (reactor-c in-transit tags)
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 0 sends NET 50 ms
    And the source sends a message for 10 ms to the relay
    And federate 1 sends NET 100 ms
    And federate 2 sends NET 20 ms
    Then the RTI grants federate 2 no tag at or after 15 ms

  @obligation:rule-success.LtcClearsMessagesInTransit @obligation:rule-success.RtiGrantsTag
  Scenario: rule LtcClearsMessagesInTransit — once the relay completes 10 ms, the sink gets TAG just before its EIMT 55 ms, past its NET 20 ms
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 0 sends NET 50 ms
    And the source sends a message for 10 ms to the relay
    And federate 1 sends NET 100 ms
    And federate 2 sends NET 20 ms
    And federate 1 sends LTC 10 ms
    And federate 1 sends NET 100 ms
    Then the RTI grants federate 2 TAG just before 55 ms

  @obligation:rule-failure.RtiGrantsTag.1 @obligation:rule-failure.RtiGrantsProvisionalTag.1
  Scenario: rule RtiGrantsTag, RtiGrantsProvisionalTag — in decentralized coordination the RTI grants nothing
    Given the RTI of the federated loop with decentralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 0 sends NET 10 ms
    And federate 1 sends LTC 10 ms
    Then the RTI sends no grant

  @obligation:rule-failure.RtiGrantsTag.3
  Scenario: rule RtiGrantsTag — a tag is granted once
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 0 sends NET 50 ms
    And federate 1 sends NET 100 ms
    And federate 2 sends NET 20 ms
    And federate 2 sends NET 20 ms
    Then the RTI grants federate 2 TAG just before 55 ms once

  @obligation:rule-success.RtiGrantsTag
  Scenario: rule RtiGrantsTag — the upstream LTC bound is granted as it is, past the NET (reactor-c lf_delay_strict)
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 1 sends NET 10 ms
    And federate 0 sends LTC 30 ms
    Then the RTI's last grant to federate 1 is TAG 30 ms

  @obligation:rule-success.RtiGrantsTag
  Scenario: rule RtiGrantsTag — with an after delay the LTC bound is strict: LTC 10 ms + 5 ms gives TAG just before 15 ms
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 0 sends NET 100 ms
    And federate 2 sends NET 12 ms
    Then the RTI grants federate 2 no tag at or after 12 ms
    When federate 1 sends LTC 10 ms
    Then the RTI's last grant to federate 2 is TAG just before 15 ms

  @obligation:rule-success.RtiGrantsTag
  Scenario: rule RtiGrantsTag — a federate whose upstreams have all resigned gets TAG forever
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 1 sends NET 10 ms
    And federate 0 resigns
    Then the RTI grants federate 1 TAG forever

  @obligation:rule-success.RtiGrantsProvisionalTag @obligation:rule-failure.RtiGrantsProvisionalTag.5
  Scenario: rule RtiGrantsProvisionalTag — in a zero-delay cycle both federates get PTAG at the start tag, once
    Given the RTI of the federated loop with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 0 sends NET 0 ms
    Then the RTI grants federate 0 PTAG 0 ms once
    And the RTI grants federate 1 PTAG 0 ms once
    And the RTI grants federate 0 no TAG

  @obligation:rule-failure.RtiGrantsProvisionalTag.3
  Scenario: rule RtiGrantsProvisionalTag — a federate outside a zero-delay cycle gets no PTAG; it waits for its upstream's LTC (reactor-c is_in_zero_delay_cycle)
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 0 sends NET 10 ms
    And federate 1 sends NET 10 ms
    Then the RTI grants federate 1 no PTAG
    When federate 0 sends LTC 10 ms
    Then the RTI grants federate 1 TAG 10 ms

  @obligation:rule-failure.RtiGrantsProvisionalTag.4
  Scenario: rule RtiGrantsProvisionalTag — in a zero-delay cycle, an upstream outside the cycle that may send at the NET blocks the PTAG (reactor-c eimt_strict)
    Given the RTI of the federated sourced-loop with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 0 sends NET 10 ms
    And federate 2 sends NET 10 ms
    And federate 1 sends NET 10 ms
    Then the RTI grants federate 1 no PTAG 10 ms
    When federate 0 sends NET 20 ms
    Then the RTI grants federate 1 PTAG 10 ms once

  @obligation:rule-success.StopRequestOpensRound
  Scenario: rule StopRequestOpensRound — a stop request queries every federate
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 0 requests stop at 20 ms
    Then the RTI sends every federate 1 stop query for 20 ms

  @obligation:rule-failure.StopRequestOpensRound.1
  Scenario: rule StopRequestOpensRound — a second request during a round opens no new round
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 0 requests stop at 20 ms
    And federate 2 requests stop at 30 ms
    Then the RTI sends every federate 1 stop query for 20 ms

  @obligation:rule-failure.StopRequestOpensRound.2
  Scenario: rule StopRequestOpensRound — a request after the stop is granted opens no new round
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 0 requests stop at 20 ms
    And federate 0 replies to the stop query with 20 ms
    And federate 1 replies to the stop query with 25 ms
    And federate 2 replies to the stop query with 20 ms
    And federate 1 requests stop at 40 ms
    Then the RTI sends every federate 1 stop query for 20 ms

  @obligation:rule-success.StopGrantedAtLargestReply
  Scenario: rule StopGrantedAtLargestReply — the stop tag is the largest reply
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 0 requests stop at 20 ms
    And federate 0 replies to the stop query with 20 ms
    And federate 1 replies to the stop query with 25 ms
    And federate 2 replies to the stop query with 20 ms
    Then the RTI grants stop at 25 ms to every federate

  @obligation:rule-failure.StopGrantedAtLargestReply.1
  Scenario: rule StopGrantedAtLargestReply — no stop before every live federate has replied
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 0 requests stop at 20 ms
    And federate 0 replies to the stop query with 20 ms
    And federate 1 replies to the stop query with 25 ms
    Then the RTI grants no stop

  @obligation:projection.Rti.live_federates
  Scenario: projection live_federates — a federate that has resigned need not reply
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 2 resigns
    And federate 0 requests stop at 20 ms
    And federate 0 replies to the stop query with 20 ms
    And federate 1 replies to the stop query with 30 ms
    Then the RTI grants stop at 30 ms to federates 0 and 1

  @obligation:invariant.CentralizedEqualsTwin
  Scenario Template: invariant CentralizedEqualsTwin — federation and deadline priority: in the receiving federate a reaction with a deadline at level 1 runs before an independent one at level 0, and first waits for the link it reads (<mode>, 20 ms per link message)
    Given the federation DeadlinePriorityFederation with centralized coordination
    And every link message takes 20 ms on the in-memory transport
    When the federation runs in memory in <mode> with timeout 300 ms
    Then federated reaction "main.r.b.r" runs before "main.r.a.r" at the tags "0, 100 ms, 200 ms, 300 ms"
    And federated port "main.r.b.got" has the values "0: 1, 100 ms: 2, 200 ms: 3, 300 ms: 4"
    And the federation trace equals the trace of the program without federates

    Examples:
      | mode      |
      | fast mode |
      | real time |

  @obligation:rule-success.NetOnDemand
  # No timeout: the idle sender never ends on its own, so without NET pulls the RTI never grants the
  # receiver its 10 ms tick. The run ends only through the receiver's stop request at 100 ms, so the
  # check does not depend on how far the loaded machine lags physical time.
  Scenario: rule NetOnDemand — a receiver with a 10 ms timer waits for grants behind an idle federate with a physical action that never ends on its own; the RTI pulls its NET, and the receiver runs every tick and stops the federation at its 100 ms tick
    Given the federation IdlePhysicalSender with centralized coordination
    And every frame sent is recorded with the sender's clock
    When the federation runs in memory in real time until it stops
    Then federated port "main.s.ticks" has, at any tags, the values "0, 10, 20, 30, 40, 50, 60, 70, 80, 90, 100"
    And the federation stops without a timeout, every federate at one tag
    And federate 0 gets a pull

  @obligation:rule-success.NetOnDemand
  Scenario: rule NetOnDemand — a receiver that waits for a grant only at the timeout tag: the RTI pulls only there, so the idle federate with a physical action sends few NETs (a 5 ms heartbeat sent 23)
    Given the federation IdlePhysicalSenderQuietReceiver with centralized coordination
    And every frame sent is recorded with the sender's clock
    When the federation runs in memory in real time with timeout 100 ms
    Then federate 0 gets at most 4 pulls
    And federate 0 sends at most 10 horizons and 10 NETs

  @obligation:rule-failure.NetOnDemand.1
  Scenario: rule NetOnDemand — no physical path: the RTI holds grants of the pipeline but never pulls a NET
    Given the federated pipeline with centralized coordination
    And every frame sent is recorded with the sender's clock
    When the federation runs in memory in real time with timeout 100 ms
    Then no federate gets a pull
