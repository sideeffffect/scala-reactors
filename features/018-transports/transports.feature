Feature: Transports
  A transport moves the frames of the federation protocol between the nodes: the RTI and the
  federates. The in-memory transport injects latency per frame; the TCP transports of both families
  share one wire format. Delivery is reliable and in order for each pair of nodes, as on TCP.
  Spec: 018-transports.allium. Document: 018-transports.md.

  TCP scenarios run on loopback ports that the operating system chooses, so runs of the two families
  at the same time do not collide.

  @obligation:invariant.Frame.BinaryRoundTrip
  Scenario: invariant BinaryRoundTrip — for any frame, its binary form reads back as the frame
    Then for any frame of the protocol, reading its binary form gives the same frame

  @obligation:invariant.Frame.FramedAsLengthThenBytes
  Scenario: invariant FramedAsLengthThenBytes — a frame on a stream is its length, then its binary form
    Then a NET frame for 20 ms on a stream is a 4-byte length followed by its binary form

  @obligation:invariant.InOrderPerPair
  Scenario: invariant InOrderPerPair — later frames with less latency do not overtake earlier ones
    Given an in-memory transport where the frame number k takes (10 - k) × 5 ms
    When node 0 sends frames number 0 to 9 to node 1, which has joined
    Then node 1 receives the frames number 0 to 9 in that order

  @obligation:rule-success.LostConnectionResigns
  Scenario: rule LostConnectionResigns — the RTI counts a federate whose connection closes without Done as resigned and grants its downstream
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 0 sends NET 10 ms
    And federate 1 sends NET 10 ms
    Then the RTI grants federate 1 no tag at or after 10 ms
    When the connection to federate 0 closes
    Then the RTI counts federate 0 as lost
    And the RTI grants federate 1 TAG forever

  @obligation:rule-failure.LostConnectionResigns.1
  Scenario: rule LostConnectionResigns — a connection that closes after Done changes nothing
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 0 resigns
    And the connection to federate 0 closes
    Then the RTI counts no federate as lost

  @obligation:rule-success.LostConnectionResigns
  Scenario Template: rule LostConnectionResigns — the source federate crashes after two messages; relay and sink assume its input absent and run to the timeout (<coordination>, <mode>)
    Given the federated pipeline with <coordination> coordination
    And the source federate's connection closes without Done right after its message number 2
    When the federation runs in memory in <mode> with timeout 100 ms
    Then federated port "main.sink.seen" has the values "5 ms: 10, 15 ms: 20"
    And every federate ends at (100 ms, 0)

    Examples:
      | coordination  | mode      |
      | decentralized | fast mode |
      | decentralized | real time |
      | centralized   | fast mode |
      | centralized   | real time |

  @obligation:rule-success.LostConnectionResigns
  Scenario Template: rule LostConnectionResigns — over TCP, the source federate crashes after two messages: its sockets close, relay and sink assume its input absent and run to the timeout (<coordination>, <mode>)
    Given the federated pipeline with <coordination> coordination
    And the source federate's connection closes without Done right after its message number 2
    When the federation runs over TCP in <mode> with timeout 100 ms
    Then federated port "main.sink.seen" has the values "5 ms: 10, 15 ms: 20"
    And every federate ends at (100 ms, 0)

    Examples:
      | coordination  | mode      |
      | decentralized | fast mode |
      | decentralized | real time |
      | centralized   | fast mode |
      | centralized   | real time |

  @obligation:rule-success.FailedFederateResigns
  Scenario: rule FailedFederateResigns — a federate that reports failure counts as resigned; its downstream gets TAG forever
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 0 sends NET 10 ms
    And federate 1 sends NET 10 ms
    Then the RTI grants federate 1 no tag at or after 10 ms
    When federate 0 reports failure
    Then the RTI counts federate 0 as failed
    And the RTI counts no federate as lost
    And the RTI grants federate 1 TAG forever

  @obligation:rule-failure.FailedFederateResigns.1
  Scenario: rule FailedFederateResigns — a failure report after Done changes nothing
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When every federate says hello with clock 0 ms
    And federate 0 resigns
    And federate 0 reports failure
    Then the RTI counts no federate as failed

  @obligation:rule-success.FederateStopsWhenRtiFails
  Scenario Template: rule FederateStopsWhenRtiFails — the RTI <end> 25 ms after the start: every federate stops one microstep after its current tag, long before the timeout (<coordination>, <transport>)
    Given the federated pipeline with <coordination> coordination
    And the RTI <end> 25 ms after it sent the start time
    When the federation with that RTI runs <transport> in real time with timeout 1 sec
    Then every federate ends one microstep after a tag it began, before 1 sec

    Examples:
      | end                         | coordination  | transport |
      | fails                       | decentralized | in-memory |
      | fails                       | centralized   | in-memory |
      | closes its connections      | decentralized | in-memory |
      | closes its connections      | centralized   | in-memory |
      | fails                       | decentralized | over-TCP  |
      | fails                       | centralized   | over-TCP  |
      | closes its connections      | decentralized | over-TCP  |
      | closes its connections      | centralized   | over-TCP  |

  @obligation:rule-failure.FederateStopsWhenRtiFails.1
  Scenario Template: rule FederateStopsWhenRtiFails — the RTI closes its connections only after every federate has sent Done: every federate ends at the timeout (<coordination>, <transport>)
    Given the federated pipeline with <coordination> coordination
    When the federation runs <transport> in real time with timeout 100 ms
    Then every federate ends at (100 ms, 0)

    Examples:
      | coordination  | transport |
      | decentralized | in memory |
      | centralized   | over TCP  |

  @obligation:rule-success.EarlyFrameWaitsForJoin
  Scenario: rule EarlyFrameWaitsForJoin — frames sent before a node joins wait and keep their order
    Given an in-memory transport without latency
    When node 0 sends frames number 0 to 9 to node 1, which has not joined
    And node 1 joins the transport
    Then node 1 receives the frames number 0 to 9 in that order

  @obligation:rule-failure.EarlyFrameWaitsForJoin.1
  Scenario: rule EarlyFrameWaitsForJoin — a frame to a joined node is delivered at once
    Given an in-memory transport without latency
    When node 0 sends frames number 0 to 2 to node 1, which has joined
    Then node 1 receives the frames number 0 to 2 in that order

  @obligation:rule-success.AddressesFromPlacement
  Scenario: rule AddressesFromPlacement — federates at their `at` host, the RTI at the federation's `rti` host
    Given a federation with its RTI at 127.0.0.1:15999, federate a at 10.0.0.7:15046 and federate b without a host
    Then the node addresses are "RTI 127.0.0.1:15999, 0 10.0.0.7:15046, 1 localhost:0"

  @obligation:rule-success.NetworkTransportNeedsFixedPorts
  Scenario: rule NetworkTransportNeedsFixedPorts — port 0 is rejected for a network transport
    Given a federation with its RTI at 127.0.0.1:15999, federate a at 10.0.0.7:15046 and federate b without a host
    Then the port check of the node addresses fails with a message containing "fixed port"

  @obligation:rule-failure.NetworkTransportNeedsFixedPorts.1
  Scenario: rule NetworkTransportNeedsFixedPorts — fixed ports for every node pass the check
    Given a federation with its RTI at 127.0.0.1:15999, federate a at 10.0.0.7:15046 and federate b at 10.0.0.8:15047
    Then the port check of the node addresses passes

  @obligation:invariant.TcpEqualsInMemory
  Scenario Template: invariant TcpEqualsInMemory — a federation over TCP gives the trace of the program without federates (<coordination>, fast)
    Given the federated pipeline with <coordination> coordination
    When the federation runs over TCP in fast mode with timeout 100 ms
    Then the federation trace equals the trace of the program without federates
    And every federate ends at the final tag of the program without federates

    Examples:
      | coordination  |
      | decentralized |
      | centralized   |

  @obligation:invariant.TcpEqualsInMemory
  Scenario Template: invariant TcpEqualsInMemory — stop consensus over TCP matches the program without federates (<coordination>, real time)
    Given the federated pipeline with <coordination> coordination
    And the source federate requests stop when it sends its third value
    When the federation runs over TCP in real time with timeout 60 ms
    Then the federation stopped like the program without federates

    Examples:
      | coordination  |
      | decentralized |
      | centralized   |

  @obligation:invariant.TcpEqualsInMemory
  Scenario: invariant TcpEqualsInMemory — a zero-delay cycle over TCP with centralized coordination (PTAG)
    Given the federated loop with centralized coordination
    When the federation runs over TCP in fast mode with timeout 100 ms
    Then the federation trace equals the trace of the program without federates

  @obligation:rule-success.RtiReportsEnd
  Scenario: rule RtiReportsEnd — the end of the RTI names the lost and the failed federates
    When federate 0 resigns, the connection of federate 1 closes and federate 2 fails
    Then the end of the RTI is finished, with federate 1 lost and federate 2 failed

  @obligation:rule-failure.RtiReportsEnd.1
  Scenario: rule RtiReportsEnd — an RTI that has closed reports no second end
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When the RTI closes
    And every federate resigns
    Then the RTI has reported one end: closed early

  @obligation:rule-success.RtiClosedEarly
  Scenario: rule RtiClosedEarly — whoever waits for an RTI that is released early gets an answer
    When the RTI is released while its federates run
    Then the end of the RTI is closed early

  @obligation:rule-failure.RtiClosedEarly.1
  Scenario: rule RtiClosedEarly — a close after the end changes nothing
    Given the RTI of the federated pipeline with centralized coordination, fed by hand
    When every federate resigns
    And the RTI closes
    Then the RTI has reported one end: finished, without lost or failed federates

  @obligation:rule-success.RtiProcessReportsFailure
  Scenario: rule RtiProcessReportsFailure — a failed federate makes the RTI process fail
    Given a federation with two federates and its RTI at free local ports
    When the RTI process runs, federate 0 resigns and federate 1 fails
    Then the RTI process fails with a message containing "federate 1"

  @obligation:rule-failure.RtiProcessReportsFailure.1
  Scenario: rule RtiProcessReportsFailure — without a failed federate the RTI process ends normally
    Given a federation with two federates and its RTI at free local ports
    When the RTI process runs, federate 0 resigns and federate 1 resigns
    Then the RTI process ends without an error
