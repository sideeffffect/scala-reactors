Feature: Federation and decentralized coordination
  A federation runs each top-level instance (a federate) as its own program. Values cross between
  federates only through links, which keep the tag (plus `after`). In decentralized coordination a
  federate waits for its inputs up to its `maxwait`; a message that comes later is tardy.
  Spec: specs/016-federation-decentralized.allium. Document: docs/features/016-federation-decentralized.md.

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
    Then some messages are tardy at the sink, each handled one microstep or more after its intended tag
    And the sink's reaction body never runs

  @obligation:rule-failure.UnknownInputAssumedAbsent.1
  Scenario: rule UnknownInputAssumedAbsent — fast mode ignores maxwait: no message is tardy
    Given the federated pipeline with decentralized coordination
    And the relay-to-sink link has no after delay
    And the sink federate has maxwait 0 ms
    And every link message takes 15 ms on the in-memory transport
    When the federation runs in memory in fast mode with timeout 100 ms
    Then no message is tardy at the sink
    And the federation trace equals the trace of the program without federates

  @obligation:rule-failure.UnknownInputAssumedAbsent.2
  Scenario: rule UnknownInputAssumedAbsent — maxwait forever (the default) waits for late messages
    Given the federated pipeline with decentralized coordination
    And the relay-to-sink link has no after delay
    And every link message takes 15 ms on the in-memory transport
    When the federation runs in memory in real time with timeout 60 ms
    Then no message is tardy at the sink
    And the federation trace equals the trace of the program without federates

  @obligation:rule-failure.UnknownInputAssumedAbsent.3 @obligation:rule-failure.TardyMessageDeliveredLate.1
  Scenario: rule UnknownInputAssumedAbsent — a maxwait above the latency gives no tardy message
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
