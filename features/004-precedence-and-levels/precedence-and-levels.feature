Feature: Precedence and levels
  The precedence graph orders the reactions of one tag. Levels (Kahn) let independent reactions run
  in parallel. A cycle without a logical delay is a causality loop and is rejected. The result does
  not depend on the number of workers. Two reactions of one reactor with separate declared
  footprints share a level (relaxed priority edge); `par` makes that a checked guarantee.
  Spec: specs/004-precedence-and-levels.allium. Document: docs/features/004-precedence-and-levels.md.

  @obligation:rule-success.DeclarationOrderEdge @obligation:rule-entity-creation.DeclarationOrderEdge.1
  Scenario: rule DeclarationOrderEdge — each reaction of a reactor precedes every later one
    Given a reactor with three reactions on startup
    Then the precedence edges are "main.reaction_1 -> main.reaction_2, main.reaction_1 -> main.reaction_3, main.reaction_2 -> main.reaction_3"
    And the levels are "main.reaction_1: 0, main.reaction_2: 1, main.reaction_3: 2"

  @obligation:rule-failure.DeclarationOrderEdge.1
  Scenario: rule DeclarationOrderEdge — reactions of different reactors without a connection are not ordered
    Given two unconnected reactors with one reaction on startup each
    Then the program has no precedence edges
    And the levels are "main.a.reaction_1: 0, main.b.reaction_1: 0"

  @obligation:rule-failure.DeclarationOrderEdge.2
  Scenario: rule DeclarationOrderEdge — a later reaction never precedes an earlier one
    Given a reactor with three reactions on startup
    Then there is no precedence edge from "main.reaction_3" to "main.reaction_1"
    And there is no precedence edge from "main.reaction_2" to "main.reaction_1"

  @obligation:rule-failure.DeclarationOrderEdge.3
  Scenario: rule DeclarationOrderEdge — reactions in two different modes of one reactor are not ordered (mutually exclusive)
    Given a reactor with one reaction on startup outside modes and one in each of two modes
    Then the precedence edges are "main.reaction_1 -> main.reaction_2, main.reaction_1 -> main.reaction_3"
    And the levels are "main.reaction_1: 0, main.reaction_2: 1, main.reaction_3: 1"

  @obligation:rule-success.DeclarationOrderEdge
  Scenario: rule DeclarationOrderEdge — a reaction in a mode precedes a later reaction outside modes (as lfc)
    # Both run at one tag and share the reactor's state, so they stay ordered (lfc: same edge).
    Given a reactor with one reaction on startup in each of two modes and then one outside modes
    Then the precedence edges are "main.reaction_1 -> main.reaction_3, main.reaction_2 -> main.reaction_3"
    And the levels are "main.reaction_1: 0, main.reaction_2: 0, main.reaction_3: 1"

  @obligation:rule-success.PriorityEdgeRelaxed @obligation:rule-entity-creation.PriorityEdgeRelaxed.1 @obligation:rule-failure.DeclarationOrderEdge.4
  Scenario: rule PriorityEdgeRelaxed, DeclarationOrderEdge — two reactions with separate state and outputs share level 0; their priority edge stays, relaxed
    # Deviation from LF: reactor-c never runs two reactions of one reactor at once.
    Given a reactor with two reactions on startup that write separate states and outputs
    Then the precedence edges are "main.reaction_1 -> main.reaction_2"
    And the relaxed priority edges are "main.reaction_1 -> main.reaction_2"
    And the levels are "main.reaction_1: 0, main.reaction_2: 0"
    When the program runs in fast mode with timeout 1 ms
    Then the run writes 1 to port "main.x" at the tags (0 ms, 0)
    And the run writes 2 to port "main.y" at the tags (0 ms, 0)

  @obligation:rule-failure.PriorityEdgeRelaxed.1
  Scenario: rule PriorityEdgeRelaxed — reactions of two reactors have no priority edge to relax
    Given two unconnected reactors with one reaction on startup each
    Then there are no relaxed priority edges

  @obligation:rule-failure.PriorityEdgeRelaxed.2
  Scenario Outline: rule PriorityEdgeRelaxed — two reactions keep their priority edge when <kind>
    # A mutation runs before the reactions of its reactor (012), so it gets level 0.
    Given a reactor with two reactions on startup where "<kind>"
    Then there are no relaxed priority edges
    And the reactions are on 2 levels

    Examples:
      | kind                                    |
      | both write one state                    |
      | one writes a state that the other reads |
      | the second has a deadline               |
      | the second declares an exception        |
      | the second reads physical time          |
      | the second is dynamic                   |
      | the second is a mutation                |

  @obligation:rule-success.DataDependencyEdge @obligation:rule-entity-creation.DataDependencyEdge.1 @obligation:rule-success.LevelsAssigned
  Scenario: rule DataDependencyEdge — a connection orders the writer before the reader
    Given a counter connected to a doubler connected to a sink, with a direct connection
    Then the precedence edges are "main.c.reaction_1 -> main.d.reaction_1, main.d.reaction_1 -> main.s.reaction_1"
    And the levels are "main.c.reaction_1: 0, main.d.reaction_1: 1, main.s.reaction_1: 2"

  @obligation:rule-success.DataDependencyEdge
  Scenario: rule DataDependencyEdge — a source (uses) orders the writer before the reader too
    Given a writer connected to a reader that only uses the value
    Then the precedence edges are "main.w.reaction_1 -> main.r.reaction_1"

  @obligation:rule-failure.DataDependencyEdge.1
  Scenario: rule DataDependencyEdge — a connection with a logical delay makes no edge
    Given a counter connected to a doubler connected to a sink, with a connection after 0 ms
    Then the precedence edges are "main.d.reaction_1 -> main.s.reaction_1"
    And the levels are "main.c.reaction_1: 0, main.d.reaction_1: 0, main.s.reaction_1: 1"

  @obligation:rule-success.LevelsAssigned
  Scenario: rule LevelsAssigned — for any network, nested in composites or flat, levels and edges equal those of a graph oracle
    Then for any random network, possibly with loops, assembly agrees with the graph oracle on loops, levels and precedence edges
    And for any random network, each shrink is valid and smaller

  @obligation:rule-success.DataDependencyEdge @obligation:rule-failure.CausalityLoopRejected.1
  Scenario: rule DataDependencyEdge, CausalityLoopRejected — a loop of reactors through a composite with independent paths is no causality loop (LF Hierarchy.lf, ToReactionNested.lf)
    Given a composite with two independent paths, its first output fed back to its second input through a sibling
    Then the precedence edges are "main.w.reaction_1 -> main.m.p.reaction_1, main.m.p.reaction_1 -> main.e.reaction_1, main.e.reaction_1 -> main.m.q.reaction_1"
    And the levels are "main.w.reaction_1: 0, main.m.p.reaction_1: 1, main.e.reaction_1: 2, main.m.q.reaction_1: 3"
    When the program runs in fast mode with timeout 10 ms
    Then the run writes 1 to port "main.m.q.out" at the tags (0 ms, 0)

  @obligation:rule-success.CausalityLoopRejected
  Scenario: rule CausalityLoopRejected — two reactors that feed each other without delay are a causality loop
    Given two echo reactors connected in a ring without delay
    Then assembly rejects the program with an error that contains "causality loop"
    And assembly rejects the program with an error that contains "main.a.reaction_1"

  @obligation:rule-success.CausalityLoopRejected
  Scenario: rule CausalityLoopRejected — a reaction that feeds its own trigger is a causality loop
    Given an echo reactor whose output is connected to its own input
    Then assembly rejects the program with an error that contains "causality loop: main.e.reaction_1"

  @obligation:rule-failure.DataDependencyEdge.2 @obligation:rule-failure.CausalityLoopRejected.1
  Scenario: rule DataDependencyEdge, CausalityLoopRejected — a loop through two exclusive modes of one reactor is no causality loop (lfc addDownstreamReactions)
    Given a reactor whose two reactions in two exclusive modes feed each other without delay
    Then the program has no precedence edges
    And the levels are "main.m.reaction_1: 0, main.m.reaction_2: 0"
    When the program runs in fast mode with timeout 3 ms
    Then the run writes 1, 3 to port "main.m.outB" at the tags (0 ms, 0), (2 ms, 0)
    And the run writes 2, 4 to port "main.m.outA" at the tags (1 ms, 0), (3 ms, 0)
    And runs with 1 and with 4 workers and timeout 3 ms give the same trace

  @obligation:rule-failure.DeclarationOrderEdge.3
  Scenario: rule DeclarationOrderEdge — no declaration order across modes, so a loop closed by it is no causality loop (lfc: a loop)
    # Deviation: lfc chains reactions across modes and rejects this program (ModeLoop.lf, lfc 0.13.0).
    Given a modal reactor whose earlier reaction in one mode reads what its later reaction in another mode writes, through an echo reactor
    Then the precedence edges are "main.m.reaction_2 -> main.e.reaction_1, main.e.reaction_1 -> main.m.reaction_1"
    And the levels are "main.m.reaction_2: 0, main.e.reaction_1: 1, main.m.reaction_1: 2"

  @obligation:rule-success.CausalityLoopRejected
  Scenario: rule CausalityLoopRejected — a loop through two reactions of one mode is a causality loop
    Given a reactor whose two reactions in one mode feed each other without delay
    Then assembly rejects the program with an error that contains "causality loop"
    And assembly rejects the program with an error that contains "main.m.reaction_1"

  @obligation:rule-success.DataDependencyEdge @obligation:rule-success.CausalityLoopRejected
  Scenario: rule DataDependencyEdge — reactors in two different modes of their parent stay ordered, so their ring is a causality loop (lfc uses the direct mode only)
    Given two echo reactors in two different modes of their parent, connected in a ring without delay
    Then assembly rejects the program with an error that contains "causality loop"
    And assembly rejects the program with an error that contains "main.a.reaction_1"

  @obligation:rule-success.CausalityLoopRejected
  Scenario: rule CausalityLoopRejected — a cycle that only a relaxed priority edge closes is a causality loop (LF handbook, as lfc)
    Given the causality loop of the LF handbook, with the input reaction of b declared before its startup reaction
    Then assembly rejects the program with an error that contains "causality loop"
    And assembly rejects the program with an error that contains "main.b.reaction_1"

  @obligation:rule-failure.CausalityLoopRejected.1
  Scenario: rule CausalityLoopRejected — the handbook cycle with the startup reaction of b declared first is no causality loop
    Given the causality loop of the LF handbook, with the startup reaction of b declared before its input reaction
    When the program runs in fast mode with timeout 1 ms
    Then the run writes 2 to port "main.b.log" at the tags (0 ms, 0)

  @obligation:rule-success.CausalityLoopRejected
  Scenario: rule CausalityLoopRejected — for any ring size, a ring of undelayed connections is a causality loop
    Then for any ring of 1 to 6 reactors without a delay, assembly reports a causality loop

  @obligation:rule-success.CausalityLoopRejected
  Scenario: rule CausalityLoopRejected — a loop through the one path of a composite is a causality loop
    Given a composite with one path, its output connected to its own input
    Then assembly rejects the program with an error that contains "causality loop: main.m.p.reaction_1"

  @obligation:rule-failure.CausalityLoopRejected.1 @obligation:rule-failure.DataDependencyEdge.1
  Scenario: rule CausalityLoopRejected, DataDependencyEdge — a physical connection breaks the loop (LF PhysicalConnectionCycle.lf)
    Given two echo reactors in a ring, one connection physical
    Then the precedence edges are "main.b.reaction_1 -> main.a.reaction_1"
    And the levels are "main.b.reaction_1: 0, main.a.reaction_1: 1"

  @obligation:rule-failure.CausalityLoopRejected.1
  Scenario: rule CausalityLoopRejected — a logical delay breaks the loop
    Given two ping reactors in a ring, one connection after 0 ms
    When the program runs in fast mode with timeout 3 s
    Then the run writes 0, 2 to port "main.b.out" at the tags (0 ms, 0), (0 ms, 1)
    And for any ring of 1 to 6 reactors with one delayed connection, the program assembles

  @obligation:rule-success.ParOverlapRejected @obligation:rule-entity-creation.ParOverlapRejected.1
  Scenario: rule ParOverlapRejected — par of two reactions that write one port does not compile
    Given the separation-checked source:
      """
      final class R extends Reactor:
        val t = timer(Duration.Zero, 1.ms)
        val x = output[Int]
        par(reaction(t).effects(x)(x.set(1)), reaction(t).effects(x)(x.set(2)))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "The two sets overlap at               : {R.this.x}"

  @obligation:rule-success.ParOverlapRejected
  Scenario: rule ParOverlapRejected — par of a write and a read of one state does not compile
    Given the separation-checked source:
      """
      final class R extends Reactor:
        val t = timer(Duration.Zero, 1.ms)
        val n = state(0)
        par(reaction(t).writes(n)(n.set(1)), reaction(t).reads(n)(()))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "The two sets overlap at               : {R.this.n}"

  @obligation:rule-failure.ParOverlapRejected.1
  Scenario: rule ParOverlapRejected — without separation checking, par of two writers of one port compiles (the assembly rejects it)
    Given the capture-checked source:
      """
      final class R extends Reactor:
        val t = timer(Duration.Zero, 1.ms)
        val x = output[Int]
        par(reaction(t).effects(x)(x.set(1)), reaction(t).effects(x)(x.set(2)))
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-failure.ParOverlapRejected.2
  Scenario: rule ParOverlapRejected — par of reactions on separate split channels and states, or of two readers of one state, compiles
    Given the separation-checked source:
      """
      final class R extends Reactor:
        val t = timer(Duration.Zero, 1.ms)
        val n = state(0)
        val k = state(0)
        val s = multiOutput[Int](2).split2()
        par(
          reaction(t).effects(s.c0).writes(n) { n.modify(_ + 1); s.c0.set(n.get) },
          reaction(t).effects(s.c1).writes(k) { k.modify(_ + 1); s.c1.set(k.get) }
        )
        par(reaction(t).reads(n)(()), reaction(t).reads(n)(()))
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.ParOverlapRejectedAtAssembly
  Scenario: rule ParOverlapRejectedAtAssembly — par of two writers of one port, compiled without separation checking, fails at assembly
    Given a reactor with par of two reactions that write one port, compiled without separation checking
    Then assembly rejects the program with an error that contains "are not separate"

  @obligation:rule-failure.ParOverlapRejectedAtAssembly.1
  Scenario: rule ParOverlapRejectedAtAssembly — par of two separate reactions assembles; the group relaxes their edge even with deadlines
    Given a reactor with par of two separate reactions that have deadlines
    Then the relaxed priority edges are "main.reaction_1 -> main.reaction_2"
    And the levels are "main.reaction_1: 0, main.reaction_2: 0"

  @obligation:invariant.LevelsAreSeparate
  Scenario: invariant LevelsAreSeparate — four independent reactions of one reactor share a level, and the level is separate
    Given a reactor with four independent reactions on a 1 ms timer
    Then the levels are "main.reaction_1: 0, main.reaction_2: 0, main.reaction_3: 0, main.reaction_4: 0"
    And the reactions of each level have separate footprints

  @obligation:invariant.LevelsAreSeparate
  Scenario: invariant LevelsAreSeparate — for any network, the reactions of each level have separate footprints
    Then for any random network, the reactions of each level have separate footprints

  @obligation:invariant.LevelsRespectPrecedence @obligation:invariant.ReactionsSortedByLevel
  Scenario: invariant LevelsRespectPrecedence — for any network, every edge goes to a higher level and ids follow levels
    Then for any random network, levels respect every precedence edge and reactions are sorted by level

  @obligation:invariant.WorkersDoNotChangeTheTrace
  Scenario: invariant WorkersDoNotChangeTheTrace — a bank of 8 workers gives one trace with 1, 4 and 8 workers
    Given a fan of 8 workers behind a 1 ms timer
    When the program runs in fast mode with timeout 20 ms
    Then runs with 4 and with 8 workers give the same trace
    And the fan writes 21 sums

  @obligation:invariant.WorkersDoNotChangeTheTrace
  Scenario: invariant WorkersDoNotChangeTheTrace — four relaxed reactions of one reactor on one level give one trace with 1 and 4 workers
    Given a reactor with four independent reactions on a 1 ms timer
    When the program runs in fast mode with timeout 20 ms
    Then runs with 1 and with 4 workers give the same trace

  @obligation:invariant.WorkersDoNotChangeTheTrace
  Scenario: invariant WorkersDoNotChangeTheTrace — for any network, parallel workers give the trace of one worker
    Then for any random network and 2, 4 or 8 workers, the trace equals the trace of one worker

  @obligation:invariant.RuntimeEqualsReferenceSimulator
  Scenario: invariant RuntimeEqualsReferenceSimulator — for any network, the runtime equals the reference simulator
    Then for any random network, every node fires as in the reference simulator
