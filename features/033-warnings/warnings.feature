Feature: Warnings
  Every warning of the runtime's assembly and of the LF tools has a kind with a stable kebab-case
  id; its message shows the id: `warning[width-mismatch]: ...`. A notice that never fails is an
  info.
  Spec: specs/033-warnings.allium. Document: docs/features/033-warnings.md.

  @obligation:rule-success.WarningShowsKind @obligation:rule-failure.InfoShownPlain.1
  Scenario: rule WarningShowsKind, InfoShownPlain — a width mismatch prints its kind, not as an info
    Given the lfs input file "W.lf":
      """
      target Scala
      reactor A { output[2] o: Int }
      reactor B { input[3] i: Int  reaction(i) {= () =} }
      main reactor {
        a = new A()
        b = new B()
        a.o -> b.i
      }
      """
    When lfs runs "check W.lf"
    Then the lfs error output is the line "warning[width-mismatch]: W.lf:7:3: Left width 2 does not match right width 3"

  @obligation:rule-success.WarningShowsKind
  Scenario: rule WarningShowsKind — an assembly warning of a DSL program prints its kind
    Given a DSL program that connects an output of width 2 to an input of width 3
    Then its assembly warning starts with "warning[width-mismatch]: connection in "
    And its assembly warning ends with "left width 2 != right width 3"

  @obligation:rule-failure.WarningShowsKind.1
  Scenario: rule WarningShowsKind — an error prints without a kind
    Given the lfs input file "E.lf":
      """
      target Scala
      main reactor {
        reaction(startup) -> nowhere {= () =}
      }
      """
    When lfs runs "check E.lf"
    Then lfs exits with code 1
    And the lfs error output contains "error: E.lf:3:"
    And the lfs error output does not contain "error["

  @obligation:rule-success.InfoShownPlain
  Scenario: rule InfoShownPlain — the keepalive notice of gen-scala is an info, without a kind
    Given the lfs input file "K.lf":
      """
      target Scala
      main reactor {
        physical action a: Int
        reaction(a) {= () =}
      }
      """
    When lfs runs "gen-scala K.lf"
    Then lfs exits with code 0
    And the lfs error output contains "info: K.lf:3:3: Setting keepalive to true because of the physical action a."
    And the lfs error output does not contain "info["

  @obligation:invariant.WarningHasKind
  Scenario: invariant WarningHasKind — every warning of the validator and the generator has a kind
    Given the LF program for the tools:
      """
      target Scala { build-type: Debug }
      reactor A { output o: Int  reaction() -> o {= () =} }
      reactor B { input i: Int  reaction(i) {= () =} }
      main reactor {
        a = new A() at localhost;
        b = new B<Int>()
        a.o -> b.i serializer "native"
      }
      """
    When the validator and the Scala generator check the program
    Then they report warnings of the kinds "reaction-without-trigger, host-ignored, type-args-ignored, serializer-ignored, target-property-ignored"
    And every warning they report has one of the kinds

  @obligation:config-default.ids @obligation:invariant.IdsAreKebabCaseAndUnique
  Scenario: invariant IdsAreKebabCaseAndUnique — the warning kinds, their ids in kebab case, one kind per id
    Then the warning kinds have exactly these ids:
      | width-mismatch           |
      | width-not-multiple       |
      | package-import           |
      | unused-imported-class    |
      | unused-import            |
      | reaction-without-trigger |
      | reset-outside-mode       |
      | unspecified-transition   |
      | mutation-target          |
      | interleaved-not-bank     |
      | host-ignored             |
      | type-args-ignored        |
      | enclave-on-federate      |
      | serializer-ignored       |
      | tardy-without-body       |
      | target-property-ignored  |
    And every warning id is kebab case and names one kind
