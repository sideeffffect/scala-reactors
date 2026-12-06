Feature: Centralized coordination, the RTI and stop consensus
  In centralized coordination the RTI forwards every link message and grants tag advances: TAG(g)
  when no message at or below g can still come, PTAG(g) when none below g can. In both
  coordinations it fixes the start time and runs stop consensus.
  Spec: specs/017-federation-centralized.allium. Document: docs/features/017-federation-centralized.md.

  The pipeline (src, relay, sink) and the zero-delay loop (counter, doubler) are those of
  features/016-federation-decentralized. "The RTI fed by hand" runs the RTI alone: the scenario
  sends it frames and reads what it sends back; every federate's clock is 0, so tags are relative.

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
      | decentralized | real time |
      | centralized   | real time |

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
      | decentralized | real time |
      | centralized   | real time |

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
  Scenario: rule RtiCountsMessagesInTransit — a message in transit is not hidden by an older NET (reactor-c in-transit tags)
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 0 sends NET 50 ms
    And the source sends a message for 10 ms to the relay
    And federate 1 sends NET 100 ms
    And federate 2 sends NET 20 ms
    Then the RTI grants federate 2 no tag at or after 15 ms

  @obligation:rule-success.LtcClearsMessagesInTransit @obligation:rule-success.RtiGrantsTag
  Scenario: rule LtcClearsMessagesInTransit — once the relay completes 10 ms, the sink gets TAG 20 ms
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 0 sends NET 50 ms
    And the source sends a message for 10 ms to the relay
    And federate 1 sends NET 100 ms
    And federate 2 sends NET 20 ms
    And federate 1 sends LTC 10 ms
    And federate 1 sends NET 100 ms
    Then the RTI grants federate 2 TAG 20 ms

  @obligation:rule-failure.RtiGrantsTag.1 @obligation:rule-failure.RtiGrantsProvisionalTag.1
  Scenario: rule RtiGrantsTag — in decentralized coordination the RTI grants nothing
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
    Then the RTI grants federate 2 TAG 20 ms once

  @obligation:rule-success.RtiGrantsProvisionalTag @obligation:rule-failure.RtiGrantsProvisionalTag.3
  Scenario: rule RtiGrantsProvisionalTag — in a zero-delay cycle both federates get PTAG at the start tag, once
    Given the RTI of the federated loop with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 0 sends NET 0 ms
    Then the RTI grants federate 0 PTAG 0 ms once
    And the RTI grants federate 1 PTAG 0 ms once
    And the RTI grants federate 0 no TAG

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
