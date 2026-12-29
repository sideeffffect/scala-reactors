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
      reactor B { input[3] i: Int  reaction(i) {= (s, _) => (s, Effects.none) =} }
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
        reaction(startup) -> nowhere {= (s, _) => (s, Effects.none) =}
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
        reaction(a) {= (s, _) => (s, Effects.none) =}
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
      reactor A { output o: Int  reaction() -> o {= (s, _) => (s, Effects.none) =} }
      reactor B { input i: Int  reaction(i) {= (s, _) => (s, Effects.none) =} }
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

  # Fail by default, allow per site.

  @obligation:rule-success.WarningFailsTool
  Scenario: rule WarningFailsTool — lfs check and gen-scala fail on a warning that no @allow allows
    Given the lfs input file "W.lf":
      """
      target Scala
      reactor A { output[2] o: Int }
      reactor B { input[3] i: Int  reaction(i) {= (s, _) => (s, Effects.none) =} }
      main reactor {
        a = new A()
        b = new B()
        a.o -> b.i
      }
      """
    When lfs runs "check W.lf"
    Then lfs exits with code 1
    And the lfs output is empty
    And the lfs error output contains "warning[width-mismatch]: W.lf:7:3:"
    When lfs runs "gen-scala W.lf"
    Then lfs exits with code 1
    And the lfs output is empty
    And the lfs error output contains "warning[width-mismatch]: W.lf:7:3:"

  @obligation:rule-success.WarningFailsTool
  Scenario: rule WarningFailsTool — Assembly.of fails on a warning that the connection does not allow
    Given a DSL program that connects an output of width 2 to an input of width 3
    Then Assembly.of fails with "warning[width-mismatch]: connection in main: left width 2 != right width 3"

  @obligation:rule-failure.WarningFailsTool.1 @obligation:rule-success.AllowSuppressesAtSite @obligation:rule-failure.UnknownAllowIdIsError.1
  Scenario: rule AllowSuppressesAtSite, WarningFailsTool, UnknownAllowIdIsError — @allow("width-mismatch") on the connection: lfs check and gen-scala succeed
    Given the lfs input file "W.lf":
      """
      target Scala
      reactor A { output[2] o: Int }
      reactor B { input[3] i: Int  reaction(i) {= (s, _) => (s, Effects.none) =} }
      main reactor {
        a = new A()
        b = new B()
        @allow("width-mismatch")
        a.o -> b.i
      }
      """
    When lfs runs "check W.lf"
    Then lfs exits with code 0
    And the lfs output is the line "ok"
    And the lfs error output is empty
    When lfs runs "gen-scala W.lf"
    Then lfs exits with code 0
    And the lfs error output is empty

  @obligation:rule-failure.WarningFailsTool.1 @obligation:rule-success.AllowSuppressesAtSite
  Scenario: rule AllowSuppressesAtSite, WarningFailsTool — a connection with allow assembles; Assembly.lenient lists its warning as allowed
    Given a DSL program that connects an output of width 2 to an input of width 3, allowing width-mismatch
    Then Assembly.of succeeds
    And Assembly.lenient lists 1 warning, allowed

  @obligation:rule-success.AllowSuppressesAtSite
  Scenario: rule AllowSuppressesAtSite — @allow on target and on import
    Given the lfs input file "Lib.lf":
      """
      target Scala
      reactor L { reaction(startup) {= (s, _) => (s, Effects.none) =} }
      """
    And the lfs input file "T.lf":
      """
      @allow("target-property-ignored")
      target Scala { build-type: Debug }
      @allow("unused-imported-class", "unused-import")
      import L from "Lib.lf"
      main reactor {
        reaction(startup) {= (s, _) => (s, Effects.none) =}
      }
      """
    When lfs runs "check T.lf"
    Then lfs exits with code 0
    And the lfs error output is empty
    When lfs runs "gen-scala T.lf"
    Then lfs exits with code 0
    And the lfs error output is empty

  @obligation:rule-failure.AllowSuppressesAtSite.2
  Scenario: rule AllowSuppressesAtSite — an allow of another kind does not suppress the warning
    Given the lfs input file "W.lf":
      """
      target Scala
      reactor A { output[2] o: Int }
      reactor B { input[3] i: Int  reaction(i) {= (s, _) => (s, Effects.none) =} }
      main reactor {
        a = new A()
        b = new B()
        @allow("width-not-multiple")
        a.o -> b.i
      }
      """
    When lfs runs "check W.lf"
    Then lfs exits with code 1
    And the lfs error output contains "warning[width-mismatch]: W.lf:7:3:"

  @obligation:rule-success.UnusedAllowIsError @obligation:rule-failure.AllowSuppressesAtSite.1
  Scenario: rule UnusedAllowIsError, AllowSuppressesAtSite — an @allow that suppresses nothing is an error
    Given the lfs input file "U.lf":
      """
      target Scala
      reactor A { output[2] o: Int }
      reactor B { input[2] i: Int  reaction(i) {= (s, _) => (s, Effects.none) =} }
      main reactor {
        a = new A()
        b = new B()
        @allow("width-mismatch")
        a.o -> b.i
      }
      """
    When lfs runs "check U.lf"
    Then lfs exits with code 1
    And the lfs error output is the line 'error: U.lf:7:3: unused @allow("width-mismatch"): no width-mismatch warning here'

  @obligation:rule-success.UnusedAllowIsError
  Scenario: rule UnusedAllowIsError — a DSL connection whose allow suppresses nothing fails assembly
    Given a DSL program that connects an output of width 2 to an input of width 2, allowing width-mismatch
    Then Assembly.of fails with "unused allow: connection in main allows width-mismatch, but gives no such warning"

  @obligation:rule-failure.UnusedAllowIsError.1
  Scenario: rule UnusedAllowIsError — an allow is used when any instance of its reactor class gives the warning
    Given a DSL program with instances of one reactor class of widths 2 and 3, whose connection allows width-mismatch
    Then Assembly.of succeeds
    And Assembly.lenient lists 1 warning, allowed

  @obligation:rule-failure.UnusedAllowIsError.1
  Scenario: rule UnusedAllowIsError — an allow of a kind that the tool does not check is not unused for it
    Given the lfs input file "H.lf":
      """
      target Scala
      reactor A { reaction(startup) {= (s, _) => (s, Effects.none) =} }
      main reactor {
        @allow("host-ignored")
        a = new A() at localhost;
      }
      """
    When lfs runs "check H.lf"
    Then lfs exits with code 0
    And the lfs error output is empty
    When lfs runs "gen-scala H.lf"
    Then lfs exits with code 0
    And the lfs error output is empty

  @obligation:rule-failure.UnusedAllowIsError.2
  Scenario: rule UnusedAllowIsError — with another error, an unused allow is not reported
    Given the lfs input file "E.lf":
      """
      target Scala
      reactor A { output o: Int }
      reactor B { input i: Int  reaction(i) {= (s, _) => (s, Effects.none) =} }
      main reactor {
        a = new A()
        b = new B()
        @allow("width-mismatch")
        a.o -> b.i
        reaction(startup) -> nowhere {= (s, _) => (s, Effects.none) =}
      }
      """
    When lfs runs "check E.lf"
    Then lfs exits with code 1
    And the lfs error output contains "error: E.lf:9:"
    And the lfs error output does not contain "unused"

  @obligation:rule-success.UnknownAllowIdIsError
  Scenario: rule UnknownAllowIdIsError — an unknown id in @allow is an error that lists the known ids
    Given the lfs input file "N.lf":
      """
      target Scala
      reactor A { output o: Int }
      reactor B { input i: Int  reaction(i) {= (s, _) => (s, Effects.none) =} }
      main reactor {
        a = new A()
        b = new B()
        @allow("no-such-warning")
        a.o -> b.i
      }
      """
    When lfs runs "check N.lf"
    Then lfs exits with code 1
    And the lfs error output contains 'error: N.lf:7:3: unknown warning id "no-such-warning" in @allow; known: width-mismatch, width-not-multiple,'

  @obligation:rule-success.InfoNeverFails
  Scenario: rule InfoNeverFails — gen-scala with only the keepalive info succeeds
    Given the lfs input file "K.lf":
      """
      target Scala
      main reactor {
        physical action a: Int
        reaction(a) {= (s, _) => (s, Effects.none) =}
      }
      """
    When lfs runs "gen-scala K.lf"
    Then lfs exits with code 0
    And the lfs output contains "object K"

  @obligation:rule-failure.InfoNeverFails.1
  Scenario: rule InfoNeverFails — without an info, gen-scala prints nothing on the error output
    Given the lfs input file "P.lf":
      """
      target Scala
      main reactor {
        reaction(startup) {= (s, _) => (s, Effects.none) =}
      }
      """
    When lfs runs "gen-scala P.lf"
    Then lfs exits with code 0
    And the lfs error output is empty

  @obligation:rule-failure.InfoNeverFails.2
  Scenario: rule InfoNeverFails — an info with a warning fails gen-scala
    Given the lfs input file "K.lf":
      """
      target Scala
      reactor A { output[2] o: Int }
      reactor B { input[3] i: Int  reaction(i) {= (s, _) => (s, Effects.none) =} }
      main reactor {
        physical action p: Int
        reaction(p) {= (s, _) => (s, Effects.none) =}
        a = new A()
        b = new B()
        a.o -> b.i
      }
      """
    When lfs runs "gen-scala K.lf"
    Then lfs exits with code 1
    And the lfs error output contains "info: K.lf:5:3: Setting keepalive to true"
    And the lfs error output contains "warning[width-mismatch]: K.lf:9:3:"

  @obligation:rule-success.GeneratorPassesAllow
  Scenario: rule GeneratorPassesAllow — gen-scala passes @allow("width-mismatch") to the runtime's connect
    Given the LF program for the tools:
      """
      target Scala
      reactor A { output[2] o: Int }
      reactor B { input[3] i: Int  reaction(i) {= (s, _) => (s, Effects.none) =} }
      main reactor {
        a = new A()
        b = new B()
        @allow("width-mismatch")
        a.o -> b.i
      }
      """
    When the Scala generator generates the program
    Then the generated Scala contains "(a.reactor.o ~> b.reactor.i).allowing(Warning.WidthMismatch)"

  # Generated, compiled and run: modules/examples-common/lf/generator/AllowedMismatch.lf, built by
  # the family's examples module (as in 027-examples).

  @obligation:rule-success.GeneratorPassesAllow
  Scenario: rule GeneratorPassesAllow — run: width 2 into width 3 with @allow builds and runs; the third channel is unconnected
    When the example "generator/AllowedMismatch" runs
    Then the example port "main.t.got" carries the values:
      | 10,11,- |

  @obligation:rule-failure.GeneratorPassesAllow.1
  Scenario: rule GeneratorPassesAllow — an @allow of generator kinds only stays in the generator
    Given the LF program for the tools:
      """
      target Scala
      reactor A { output o: Int }
      reactor B { input i: Int  reaction(i) {= (s, _) => (s, Effects.none) =} }
      main reactor {
        a = new A()
        b = new B()
        @allow("serializer-ignored")
        a.o -> b.i serializer "native"
      }
      """
    When the Scala generator generates the program
    Then the generated Scala contains "(a.reactor.o ~> b.reactor.i)"
    And the generated Scala does not contain "allowing("

  @obligation:rule-success.ExporterWritesAllow
  Scenario: rule ExporterWritesAllow — gen-lf writes the allow of a DSL connection as @allow
    Given a DSL program that connects an output of width 2 to an input of width 3, allowing width-mismatch
    When the LF exporter exports the DSL program
    Then the exported LF contains '@allow("width-mismatch")'

  @obligation:rule-failure.ExporterWritesAllow.1
  Scenario: rule ExporterWritesAllow — a DSL connection without allow gets no @allow
    Given a DSL program that connects an output of width 2 to an input of width 2
    When the LF exporter exports the DSL program
    Then the exported LF does not contain "@allow"
