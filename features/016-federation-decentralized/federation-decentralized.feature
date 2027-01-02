Feature: Federation and decentralized coordination
  A federation runs each top-level instance (a federate) as its own program. Values cross between
  federates only through links, which keep the tag (plus `after`). In decentralized coordination a
  federate waits for its inputs up to its `maxwait`; a message that comes later is tardy.
  Spec: 016-federation-decentralized.allium. Document: 016-federation-decentralized.md.

  The pipeline: a source sends 1 to 6 every 10 ms; a relay multiplies by 10; the sink records what
  it sees and, in its `tardy` handler, the intended tag. The second link has `after 5 ms`.
  The loop: a counter sends a request every 10 ms; a doubler answers at the same tag.

  @obligation:invariant.DecentralizedEqualsTwin
  Scenario: invariant DecentralizedEqualsTwin — fast mode gives the trace of the program without federates
    Given the federated pipeline with decentralized coordination
    When the federation runs in memory in fast mode with timeout 100 ms
    Then the federation trace equals the trace of the program without federates
    And every federate ends at the final tag of the program without federates

  @obligation:invariant.DecentralizedEqualsTwin
  Scenario: invariant DecentralizedEqualsTwin — links without after keep the tag
    Given the federated pipeline with decentralized coordination
    And the relay-to-sink link has no after delay
    When the federation runs in memory in fast mode with timeout 100 ms
    Then the federation trace equals the trace of the program without federates
    And every federate ends at the final tag of the program without federates

  @obligation:invariant.DecentralizedEqualsTwin
  Scenario: invariant DecentralizedEqualsTwin — real time gives the trace of fast mode and of the program without federates
    Given the federated pipeline with decentralized coordination
    When the federation runs in memory in real time with timeout 60 ms
    Then the federation trace equals the trace of the program without federates
    And every federate ends at the final tag of the program without federates

  @obligation:rule-success.LinkKeepsTheTag @obligation:rule-entity-creation.LinkKeepsTheTag.1
  Scenario: rule LinkKeepsTheTag — an after delay shifts the tag at the receiver
    Given the federated pipeline with decentralized coordination
    When the federation runs in memory in fast mode with timeout 100 ms
    Then the sink sees "5 ms: 10, 15 ms: 20, 25 ms: 30, 35 ms: 40, 45 ms: 50, 55 ms: 60"

  @obligation:invariant.Message.CodecRoundTrip
  Scenario: invariant CodecRoundTrip — for any value, the receiver reads what the sender wrote
    Then for any Int, Long, Double, Boolean, String or Unit value, the link codec decodes the encoded value to the value
    And for any list of Int values, a codec made with Codec.via through a String decodes the encoded list to the list

  @obligation:rule-success.UnknownInputAssumedAbsent @obligation:rule-success.TardyMessageDeliveredLate @obligation:invariant.TardyNotBeforeIntended
  Scenario: rule UnknownInputAssumedAbsent — maxwait 0 with 100 ms latency makes messages tardy (the CAL trade-off)
    Given the federated pipeline with decentralized coordination
    And the relay-to-sink link has no after delay
    And the sink federate has maxwait 0 ms
    And every link message takes 100 ms on the in-memory transport
    When the federation runs in memory in real time with timeout 300 ms
    Then some messages are tardy at the sink, each delivered one microstep after a tag of the sink, intended for microstep 0 of a multiple of 10 ms
    And the sink's reaction body never runs

  @obligation:rule-success.TardyMessageDeliveredLate @obligation:invariant.TardyNotBeforeIntended
  Scenario: rule TardyMessageDeliveredLate — tags compare whole: a message for (10 ms, 0) that comes while the receiver works at (10 ms, 1) is tardy and is delivered at (10 ms, 2)
    Given the federation BusyMicrosteps with decentralized coordination
    And its receiving federate has maxwait 0 ms
    And every link message takes 150 ms on the in-memory transport
    When the federation runs in memory in real time with timeout 400 ms
    Then federated port "main.sink.late" has the values "10 ms microstep 2: 7 intended 10 ms microstep 0"
    And federated port "main.sink.got" has no value

  @obligation:rule-success.TardyHandledOrPassedDown
  Scenario: rule TardyHandledOrPassedDown — an outer reaction with a tardy handler handles the message; the inner reaction it feeds runs its body (LF DistributedLoopedActionDecentralized)
    Given the federation OuterHandlesTardy with decentralized coordination
    And its receiving federate has maxwait 0 ms
    And every link message takes 50 ms on the in-memory transport
    When the federation runs in memory in real time with timeout 200 ms
    Then federated port "main.sink.late" has the values "10 ms microstep 1: 7 intended 10 ms microstep 0"
    And federated port "main.sink.receiver.got" has the values "10 ms microstep 1: 7"
    And federated port "main.sink.receiver.late" has no value

  @obligation:rule-success.TardyHandledOrPassedDown
  Scenario: rule TardyHandledOrPassedDown — an outer reaction without a tardy handler runs its body and passes the violation down: the inner reaction runs its tardy handler
    Given the federation OuterWithoutTardyHandler with decentralized coordination
    And its receiving federate has maxwait 0 ms
    And every link message takes 50 ms on the in-memory transport
    When the federation runs in memory in real time with timeout 200 ms
    Then federated port "main.sink.receiver.late" has the values "10 ms microstep 1: 7 passed down"
    And federated port "main.sink.receiver.got" has no value

  @obligation:rule-failure.TardyMessageDeliveredLate.1
  Scenario: rule TardyMessageDeliveredLate — maxwait 0 and no latency, but absent_after 50 ms: a message for the current tag that comes while its port is unknown is on time
    Given the federated pipeline with decentralized coordination
    And the relay-to-sink link has no after delay
    And the sink federate has maxwait 0 ms
    And the relay-to-sink link has absent_after 50 ms
    When the federation runs in memory in real time with timeout 60 ms
    Then no message is tardy at the sink
    And the sink's reaction body runs 6 times

  @obligation:rule-success.LinkKeepsTheTag
  Scenario Template: rule LinkKeepsTheTag — LF DistributedLoopedAction: ten values per time in superdense time cross the link with their microsteps (<mode>)
    Given the federation DistributedLoopedAction ported from LF, with decentralized coordination
    When the federation runs in memory in <mode> with timeout 100 ms
    Then federated port "main.receiver.got" has the values "0: 0, 0 microstep 1: 1, 0 microstep 2: 2, 0 microstep 3: 3, 0 microstep 4: 4, 0 microstep 5: 5, 0 microstep 6: 6, 0 microstep 7: 7, 0 microstep 8: 8, 0 microstep 9: 9, 40 ms: 0, 40 ms microstep 1: 1, 40 ms microstep 2: 2, 40 ms microstep 3: 3, 40 ms microstep 4: 4, 40 ms microstep 5: 5, 40 ms microstep 6: 6, 40 ms microstep 7: 7, 40 ms microstep 8: 8, 40 ms microstep 9: 9, 80 ms: 0, 80 ms microstep 1: 1, 80 ms microstep 2: 2, 80 ms microstep 3: 3, 80 ms microstep 4: 4, 80 ms microstep 5: 5, 80 ms microstep 6: 6, 80 ms microstep 7: 7, 80 ms microstep 8: 8, 80 ms microstep 9: 9"
    And the federation trace equals the trace of the program without federates
    And every federate ends at the final tag of the program without federates

    Examples:
      | mode      |
      | fast mode |
      | real time |

  @obligation:invariant.DecentralizedEqualsTwin
  Scenario: invariant DecentralizedEqualsTwin — LF DecentralizedMicrosteps: a zero-delay cycle through four federates takes one microstep per round and stops at (0, 5) (fast mode)
    Given the federation DecentralizedMicrosteps ported from LF, with decentralized coordination
    When the federation runs in memory in fast mode until it stops
    Then federated port "main.g.rounds" has the values "0: 1, 0 microstep 1: 2, 0 microstep 2: 3, 0 microstep 3: 4, 0 microstep 4: 5, 0 microstep 5: 6"
    And every federate ends at (0 ms, 5)
    And the federation trace equals the trace of the program without federates

  @obligation:invariant.DecentralizedEqualsTwin
  Scenario: invariant DecentralizedEqualsTwin — LF DecentralizedMicrosteps in real time: the rounds before the stop tag (0, 5) are the twin's; at the stop tag inputs may be absent (reactor-c waits 0 there; LF checks "at least 5"), and Gather may then see only some of them
    Given the federation DecentralizedMicrosteps ported from LF, with decentralized coordination
    When the federation runs in memory in real time until it stops
    Then federated port "main.g.rounds" has the values "0: 1, 0 microstep 1: 2, 0 microstep 2: 3, 0 microstep 3: 4, 0 microstep 4: 5" before the stop tag
    And every federate ends at (0 ms, 5)
    And the federation trace equals the trace of the program without federates, but at the stop tag inputs may be absent and Gather may report a missing input

  @obligation:rule-success.InputAbsentAtRequestedStopTag
  Scenario: rule InputAbsentAtRequestedStopTag — at the stop tag (1 us, 1) of a stop request the receiver does not wait: the value its sender sends there 50 ms late is lost, although maxwait is forever
    Given the federation SlowAtRequestedStop with decentralized coordination
    When the federation runs in memory in real time until it stops
    Then every federate ends at (1 us, 1)
    And federated port "main.receiver.got" has the values "0: 42, 0 microstep 1: 42, 1 us: 42"

  @obligation:rule-failure.InputAbsentAtRequestedStopTag.1
  Scenario: rule InputAbsentAtRequestedStopTag — fast mode keeps the wait at the stop tag: the value sent 50 ms late at (1 us, 1) comes on time
    Given the federation SlowAtRequestedStop with decentralized coordination
    When the federation runs in memory in fast mode until it stops
    Then every federate ends at (1 us, 1)
    And federated port "main.receiver.got" has the values "0: 42, 0 microstep 1: 42, 1 us: 42, 1 us microstep 1: 42"
    And the federation trace equals the trace of the program without federates

  @obligation:rule-failure.InputAbsentAtRequestedStopTag.2
  Scenario: rule InputAbsentAtRequestedStopTag — the stop tag of a timeout (microstep 0) keeps the wait: the value sent 50 ms late at the timeout 1 us comes on time
    Given the federation SlowAtTimeout with decentralized coordination
    When the federation runs in memory in real time with timeout 1 us
    Then every federate ends at (1 us, 0)
    And federated port "main.receiver.got" has the values "0: 42, 0 microstep 1: 42, 1 us: 42"
    And the federation trace equals the trace of the program without federates

  # Each message reaches the sink 150 ms after its tag's time: inside the tag (after 300 ms, so the
  # relay sends it at least 300 ms earlier) and 150 ms before the wait ends (300 ms). The check reads
  # the delivery times, so a message that a loaded machine delivers after the wait may be tardy; one
  # delivered before it may not. With 45 ms per hop and 60 ms the slack was 30 ms, and loaded runs
  # saw tardy messages (2026-12-07); with 225 ms per hop a cold JVM's relay lag still ate the 150 ms.
  # The start delay (as in 017 StpViolation) absorbs the rest of a cold start. The 600 ms timeout
  # keeps the sink running when the messages come (450 to 500 ms), also if it waited 0.
  @obligation:rule-success.TagStartsAfterMaxwait @obligation:rule-failure.UnknownInputAssumedAbsent.3
  Scenario: rule TagStartsAfterMaxwait, UnknownInputAssumedAbsent — maxwait 0 starts each tag at once; absent_after 300 ms on a link with after 300 ms still waits 300 ms inside the tag (no subtraction of the delay)
    Given the federated pipeline with decentralized coordination
    And the relay-to-sink link has after 300 ms
    And the relay-to-sink link has absent_after 300 ms
    And the sink federate has maxwait 0 ms
    And every link message reaches its receiver 150 ms after its tag's time
    When the federation runs in memory in real time with timeout 600 ms and start delay 100 ms
    Then every message that reaches the sink before its tag's time plus 300 ms is on time, and at least one of them comes after its tag's time

  @obligation:rule-failure.UnknownInputAssumedAbsent.1 @obligation:rule-failure.TagStartsAfterMaxwait.1
  Scenario: rule UnknownInputAssumedAbsent, TagStartsAfterMaxwait — fast mode ignores maxwait: no message is tardy
    Given the federated pipeline with decentralized coordination
    And the relay-to-sink link has no after delay
    And the sink federate has maxwait 0 ms
    And every link message takes 15 ms on the in-memory transport
    When the federation runs in memory in fast mode with timeout 100 ms
    Then no message is tardy at the sink
    And the federation trace equals the trace of the program without federates

  @obligation:rule-failure.UnknownInputAssumedAbsent.2 @obligation:rule-failure.TagStartsAfterMaxwait.2
  Scenario: rule UnknownInputAssumedAbsent, TagStartsAfterMaxwait — maxwait forever (the default) waits for late messages
    Given the federated pipeline with decentralized coordination
    And the relay-to-sink link has no after delay
    And every link message takes 15 ms on the in-memory transport
    When the federation runs in memory in real time with timeout 60 ms
    Then no message is tardy at the sink
    And the federation trace equals the trace of the program without federates

  @obligation:rule-failure.UnknownInputAssumedAbsent.3 @obligation:rule-failure.TagStartsAfterMaxwait.3
  Scenario: rule UnknownInputAssumedAbsent, TagStartsAfterMaxwait — a maxwait above the latency gives no tardy message
    Given the federated pipeline with decentralized coordination
    And the relay-to-sink link has no after delay
    And the sink federate has maxwait 200 ms
    And every link message takes 10 ms on the in-memory transport
    When the federation runs in memory in real time with timeout 60 ms
    Then no message is tardy at the sink
    And the sink's reaction body runs 6 times

  @obligation:rule-failure.UnknownInputAssumedAbsent.3
  Scenario: rule UnknownInputAssumedAbsent — maxwait 0 with absent_after forever keeps a zero-delay loop exact
    Given the federated loop with decentralized coordination
    And the counter federate has maxwait 0 ms
    And the response link has absent_after forever
    And every link message takes 5 ms on the in-memory transport
    When the federation runs in memory in real time with timeout 60 ms
    Then the federation trace equals the trace of the program without federates

  @obligation:rule-success.UnknownInputAssumedAbsent
  Scenario: rule UnknownInputAssumedAbsent — maxwait 0 with absent_after 0 makes loop responses tardy
    Given the federated loop with decentralized coordination
    And the counter federate has maxwait 0 ms
    And every link message takes 50 ms on the in-memory transport
    When the federation runs in memory in real time with timeout 300 ms
    Then some responses are tardy at the counter

  # The value is sent at 20 ms and tagged at its arrival, which must come before the timeout. LF's
  # timeout of 1 s (the next value would be at 1020 ms) lets the sender lag 970 ms; with 100 ms
  # (70 ms of slack) a loaded machine lost the value (2026-12-07).
  @obligation:rule-success.PhysicalLinkTagsAtArrival @obligation:rule-failure.LinkKeepsTheTag.1
  Scenario Template: rule PhysicalLinkTagsAtArrival, LinkKeepsTheTag — LF DistributedCountPhysical: the receiver tags the value with its physical clock at arrival (<coordination>)
    Given the federation DistributedCountPhysical ported from LF, with <coordination> coordination
    And every link message takes 10 ms on the in-memory transport
    When the federation runs in memory in real time with timeout 1 s
    Then federated port "main.p.got" has, at any tags, the values "0"
    And federated port "main.p.got" has each value at a time after 30 ms

    Examples:
      | coordination  |
      | decentralized |
      | centralized   |

  @obligation:rule-success.PhysicalLinkTagsAtArrival @obligation:rule-success.PhysicalLinkNeverBlocks
  Scenario Template: rule PhysicalLinkTagsAtArrival — LF DistributedCountPhysicalAfterDelay: `~> after 40 ms` adds the delay to the arrival time; the receiver waits for it and stops on receipt (<coordination>)
    Given the federation DistributedCountPhysicalAfterDelay ported from LF, with <coordination> coordination
    When the federation runs in memory in real time until it stops
    Then federated port "main.p.got" has, at any tags, the values "1"
    And federated port "main.p.got" has each value at a time after 60 ms
    And the federate with port "main.p.got" ends one microstep after its last value there

    Examples:
      | coordination  |
      | decentralized |
      | centralized   |

  @obligation:rule-success.PhysicalLinkNeverBlocks
  Scenario Template: rule PhysicalLinkNeverBlocks — LF PingPongDistributedPhysical: ten round trips over two physical links, then both stop (<coordination>)
    Given the federation PingPongDistributedPhysical ported from LF, with <coordination> coordination
    And every link message takes 2 ms on the in-memory transport
    When the federation runs in memory in real time until it stops
    Then federated port "main.pong.got" has, at any tags, the values "10, 9, 8, 7, 6, 5, 4, 3, 2, 1"
    And the federation stops without a timeout, every federate at one tag

    Examples:
      | coordination  |
      | decentralized |
      | centralized   |

  @obligation:rule-success.FederateKeepsAlive
  Scenario Template: rule FederateKeepsAlive — a federate with an empty queue waits: a value from a physical action 50 ms after the start reaches the receiver, without keepalive in the run configuration (<coordination>)
    Given the federation LateSender with <coordination> coordination
    When the federation runs in memory in real time until it stops
    Then federated port "main.sink.got" has, at any tags, the values "7"
    And the federate with port "main.sink.got" ends one microstep after its last value there
    And the federation stops without a timeout, every federate at one tag

    Examples:
      | coordination  |
      | decentralized |
      | centralized   |

  @obligation:rule-success.PhysicalLinkNeverBlocks
  Scenario: rule PhysicalLinkNeverBlocks — LF DecentralizedP2PUnbalancedTimeoutPhysical: a 10 us clock over a physical link; the receiver gets a prefix of the values in order
    Given the federation DecentralizedP2PUnbalancedTimeoutPhysical ported from LF, with decentralized coordination
    When the federation runs in memory in real time with timeout 1 ms
    Then federated port "main.d.got" has the values 1, 2, 3 and so on, without gaps

  @obligation:rule-failure.PhysicalLinkTagsAtArrival.1 @obligation:rule-failure.PhysicalLinkNeverBlocks.1
  Scenario Template: rule PhysicalLinkTagsAtArrival, PhysicalLinkNeverBlocks — LF DistributedLoopedPhysicalAction: a logical link keeps the sender's physical-action tags; every value comes, in order (<coordination>)
    Given the federation DistributedLoopedPhysicalAction ported from LF, with <coordination> coordination
    And every link message takes 5 ms on the in-memory transport
    When the federation runs in memory in real time with timeout 100 ms
    Then federated port "main.receiver.summary" has the values "100 ms: 2 breaks 20 messages"
    And federated port "main.receiver.got" has the values of federated port "main.sender.log", at the same tags

    Examples:
      | coordination  |
      | decentralized |
      | centralized   |

  @obligation:rule-success.UnknownInputAssumedAbsent @obligation:rule-success.TardyMessageDeliveredLate @obligation:rule-success.TardyHandledOrPassedDown
  Scenario: rule UnknownInputAssumedAbsent — LF DecentralizedP2PSTPViolation: with maxwait 0 every reply of a slow peer is tardy, delivered one microstep after the platform's tag; the tardy handler sees the sequence in order
    Given the federation DecentralizedP2PSTPViolation ported from LF, with decentralized coordination
    When the federation runs in memory in real time with timeout 550 ms
    Then federated port "main.a.late" has the values "100 ms microstep 1: 0 intended 100 ms microstep 0, 200 ms microstep 1: 1 intended 200 ms microstep 0, 300 ms microstep 1: 2 intended 300 ms microstep 0, 400 ms microstep 1: 3 intended 400 ms microstep 0, 500 ms microstep 1: 4 intended 500 ms microstep 0"
    And federated port "main.a.got" has no value

  # LF DecentralizedLagging.lf: `@maxwait(0)` is "needed to react to the logical action despite
  # unknown inputs". Real time only: fast mode treats maxwait as forever (see the deviations), and
  # then the zero-delay cycle g <-> pi has no null message past g's tag; upstream has no fast mode.
  @obligation:rule-success.TagStartsAfterMaxwait
  Scenario: rule TagStartsAfterMaxwait — LF DecentralizedLagging: Gather with maxwait 0 starts each round of a zero-delay cycle with its inputs unknown; absent_after forever makes no message tardy
    Given the federation DecentralizedLagging ported from LF, with decentralized coordination
    When the federation runs in memory in real time with timeout 40 ns
    Then federated port "main.g.rounds" has the values "0: 1, 10 ns: 2, 20 ns: 3, 30 ns: 4, 40 ns: 5"
    And the federation trace equals the trace of the program without federates
    And every federate ends at the final tag of the program without federates

  @obligation:invariant.DecentralizedEqualsTwin
  Scenario Template: invariant DecentralizedEqualsTwin — LF DistributedLoopedActionDecentralized: an outer reaction with a tardy handler and an inner one get every value on time (<mode>)
    Given the federation DistributedLoopedActionDecentralized ported from LF, with decentralized coordination
    When the federation runs in memory in <mode> with timeout 100 ms
    Then federated port "main.stpReceiver.receiver.got" has the values "0: 0, 0 microstep 1: 1, 0 microstep 2: 2, 0 microstep 3: 3, 0 microstep 4: 4, 0 microstep 5: 5, 0 microstep 6: 6, 0 microstep 7: 7, 0 microstep 8: 8, 0 microstep 9: 9, 40 ms: 0, 40 ms microstep 1: 1, 40 ms microstep 2: 2, 40 ms microstep 3: 3, 40 ms microstep 4: 4, 40 ms microstep 5: 5, 40 ms microstep 6: 6, 40 ms microstep 7: 7, 40 ms microstep 8: 8, 40 ms microstep 9: 9, 80 ms: 0, 80 ms microstep 1: 1, 80 ms microstep 2: 2, 80 ms microstep 3: 3, 80 ms microstep 4: 4, 80 ms microstep 5: 5, 80 ms microstep 6: 6, 80 ms microstep 7: 7, 80 ms microstep 8: 8, 80 ms microstep 9: 9"
    And federated port "main.stpReceiver.late" has no value
    And federated port "main.stpReceiver.receiver.late" has no value
    And the federation trace equals the trace of the program without federates

    Examples:
      | mode      |
      | fast mode |
      | real time |

  @obligation:invariant.DecentralizedEqualsTwin
  Scenario: invariant DecentralizedEqualsTwin — LF MultipleSTP: one output linked to two inputs, each with absent_after 20 ms and a tardy handler
    Given the federation MultipleSTP ported from LF, with decentralized coordination
    When the federation runs in memory in real time with timeout 100 ms
    Then federated port "main.p.gotX" has the values "0: 42"
    And federated port "main.p.gotZ" has the values "0: 42"
    And federated port "main.p.late" has no value

  @obligation:rule-failure.TagStartsAfterMaxwait.2
  Scenario: rule TagStartsAfterMaxwait — LF DisconnectedInput, decentralized, maxwait forever: federate a waits at 25 ms for its input from b, which has no reaction, and b waits for a; the federation blocks, as reactor-c (every connection has a network input action)
    Given the federation DisconnectedInput ported from LF, with decentralized coordination
    And every frame sent is recorded with the sender's clock
    When the federation runs in memory in real time with timeout 100 ms and still runs after 300 ms
    Then federate 0 sends link messages only at (0 ms, 0)
    And federate 1 sends link messages only at (0 ms, 0)

  @obligation:rule-success.TagStartsAfterMaxwait
  Scenario: rule TagStartsAfterMaxwait — LF DisconnectedInput, decentralized, with maxwait 10 ms on federate a: a starts each tag 10 ms late without its input, and the run reaches the timeout with the twin's trace
    Given the federation DisconnectedInput ported from LF, with decentralized coordination
    And its receiving federate has maxwait 10 ms
    When the federation runs in memory in real time with timeout 100 ms
    Then federated port "main.b.got" has the values "0: 42, 25 ms: 42, 50 ms: 42, 75 ms: 42, 100 ms: 42"
    And every federate ends at (100 ms, 0)
    And the federation trace equals the trace of the program without federates

  @obligation:rule-failure.TagStartsAfterMaxwait.3
  Scenario: rule TagStartsAfterMaxwait — LF STPParameter: a receiver with maxwait 50 ms and its own timer gets every count on time
    Given the federation STPParameter ported from LF, with decentralized coordination
    When the federation runs in memory in real time with timeout 50 ms
    Then federated port "main.p.got" has the values "0: 1, 10 ms: 2, 20 ms: 3, 30 ms: 4, 40 ms: 5, 50 ms: 6"

  @obligation:rule-success.PlainConnectionBetweenFederatesRejected
  Scenario: rule PlainConnectionBetweenFederatesRejected — a plain connection between federates is an assembly error
    Given a federation with a plain connection between two federates
    When the federation is assembled
    Then the assembly fails with a message containing "use `link`"

  @obligation:rule-failure.PlainConnectionBetweenFederatesRejected.1
  Scenario: rule PlainConnectionBetweenFederatesRejected — federates joined by links assemble
    Given the federated pipeline with decentralized coordination
    When the federation is assembled
    Then the assembly has the federates "src, relay, sink"

  @obligation:rule-success.PlainRunOfFederationRejected
  Scenario: rule PlainRunOfFederationRejected — a federation runs only through the federated runners
    Given the federated pipeline with decentralized coordination
    When the federation runs as a plain program in fast mode with timeout 100 ms
    Then the plain run is rejected

  @obligation:rule-failure.PlainRunOfFederationRejected.1
  Scenario: rule PlainRunOfFederationRejected — the program without federates runs as a plain program
    Given the federated pipeline with decentralized coordination
    When the pipeline without federates runs as a plain program in fast mode with timeout 100 ms
    Then the plain run succeeds

  @obligation:rule-success.ProcessRoleFromFlags
  Scenario: rule ProcessRoleFromFlags — the flags choose what one process runs; the other flags stay
    Then the flags "-f" give the process role "all" and leave the flags "-f"
    And the flags "--rti -k" give the process role "rti" and leave the flags "-k"
    And the flags "-f --federate sink --trace" give the process role "federate sink" and leave the flags "-f --trace"
    And the flags "--federate 0" give the process role "federate 0" and leave the flags ""

  @obligation:rule-failure.ProcessRoleFromFlags.1
  Scenario: rule ProcessRoleFromFlags — --rti and --federate together are rejected
    Then the flags "--rti --federate 0" are rejected with a message containing "at most one"

  @obligation:rule-failure.ProcessRoleFromFlags.2
  Scenario: rule ProcessRoleFromFlags — --federate needs a value
    Then the flags "--federate" are rejected with a message containing "needs an index or a name"

  @obligation:rule-success.FederateSelected
  Scenario: rule FederateSelected — a federate is selected by index or by instance name
    Given the federated pipeline with decentralized coordination
    Then selecting federate "2" gives index 2
    And selecting federate "relay" gives index 1

  @obligation:rule-failure.FederateSelected.1
  Scenario: rule FederateSelected — an unknown federate is an error that lists the federates
    Given the federated pipeline with decentralized coordination
    Then selecting federate "nope" fails with a message containing "src, relay, sink"

  @obligation:invariant.DecentralizedEqualsTwin
  Scenario Template: invariant DecentralizedEqualsTwin — federation and deadline priority: in the receiving federate a reaction with a deadline at level 1 runs before an independent one at level 0, and first waits for the link it reads (<mode>, 20 ms per link message)
    Given the federation DeadlinePriorityFederation with decentralized coordination
    And every link message takes 20 ms on the in-memory transport
    When the federation runs in memory in <mode> with timeout 300 ms
    Then federated reaction "main.r.b.r" runs before "main.r.a.r" at the tags "0, 100 ms, 200 ms, 300 ms"
    And federated port "main.r.b.got" has the values "0: 1, 100 ms: 2, 200 ms: 3, 300 ms: 4"
    And the federation trace equals the trace of the program without federates

    Examples:
      | mode      |
      | fast mode |
      | real time |

  @obligation:rule-success.HorizonOnDemand
  # No timeout: the idle sender never ends on its own, so a receiver without fresh horizons blocks
  # at its 10 ms tick for good. The run ends only through the receiver's stop request at 100 ms, so
  # the check does not depend on how far the loaded machine lags physical time.
  Scenario: rule HorizonOnDemand — a receiver with a 10 ms timer waits on a link from an idle federate with a physical action that never ends on its own; it pulls the horizon, runs every tick and stops the federation at its 100 ms tick
    Given the federation IdlePhysicalSender with decentralized coordination
    And every frame sent is recorded with the sender's clock
    When the federation runs in memory in real time until it stops
    Then federated port "main.s.ticks" has, at any tags, the values "0, 10, 20, 30, 40, 50, 60, 70, 80, 90, 100"
    And the federation stops without a timeout, every federate at one tag
    And federate 0 gets a pull

  @obligation:rule-success.HorizonOnDemand
  Scenario: rule HorizonOnDemand — a receiver that waits only at the timeout tag pulls only there, so the idle federate with a physical action sends few horizons (a 5 ms heartbeat sent 24)
    Given the federation IdlePhysicalSenderQuietReceiver with decentralized coordination
    And every frame sent is recorded with the sender's clock
    When the federation runs in memory in real time with timeout 100 ms
    Then federate 0 gets at most 4 pulls
    And federate 0 sends at most 10 horizons and 10 NETs

  @obligation:rule-failure.HorizonOnDemand.1
  Scenario: rule HorizonOnDemand — fast mode reads no clock: the receiver of the idle federate with a physical action never pulls
    Given the federation IdlePhysicalSender with decentralized coordination
    And every frame sent is recorded with the sender's clock
    When the federation runs in memory in fast mode with timeout 100 ms
    Then federated port "main.s.ticks" has, at any tags, the values "0, 10, 20, 30, 40, 50, 60, 70, 80, 90, 100"
    And no federate gets a pull

  @obligation:rule-failure.HorizonOnDemand.2
  Scenario: rule HorizonOnDemand — no physical path upstream: the relay and the sink of the pipeline wait on their links but never pull
    Given the federated pipeline with decentralized coordination
    And every frame sent is recorded with the sender's clock
    When the federation runs in memory in real time with timeout 100 ms
    Then no federate gets a pull

  @obligation:rule-success.FederateDrivenFromOutside
  Scenario Template: rule FederateDrivenFromOutside — the outside feeds one federate, its peer gets the values, then the outside stops the federation (<coordination>)
    When the outside schedules payloads 1 and 2 in the sensor federate with <coordination> coordination, then stops the receiver
    Then the receiver gets 1, then 2

    Examples:
      | coordination  |
      | decentralized |
      | centralized   |

  @obligation:rule-failure.FederateDrivenFromOutside.1
  Scenario: rule FederateDrivenFromOutside — an action of another federate is rejected
    When the outside schedules an action of the receiver in the sensor federate
    Then the run fails with a message containing "another federate"

  @obligation:rule-success.ReleasedFederateFails
  Scenario: rule ReleasedFederateFails — a federate that waits for the start time can be released
    When a federate is released while it waits for the start time
    Then the RTI gets Failed from it
    And its end is reported as cancelled

  @obligation:rule-success.ReleasedFederateFails
  Scenario: rule ReleasedFederateFails — a federate that runs reports failure on release
    When a federate is released while it runs
    Then the RTI gets Failed from it
    And its end is reported as cancelled

  @obligation:rule-failure.ReleasedFederateFails.1
  Scenario: rule ReleasedFederateFails — a federate that has ended keeps its result
    When a federate is released after it has ended
    Then the RTI gets Done from it, not Failed
    And its end is reported with its result
