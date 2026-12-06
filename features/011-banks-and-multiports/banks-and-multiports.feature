Feature: Banks and multiports
  A bank is several instances of one reactor, each with its bank index. A multiport is a port
  with several channels. A connection flattens both sides into lists of channels and pairs them.
  Spec: specs/011-banks-and-multiports.allium. Document: docs/features/011-banks-and-multiports.md.

  @obligation:invariant.BankHasWidthMembers @obligation:invariant.BankIndexInRange
  Scenario: invariant BankIndexInRange — a bank of width 3 has members with the indexes 0, 1 and 2
    Given a bank of 3 sources, each writing its bank index, connected to a multiport of width 3
    When the program runs in fast mode with timeout 10 ms
    Then the bank has 3 members with the bank indexes "0, 1, 2"

  @obligation:rule-success.ConnectionPairsChannels @obligation:rule-failure.WidthMismatchWarns.2
  @obligation:rule-failure.BroadcastRepeatsLeft.1
  Scenario: rule ConnectionPairsChannels — a bank connects to a multiport channel by channel
    Given a bank of 4 sources, each writing its bank index, connected to a multiport of width 4
    When the program runs in fast mode with timeout 10 ms
    Then the multiport receives "0, 1, 2, 3"
    And the connection gives no width warning

  @obligation:invariant.BankMajorOrder
  Scenario: invariant BankMajorOrder — the channels of a bank port are listed member by member
    Given a bank of 2 sources with output multiports of width 2, connected to a multiport of width 4
    When the program runs in fast mode with timeout 10 ms
    Then the multiport receives "0, 1, 10, 11"

  @obligation:invariant.InterleavedOrder
  Scenario: invariant InterleavedOrder — interleaved builds a full mesh: the channel is the peer
    Given a bank of 2 nodes connected to themselves with interleaved
    When the program runs in fast mode with timeout 10 ms
    Then bank node 0 receives "0, 10"
    And bank node 1 receives "1, 11"

  Scenario: invariant InterleavedOrder — a mesh of three nodes
    Given a bank of 3 nodes connected to themselves with interleaved
    When the program runs in fast mode with timeout 10 ms
    Then bank node 0 receives "0, 10, 20"
    And bank node 1 receives "1, 11, 21"
    And bank node 2 receives "2, 12, 22"

  @obligation:rule-failure.ConnectionPairsChannels.2 @obligation:rule-success.WidthMismatchWarns
  Scenario: rule WidthMismatchWarns — a narrower right side gives a warning and leaves channels unconnected
    Given a bank of 3 sources, each writing its bank index, connected to a multiport of width 2
    When the program runs in fast mode with timeout 10 ms
    Then the connection gives a width warning
    And the multiport receives "0, 1"

  Scenario: rule WidthMismatchWarns — a wider right side gives a warning and leaves channels absent
    Given a bank of 2 sources, each writing its bank index, connected to a multiport of width 3
    When the program runs in fast mode with timeout 10 ms
    Then the connection gives a width warning
    And the multiport receives "0, 1, -"

  @obligation:rule-success.BroadcastRepeatsLeft @obligation:rule-failure.ConnectionPairsChannels.1
  @obligation:rule-failure.WidthMismatchWarns.1
  Scenario: rule BroadcastRepeatsLeft — broadcast repeats one source on every channel
    Given one source writing 7 broadcast to a multiport of width 3
    When the program runs in fast mode with timeout 10 ms
    Then the multiport receives "7, 7, 7"
    And the connection gives no width warning

  Scenario: rule BroadcastRepeatsLeft — broadcast repeats a bank in order
    Given a bank of 2 sources, each writing its bank index, broadcast to a multiport of width 4
    When the program runs in fast mode with timeout 10 ms
    Then the multiport receives "0, 1, 0, 1"

  @obligation:rule-failure.BroadcastRepeatsLeft.2
  Scenario: rule BroadcastRepeatsLeft — the right width must be a multiple of the left width
    Given a bank of 2 sources, each writing its bank index, broadcast to a multiport of width 3
    When the program runs in fast mode with timeout 10 ms
    Then the bank program is rejected with an error containing "right width 3 is not a multiple of left width 2"

  @obligation:rule-success.MultiportTriggersReaction @obligation:projection.Multiport.present_channels
  @obligation:derived.Multiport.is_present
  Scenario: rule MultiportTriggersReaction — one present channel triggers the reaction; the others are absent
    Given one source that writes the channels "1" of an output multiport of width 3, connected to a multiport of width 3
    When the program runs in fast mode with timeout 10 ms
    Then the multiport receives "-, 1, -"
    And the multiport sees the present channels "1"

  @obligation:rule-failure.MultiportTriggersReaction.1
  Scenario: rule MultiportTriggersReaction — without a present channel the reaction does not run
    Given one source that writes the channels "none" of an output multiport of width 3, connected to a multiport of width 3
    When the program runs in fast mode with timeout 10 ms
    Then the multiport reaction never runs

  @obligation:invariant.MemberRunsLikeAlone
  Scenario: invariant MemberRunsLikeAlone — for any network, each bank member runs like the network alone
    Then for any network, each member of a bank of 1 to 3 copies runs exactly like the network alone
