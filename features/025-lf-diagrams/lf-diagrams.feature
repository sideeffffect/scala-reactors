Feature: LF diagrams
  `lfs diagram` draws an elaborated LF program as Graphviz `dot` or as a Mermaid `flowchart`:
  reactors as clusters, ports, timers, actions, reactions with their levels, connections, and
  optional precedence edges.
  Spec: specs/025-lf-diagrams.allium. Document: docs/features/025-lf-diagrams.md.

  Background:
    Given the LF program for the tools:
      """
      target Scala
      reactor Src { output out: int  timer t(0, 10 ms)  reaction(t) -> out {= (s, _) => (s, out := 1) =} }
      reactor Dst { input in: int  reaction(in) {= (s, _) => (s, Effects.none) =} }
      reactor Echo { input in: int  output out: int  reaction(in) -> out {= (s, v) => (s, out := v.get(in)) =} }
      main reactor {
        s = new Src()
        e = new[2] Echo()
        d = new Dst()
        @allow("width-mismatch")
        s.out -> e.in after 1 ms
        @allow("width-mismatch")
        e.out -> d.in
      }
      """
    And the elaborator assembles the program

  @obligation:rule-success.GraphvizDiagramIsDigraph @obligation:rule-failure.MermaidDiagramIsFlowchart.1 @obligation:invariant.EveryInstanceIsDrawn
  Scenario: rule GraphvizDiagramIsDigraph, MermaidDiagramIsFlowchart — Graphviz source mentions every instance
    When the diagram tool draws the program as Graphviz
    Then the diagram starts with "digraph"
    And the diagram mentions every reactor instance, each bank member too

  @obligation:rule-success.MermaidDiagramIsFlowchart @obligation:rule-failure.GraphvizDiagramIsDigraph.1
  Scenario: rule MermaidDiagramIsFlowchart, GraphvizDiagramIsDigraph — Mermaid source mentions every instance
    When the diagram tool draws the program as Mermaid
    Then the diagram starts with "flowchart"
    And the diagram mentions every reactor instance, each bank member too

  @obligation:rule-success.PrecedenceEdgesAreDrawn
  Scenario Outline: rule PrecedenceEdgesAreDrawn — with the precedence option, every precedence edge is drawn
    When the diagram tool draws the program as <format> with precedence edges
    Then the diagram draws one precedence edge per precedence edge of the assembly

    Examples:
      | format   |
      | Graphviz |
      | Mermaid  |

  @obligation:rule-failure.PrecedenceEdgesAreDrawn.1 @obligation:invariant.NoPrecedenceEdgesByDefault
  Scenario Outline: invariant NoPrecedenceEdgesByDefault, rule PrecedenceEdgesAreDrawn — without the option, no precedence edge is drawn
    When the diagram tool draws the program as <format>
    Then the diagram draws no precedence edge

    Examples:
      | format   |
      | Graphviz |
      | Mermaid  |

  @obligation:rule-success.ConnectionDelayIsLabelled
  Scenario Outline: rule ConnectionDelayIsLabelled — a delayed connection carries its after delay
    When the diagram tool draws the program as <format>
    Then the diagram labels a connection "after 1 ms"

    Examples:
      | format   |
      | Graphviz |
      | Mermaid  |

  @obligation:rule-failure.ConnectionDelayIsLabelled.1
  Scenario Outline: rule ConnectionDelayIsLabelled — an undelayed connection has no label
    When the diagram tool draws the program as <format>
    Then the diagram draws every undelayed connection without a label

    Examples:
      | format   |
      | Graphviz |
      | Mermaid  |

  @obligation:rule-success.ReactionLevelIsLabelled @obligation:config-default.levels_by_default
  Scenario Outline: rule ReactionLevelIsLabelled — reactions carry their levels
    When the diagram tool draws the program as <format>
    Then the diagram labels each reaction with its level

    Examples:
      | format   |
      | Graphviz |
      | Mermaid  |

  @obligation:rule-failure.ReactionLevelIsLabelled.1
  Scenario Outline: rule ReactionLevelIsLabelled — without the levels option, no reaction carries a level
    When the diagram tool draws the program as <format> without levels
    Then the diagram labels no reaction with a level

    Examples:
      | format   |
      | Graphviz |
      | Mermaid  |

  @obligation:invariant.EveryInstanceIsDrawn
  Scenario: invariant EveryInstanceIsDrawn — for any network, both diagrams draw every instance and every reaction level
    Then for any random network, both diagrams mention every reactor instance and label each reaction with its level
