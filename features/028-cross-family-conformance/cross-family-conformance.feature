Feature: Cross-family conformance
  The two library families agree: the two runtimes give the same traces and the two parsers give
  the same ASTs, the same generated Scala and the same accept/reject decisions. Each scenario runs
  on one family and compares it with a reference stored in golden/; a family that equals the
  reference equals the other family.
  Spec: specs/028-cross-family-conformance.allium. Document: docs/features/028-cross-family-conformance.md.

  @obligation:rule-success.RunMatchesReference @obligation:rule-entity-creation.RunMatchesReference.1 @obligation:rule-failure.TimingDependentProgramRuns.1
  Scenario: rule RunMatchesReference, TimingDependentProgramRuns — each deterministic conformance program gives the reference trace
    Then each deterministic conformance program, run in fast mode with 1 worker, gives its reference trace and final tag

  @obligation:rule-success.RunMatchesReference
  Scenario: rule RunMatchesReference — each example gives the reference trace
    Then each example with a main reactor, run in fast mode with 1 worker, gives its reference trace and final tag

  @obligation:rule-success.RunMatchesReference @obligation:config-default.worker_counts
  Scenario: rule RunMatchesReference — each supervision and interplay program gives the reference trace with 1 and 4 workers
    Then each supervision program, run in fast mode with 1 and with 4 workers, gives its reference trace and final tag
    And each interplay program, run in fast mode with 1 and with 4 workers, gives its reference trace and final tag

  @obligation:rule-success.TimingDependentProgramRuns @obligation:rule-entity-creation.TimingDependentProgramRuns.1 @obligation:rule-failure.RunMatchesReference.1
  Scenario: rule TimingDependentProgramRuns, RunMatchesReference — conformance programs with enclaves run without error and have no reference trace
    Then the timing-dependent conformance programs are the 13 with enclaves
    And each timing-dependent conformance program runs in fast mode without error and has no reference trace

  @obligation:invariant.ReferenceForEachDeterministicProgram
  Scenario: invariant ReferenceForEachDeterministicProgram — every reference trace belongs to a deterministic program
    Then every reference trace belongs to a deterministic program, and every deterministic program has one

  @obligation:invariant.RuntimesAgree
  Scenario: invariant RuntimesAgree — the worker count does not change the trace of a conformance program
    Then each deterministic conformance program, run in fast mode with 4 workers, gives its reference trace and final tag

  @obligation:rule-success.ParserMatchesReference @obligation:rule-entity-creation.ParserMatchesReference.1 @obligation:invariant.ParsersAgree
  Scenario: rule ParserMatchesReference — every example LF file gives the reference AST and the reference Scala
    Then every example LF file, parsed by the family's parser, gives the reference AST
    And every example LF file gives the reference generated Scala

  @obligation:rule-success.MissingReferenceFails
  Scenario: rule MissingReferenceFails — a check against a missing reference fails and writes nothing
    Then a check of a trace against a missing reference fails and writes no reference

  @obligation:rule-failure.MissingReferenceFails.1
  Scenario: rule MissingReferenceFails — a regeneration writes the reference; then a check passes, and a different trace fails
    Then a regeneration writes a missing reference, a check of the same trace passes, and a check of another trace fails

  @obligation:rule-success.ToolAcceptsLikeReference
  Scenario: rule ToolAcceptsLikeReference — lfs parse accepts and rejects like the reference
    Given the conformance input file "Ok.lf":
      """
      target C
      main reactor { timer t }
      """
    And the conformance input file "Broken.lf":
      """
      target C
      reactor R {
      """
    Then lfs parse of "Ok.lf" exits with code 0
    And lfs parse of "Broken.lf" exits with code 1
    And lfs parse of every example LF file exits with code 0

  # Scenarios tagged @cross need both families in one JVM: the crosscheck module runs them, the
  # per-family runners skip them.
  @cross @obligation:rule-success.MixedFederationMatchesTwin @obligation:rule-entity-creation.MixedFederationMatchesTwin.1
  Scenario Outline: rule MixedFederationMatchesTwin — a <program> federation over TCP with <coordination> coordination, split over both families, gives the twin's trace
    Given the <program> federation with <coordination> coordination
    When the RTI and federate 0 run on Typelevel and the other federates on ZIO, over TCP
    Then the merged trace of the mixed federation is the trace of its twin
    And every federate of the mixed federation ends at the final tag of the twin

    Examples:
      | program      | coordination  |
      | pipeline     | centralized   |
      | pipeline     | decentralized |
      | bank         | centralized   |
      | bank         | decentralized |

  @cross @obligation:rule-success.FederatedExampleAgrees
  Scenario: rule FederatedExampleAgrees — each federated example gives one trace on both families in memory
    Then each federated example gives the same merged trace and final tag on Typelevel and on ZIO
