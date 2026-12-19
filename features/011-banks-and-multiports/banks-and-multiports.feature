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
  Scenario: rule ConnectionPairsChannels, WidthMismatchWarns — a bank connects to a multiport channel by channel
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

  @obligation:invariant.InterleavedOrder
  Scenario: invariant InterleavedOrder — a mesh of three nodes
    Given a bank of 3 nodes connected to themselves with interleaved
    When the program runs in fast mode with timeout 10 ms
    Then bank node 0 receives "0, 10, 20"
    And bank node 1 receives "1, 11, 21"
    And bank node 2 receives "2, 12, 22"

  @obligation:rule-failure.ConnectionPairsChannels.2 @obligation:rule-success.WidthMismatchWarns
  Scenario: rule WidthMismatchWarns, ConnectionPairsChannels — a narrower right side gives a warning and leaves channels unconnected
    Given a bank of 3 sources, each writing its bank index, connected to a multiport of width 2, allowing "width-mismatch"
    When the program runs in fast mode with timeout 10 ms
    Then the connection gives a width warning
    And the multiport receives "0, 1"

  @obligation:rule-success.WidthMismatchWarns @obligation:rule-failure.BroadcastRepeatsLeft.1
  Scenario: rule WidthMismatchWarns, BroadcastRepeatsLeft — a wider right side gives a warning and leaves channels absent, not repeated
    Given a bank of 2 sources, each writing its bank index, connected to a multiport of width 3, allowing "width-mismatch"
    When the program runs in fast mode with timeout 10 ms
    Then the connection gives a width warning
    And the multiport receives "0, 1, -"

  @obligation:rule-success.BroadcastRepeatsLeft @obligation:rule-failure.ConnectionPairsChannels.1
  @obligation:rule-failure.WidthMismatchWarns.1
  Scenario: rule BroadcastRepeatsLeft, ConnectionPairsChannels, WidthMismatchWarns — broadcast repeats one source on every channel
    Given one source writing 7 broadcast to a multiport of width 3
    When the program runs in fast mode with timeout 10 ms
    Then the multiport receives "7, 7, 7"
    And the connection gives no width warning

  @obligation:rule-success.BroadcastRepeatsLeft
  Scenario: rule BroadcastRepeatsLeft — broadcast repeats a bank in order
    Given a bank of 2 sources, each writing its bank index, broadcast to a multiport of width 4
    When the program runs in fast mode with timeout 10 ms
    Then the multiport receives "0, 1, 0, 1"

  @obligation:rule-success.BroadcastWidthWarns
  Scenario: rule BroadcastWidthWarns — a right width that is not a multiple of the left width warns; the last repetition is partial (as lfc)
    Given a bank of 2 sources, each writing its bank index, broadcast to a multiport of width 3, allowing "width-not-multiple"
    When the program runs in fast mode with timeout 10 ms
    Then the connection gives the warning "right width 3 is not a multiple of left width 2"
    And the multiport receives "0, 1, 0"

  @obligation:rule-failure.BroadcastWidthWarns.2
  Scenario: rule BroadcastWidthWarns — a broadcast whose right width is a multiple of the left width does not warn
    Given a bank of 2 sources, each writing its bank index, broadcast to a multiport of width 4
    When the program runs in fast mode with timeout 10 ms
    Then the connection gives no width warning
    And the multiport receives "0, 1, 0, 1"

  @obligation:rule-failure.BroadcastWidthWarns.1
  Scenario: rule BroadcastWidthWarns — a plain connection to a wider side does not repeat its left side
    Given a bank of 2 sources, each writing its bank index, connected to a multiport of width 4, allowing "width-mismatch"
    When the program runs in fast mode with timeout 10 ms
    Then the connection gives the warning "left width 2 != right width 4"
    And the multiport receives "0, 1, -, -"

  @obligation:rule-failure.WidthMismatchWarns.3
  Scenario: rule WidthMismatchWarns — a width mismatch that the connection does not allow fails assembly
    Given a bank of 3 sources, each writing its bank index, connected to a multiport of width 2
    Then assembly fails with the warning "warning[width-mismatch]: connection in main: left width 3 != right width 2"

  @obligation:rule-failure.BroadcastWidthWarns.3
  Scenario: rule BroadcastWidthWarns — a broadcast width that is not a multiple and is not allowed fails assembly
    Given a bank of 2 sources, each writing its bank index, broadcast to a multiport of width 3
    Then assembly fails with the warning "warning[width-not-multiple]: "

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

  # Ported from LF test/C/src/multiport/MultiportFromHierarchy.lf: the source is two levels down.
  @obligation:invariant.ChannelPathsCompose
  Scenario: invariant ChannelPathsCompose — a multiport passes up two levels of hierarchy (MultiportFromHierarchy)
    Given the LF test program "MultiportFromHierarchy"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port       | values                                                                                                                                  |
      | main.b.got | 6 @ 0 ms; 22 @ 200 ms; 38 @ 400 ms; 54 @ 600 ms; 70 @ 800 ms; 86 @ 1000 ms; 102 @ 1200 ms; 118 @ 1400 ms; 134 @ 1600 ms; 150 @ 1800 ms; 166 @ 2000 ms |

  # Ported from LF test/C/src/multiport/InterleavedHierarchy.lf.
  @obligation:invariant.InterleavedOrder
  Scenario: invariant InterleavedOrder — a bank of multiports into interleaved inputs of another bank (InterleavedHierarchy)
    Given the LF test program "InterleavedHierarchy"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port          | values                                             |
      | main.b[0].got | 0, 0, 0 @ 0 ms; 2, 2, 2 @ 10 ms; 4, 4, 4 @ 20 ms   |
      | main.b[1].got | 1, 1, 1 @ 0 ms; 3, 3, 3 @ 10 ms; 5, 5, 5 @ 20 ms   |

  # Ported from LF test/C/src/multiport/NestedInterleavedBanks.lf.
  @obligation:invariant.InterleavedOrder @obligation:invariant.ChannelPathsCompose
  Scenario: invariant InterleavedOrder — interleaved inside a bank, read through a bank port one level up (NestedInterleavedBanks)
    Given the LF test program "NestedInterleavedBanks"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port       | values                         |
      | main.c.got | 1, 3, 2, 4, 5, 7, 6, 8 @ 0 ms  |

  # Ported from LF test/C/src/multiport/NestedBanks.lf: (a.x)+ -> c.z, d.u, e.t.
  @obligation:invariant.ConcatenatedOrder @obligation:invariant.BankMajorOrder @obligation:invariant.ChannelPathsCompose
  Scenario: invariant ConcatenatedOrder — banks inside banks, a broadcast to a list of ports (NestedBanks)
    Given the LF test program "NestedBanks"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port            | values                          |
      | main.c[0].f.got | 0 @ 0 ms                        |
      | main.c[0].g.got | 1 @ 0 ms                        |
      | main.c[1].f.got | 2 @ 0 ms                        |
      | main.c[1].g.got | 3 @ 0 ms                        |
      | main.c[2].f.got | 4 @ 0 ms                        |
      | main.c[2].g.got | 5 @ 0 ms                        |
      | main.d.got      | 6, 7 @ 0 ms                     |
      | main.e.got      | 0, 1, 2, 3, 4, 5, 6, 7 @ 0 ms   |

  # Ported from LF test/C/src/multiport/MultiportToMultiport2.lf: a1.out, a2.out -> b.in.
  @obligation:invariant.ConcatenatedOrder
  Scenario: invariant ConcatenatedOrder — two multiports on the left side fill one multiport in order (MultiportToMultiport2)
    Given the LF test program "MultiportToMultiport2"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port       | values                |
      | main.b.got | 0, 1, 2, 0, 1 @ 0 ms  |

  # Ported from LF test/C/src/multiport/BroadcastAfter.lf.
  @obligation:invariant.EveryChannelDelayed @obligation:rule-success.BroadcastRepeatsLeft
  Scenario: invariant EveryChannelDelayed — a broadcast with after delays every member (BroadcastAfter)
    Given the LF test program "BroadcastAfter"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port             | values          |
      | main.b[0..3].got | 42 @ 1000 ms    |

  # Ported from LF test/C/src/multiport/MultiportToBankAfter.lf.
  @obligation:invariant.EveryChannelDelayed
  Scenario: invariant EveryChannelDelayed — a multiport to a bank with after (MultiportToBankAfter)
    Given the LF test program "MultiportToBankAfter"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port          | values       |
      | main.b[0].got | 0 @ 1000 ms  |
      | main.b[1].got | 1 @ 1000 ms  |
      | main.b[2].got | 2 @ 1000 ms  |

  # Ported from LF test/C/src/multiport/BankIndexInitializer.lf.
  @obligation:invariant.BankIndexInInitializers
  Scenario: invariant BankIndexInInitializers — a parameter initializer uses the bank index (BankIndexInitializer)
    Given the LF test program "BankIndexInitializer"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port          | values               |
      | main.sink.got | 4, 3, 2, 1 @ 0 ms    |

  # Ported from LF test/C/src/multiport/DualBanks.lf.
  @obligation:rule-success.ReactionWritesBankInputs
  Scenario: rule ReactionWritesBankInputs — one reaction writes the inputs of two banks (DualBanks)
    Given the LF test program "DualBanks"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port               | values           |
      | main.hellos[0].got | Hello 0 @ 0 ms   |
      | main.hellos[1].got | Hello 1 @ 0 ms   |
      | main.hellos[2].got | Hello 2 @ 0 ms   |
      | main.worlds[0].got | World 0 @ 0 ms   |
      | main.worlds[1].got | World 1 @ 0 ms   |
      | main.worlds[2].got | World 2 @ 0 ms   |

  # Ported from LF test/C/src/multiport/ReactionToContainedBank.lf, ReactionToContainedBank2.lf, ReactionToContainedBankMultiport.lf.
  @obligation:rule-success.ReactionWritesBankInputs
  Scenario Outline: rule ReactionWritesBankInputs — a reaction writes the inputs of a contained bank every 100 ms (<program>)
    Given the LF test program "<program>"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port   | values   |
      | <port> | <values> |

    Examples:
      | program                          | port                      | values                                                                                                                                    |
      | ReactionToContainedBank          | main.test[0..1].got       | 1 @ 0 ms; 2 @ 100 ms; 3 @ 200 ms; 4 @ 300 ms; 5 @ 400 ms; 6 @ 500 ms; 7 @ 600 ms; 8 @ 700 ms; 9 @ 800 ms; 10 @ 900 ms; 11 @ 1000 ms         |
      | ReactionToContainedBank2         | main.a.test[0..1].got     | 1 @ 0 ms; 2 @ 100 ms; 3 @ 200 ms; 4 @ 300 ms; 5 @ 400 ms; 6 @ 500 ms; 7 @ 600 ms; 8 @ 700 ms; 9 @ 800 ms; 10 @ 900 ms; 11 @ 1000 ms         |
      | ReactionToContainedBank2         | main.b.test[0..3].got     | 1 @ 0 ms; 2 @ 100 ms; 3 @ 200 ms; 4 @ 300 ms; 5 @ 400 ms; 6 @ 500 ms; 7 @ 600 ms; 8 @ 700 ms; 9 @ 800 ms; 10 @ 900 ms; 11 @ 1000 ms         |
      | ReactionToContainedBankMultiport | main.test[0..1].got       | 1, 2 @ 0 ms; 3, 4 @ 100 ms; 5, 6 @ 200 ms; 7, 8 @ 300 ms; 9, 10 @ 400 ms; 11, 12 @ 500 ms; 13, 14 @ 600 ms; 15, 16 @ 700 ms; 17, 18 @ 800 ms; 19, 20 @ 900 ms; 21, 22 @ 1000 ms |

  @obligation:rule-failure.ReactionWritesBankInputs.1
  Scenario: rule ReactionWritesBankInputs — a reaction cannot write the inputs of a bank two levels down
    Given a reaction that writes the inputs of a bank inside its child
    When the program runs in fast mode with timeout 10 ms
    Then the bank program is rejected with an error containing "cannot be an effect of this reaction"

  @obligation:rule-failure.ReactionWritesBankInputs.2
  Scenario: rule ReactionWritesBankInputs — a reaction must declare the bank port it writes
    Given a reaction that writes the inputs of a child bank without declaring them
    When the program runs in fast mode with timeout 10 ms
    Then the bank program is rejected with an error containing "which is not among its effects"

  # Ported from LF test/C/src/multiport/Sparse.lf: each tag writes the higher channel first.
  @obligation:invariant.PresentChannelsInOrder
  Scenario: invariant PresentChannelsInOrder — a reaction sees the present channels in increasing order (Sparse)
    Given the LF test program "Sparse"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port       | values |
      | main.d.got | 0=0 1=1 @ 0 ms; 1=1 2=2 @ 1 ms; 2=2 3=3 @ 2 ms; 3=3 4=4 @ 3 ms; 4=4 5=5 @ 4 ms; 5=5 6=6 @ 5 ms; 6=6 7=7 @ 6 ms; 7=7 8=8 @ 7 ms; 8=8 9=9 @ 8 ms; 9=9 10=10 @ 9 ms; 10=10 11=11 @ 10 ms; 11=11 12=12 @ 11 ms; 12=12 13=13 @ 12 ms; 13=13 14=14 @ 13 ms; 14=14 15=15 @ 14 ms; 15=15 16=16 @ 15 ms; 16=16 17=17 @ 16 ms; 17=17 18=18 @ 17 ms; 18=18 19=19 @ 18 ms; 0=0 19=19 @ 19 ms; 0=0 1=1 @ 20 ms |

  @obligation:rule-success.SplitGivesChannelViews @obligation:rule-entity-creation.SplitGivesChannelViews.1
  Scenario: rule SplitGivesChannelViews — each member of a bank gets its input from its own reaction through a split view
    # Deviation from LF: `test[i].in` is not a capability path; the split view gives one per member.
    Given a bank of 2 doubling workers whose inputs are split into one view per member, each fed by its own reaction
    Then the relaxed priority edges are "main.reaction_1 -> main.reaction_2, main.reaction_1 -> main.reaction_3, main.reaction_2 -> main.reaction_3"
    And the levels are "main.reaction_1: 0, main.reaction_2: 0, main.ws[0].reaction_1: 1, main.ws[1].reaction_1: 1, main.reaction_3: 2"
    When the program runs in fast mode with timeout 1 ms
    Then the run writes 2, 4 to port "main.g0" at the tags (0 ms, 0), (1 ms, 0)
    And the run writes 4, 8 to port "main.g1" at the tags (0 ms, 0), (1 ms, 0)
    And runs with 1 and with 4 workers and timeout 1 ms give the same trace

  @obligation:rule-failure.SplitGivesChannelViews.1
  Scenario: rule SplitGivesChannelViews — split2 of a multiport of width 3 fails when the program is built
    Given a reactor that splits a multiport of width 3 into 2 views
    Then building the program fails with an error that mentions "split2 needs width 2"

  @obligation:rule-success.SplitConsumesMultiport @obligation:rule-entity-creation.SplitConsumesMultiport.1
  Scenario: rule SplitConsumesMultiport — the multiport cannot be written after it was split
    Given the separation-checked source:
      """
      final class R extends Reactor:
        val t = timer(Duration.Zero, 1.ms)
        val m = multiOutput[Int](2)
        val s = m.split2()
        reaction(t).effects(m)(m.set(0, 1))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "which was passed as a consume parameter to method split2"

  @obligation:rule-success.SplitConsumesMultiport
  Scenario: rule SplitConsumesMultiport — a multiport is split once
    Given the separation-checked source:
      """
      final class R extends Reactor:
        val m = multiOutput[Int](2)
        val s = m.split2()
        val u = m.split2()
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Illegal access to (R.this.m : reactors.cap.MultiOutput[Int]^), which was passed as a consume parameter to method split2"

  @obligation:rule-failure.SplitConsumesMultiport.1
  Scenario: rule SplitConsumesMultiport — without separation checking, a use after the split compiles
    Given the capture-checked source:
      """
      final class R extends Reactor:
        val t = timer(Duration.Zero, 1.ms)
        val m = multiOutput[Int](2)
        val s = m.split2()
        reaction(t).effects(m)(m.set(0, 1))
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-failure.SplitConsumesMultiport.2
  Scenario: rule SplitConsumesMultiport — the views of a split and its whole multiport `all` are used, each in its own reaction
    Given the separation-checked source:
      """
      final class R extends Reactor:
        val t = timer(Duration.Zero, 1.ms)
        val n = state(0)
        val k = state(0)
        val s = multiOutput[Int](2).split2()
        reaction(t).effects(s.c0).writes(n) { n.modify(_ + 1); s.c0.set(n.get) }
        reaction(t).effects(s.c1).writes(k) { k.modify(_ + 1); s.c1.set(k.get) }
        reaction(startup).effects(s.all)(s.all.set(0, 0))
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.ChannelViewIsReadOnly @obligation:rule-entity-creation.ChannelViewIsReadOnly.1
  Scenario: rule ChannelViewIsReadOnly — a channel view m(i) cannot be written, also of an effect
    Given the separation-checked source:
      """
      final class R extends Reactor:
        val t = timer(Duration.Zero, 1.ms)
        val m = multiOutput[Int](2)
        reaction(t).effects(m)(m(0).set(1))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Cannot call update method set of reactors.cap.Port[Int]^{R.this.m.rd}"

  @obligation:rule-failure.ChannelViewIsReadOnly.1
  Scenario: rule ChannelViewIsReadOnly — channels are written with m.set(i, v) and read with m(i)
    Given the separation-checked source:
      """
      final class R extends Reactor:
        val t = timer(Duration.Zero, 1.ms)
        val x = output[Int]
        val m = multiOutput[Int](2)
        val mi = multiInput[Int](2)
        reaction(t).effects(m) { m.set(0, 1); m.set(1, m(0).getOption.getOrElse(2)) }
        reaction(mi).effects(x) { if mi(0).isPresent then x.set(mi(0).get) }
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.BankViewSelectsPort @obligation:rule-entity-creation.BankViewSelectsPort.1
  Scenario: rule BankViewSelectsPort — a bank view of a field that is not an input port does not compile
    Given the separation-checked source:
      """
      final class W(val i: Int) extends Reactor:
        val in = input[Int]

      final class R extends Reactor:
        val ws = bank(2)(i => W(i))
        val v = ws.inputs[W](_.i)
      """
    When the source is compiled
    Then compilation fails with an error that mentions "i is not an input port"

  @obligation:rule-failure.BankViewSelectsPort.1
  Scenario: rule BankViewSelectsPort — bank views of an input and an output port compile and are written and read
    Given the separation-checked source:
      """
      final class W(val i: Int) extends Reactor:
        val in = input[Int]
        val out = output[Int]
        reaction(in).effects(out)(out.set(in.get))

      final class R extends Reactor:
        val t = timer(Duration.Zero, 1.ms)
        val x = output[Int]
        val ws = bank(2)(i => W(i))
        val ins = ws.inputs[W](_.in)
        val outs = ws.outputs[W](_.out)
        reaction(t).effects(ins)(ins.set(1, 3))
        reaction(outs).effects(x)(x.set(outs(0).getOption.getOrElse(0) + outs.member(1)(0).get))
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.OneViewPerBankPort @obligation:rule-entity-creation.OneViewPerBankPort.1
  Scenario: rule OneViewPerBankPort — a second view of one bank port fails when the program is built
    Given a reactor that takes two views of one port of its bank
    Then building the program fails with an error that mentions "already has a view; keep it in a val"

  @obligation:rule-failure.OneViewPerBankPort.1
  Scenario: rule OneViewPerBankPort — one view per port: the split farm is built
    Given a bank of 2 doubling workers whose inputs are split into one view per member, each fed by its own reaction
    Then the reactions are on 3 levels
