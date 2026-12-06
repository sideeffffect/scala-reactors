Feature: Inheritance
  `reactor A extends B, C` gives A every member of B and C. The classes of A's chain come deepest
  base first, then the bases in declaration order, each once, and A last; reactions run in that
  order. A cycle, an unknown base class or a name declared twice in a chain is an error.
  Spec: specs/030-inheritance.allium. Document: docs/features/030-inheritance.md.

  Background:
    Given the LF program for the tools:
      """
      target Scala
      reactor D { input d: Int  state s: Int = 0 }
      reactor B extends D { input b: Int }
      reactor C extends D { input c: Int }
      reactor A extends B, C { input a: Int  output out: Int }
      main reactor { a = new A() }
      """

  @obligation:rule-success.ChainLinearized @obligation:rule-entity-creation.ChainLinearized.1
  Scenario: rule ChainLinearized — a diamond's chain is deepest base first, then the bases in order, each once
    Then the chain of class "A" is "D, B, C, A"
    And the chain of class "B" is "D, B"
    And the chain of class "D" is "D"

  @obligation:rule-success.RepeatedBaseOnce
  Scenario: rule RepeatedBaseOnce — the base of a diamond contributes its port and its state once
    When the elaborator assembles the program
    Then the elaborated reactor "main.a" has the ports "d, b, c, a, out"
    And the elaborated reactor "main.a" has 1 state variable

  @obligation:rule-success.RepeatedBaseOnce
  Scenario: rule RepeatedBaseOnce — in a diamond the base's reaction runs once, before the bases and the subclass
    When the LF program "inheritance/DiamondOrder" runs
    Then the first value of the example port "main.a.order" is "DBCA"
    And the reactions at the tag (0 ms, 0) ran in the order:
      | main.a.reaction_1 |
      | main.a.reaction_2 |
      | main.a.reaction_3 |
      | main.a.reaction_4 |

  @obligation:rule-failure.InheritanceRejected.1 @obligation:rule-failure.NameConflictRejected.1
  Scenario: rule InheritanceRejected, NameConflictRejected — a diamond is not a cycle and its repeated base is not a name conflict
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.InheritanceRejected @obligation:rule-entity-creation.InheritanceRejected.1 @obligation:rule-failure.ChainLinearized.1
  Scenario: rule InheritanceRejected, ChainLinearized — classes that extend each other are an error
    Given the LF program for the tools:
      """
      target Scala
      reactor A extends B { }
      reactor B extends A { }
      main reactor { a = new A() }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "cyclic inheritance through A"
    And the validator reports an error that mentions "cyclic inheritance through B"

  @obligation:rule-success.InheritanceRejected
  Scenario: rule InheritanceRejected — a class that extends itself is an error
    Given the LF program for the tools:
      """
      target Scala
      reactor A extends A { }
      main reactor { a = new A() }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "cyclic inheritance through A"

  @obligation:rule-success.InheritanceRejected @obligation:rule-failure.ChainLinearized.2
  Scenario: rule InheritanceRejected, ChainLinearized — a base class that is not defined is an error
    Given the LF program for the tools:
      """
      target Scala
      reactor A extends Nope { }
      main reactor { a = new A() }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "unknown base class Nope"

  @obligation:rule-failure.MembersInherited.1
  Scenario: rule MembersInherited — a class in a cycle cannot be instantiated
    Given the LF program for the tools:
      """
      target Scala
      reactor A extends B { input x: Int }
      reactor B extends A { }
      main reactor { a = new A() }
      """
    When the elaborator assembles the program
    Then elaboration fails with an error that mentions "cyclic inheritance"

  @obligation:rule-success.MembersInherited @obligation:rule-entity-creation.MembersInherited.1
  Scenario: rule MembersInherited — a subclass of an imported class has its parameter, state, timer, output and reaction
    When the LF program "inheritance/ImportedBase" runs
    Then the example port "main.d.out" carries, at times in ms:
      | 0 | 5  |
      | 1 | 10 |
      | 2 | 15 |
    And the example port "main.d.twice" carries the values:
      | 10 |
      | 20 |
      | 30 |

  @obligation:rule-success.MembersInherited
  Scenario: rule MembersInherited — a preamble in a reactor body is visible in its subclasses
    When the LF program "inheritance/PreambleInherited" runs
    Then the first value of the example port "main.b.out" is "42"

  @obligation:rule-success.MembersInherited
  Scenario: rule MembersInherited — the oracle programs with inherited actions, instances, parameters, widths and timers run without a fault
    Then these LF programs run on this family without a fault:
      | conformance/InheritanceAction      |
      | conformance/InheritedInstance      |
      | conformance/InheritedParameter     |
      | conformance/InheritedWidth         |
      | conformance/CompositionInheritance |

  @obligation:rule-success.BaseReactionsFirst
  Scenario: rule BaseReactionsFirst — the base's reaction runs first and the subclass reads what it wrote
    When the LF program "inheritance/InheritedReaction" runs
    Then the example port "main.b.out" carries the values:
      | 3 |
      | 5 |
    And the example run has no unhandled fault

  @obligation:rule-success.BaseReactionsFirst
  Scenario: rule BaseReactionsFirst — the base's startup reaction runs before each subclass's
    Then these LF programs run on this family without a fault:
      | conformance/SubclassesAndStartup |

  @obligation:rule-success.InheritedDeadlineHolds @obligation:rule-failure.InheritedDeadlineHolds.1
  Scenario: rule InheritedDeadlineHolds — an inherited deadline runs its handler when missed and the body when met
    When the LF program "inheritance/InheritedDeadline" runs
    Then the first value of the example port "main.tight.out" is "late"
    And the first value of the example port "main.relaxed.out" is "on time"
    And the first value of the example port "main.tight.seen" is "1"

  @obligation:rule-success.NameConflictRejected @obligation:rule-entity-creation.NameConflictRejected.1
  Scenario: rule NameConflictRejected — a subclass cannot redeclare a port of its base
    Given the LF program for the tools:
      """
      target Scala
      reactor A { input x: Int }
      reactor B extends A { output x: Int }
      main reactor { b = new B() }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Cannot extend A due to the following conflicts: x."

  @obligation:rule-success.NameConflictRejected
  Scenario: rule NameConflictRejected — a subclass cannot redeclare a state variable or a timer of its base
    Given the LF program for the tools:
      """
      target Scala
      reactor A { state n: Int = 0  timer t(0, 1 ms) }
      reactor B extends A { state n: Int = 1  timer t(0, 2 ms) }
      main reactor { b = new B() }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Cannot extend A due to the following conflicts: n."
    And the validator reports an error that mentions "Cannot extend A due to the following conflicts: t."

  @obligation:rule-success.RedeclaredParameterOverrides @obligation:rule-failure.RedeclaredParameterOverrides.1
  Scenario: rule RedeclaredParameterOverrides — a redeclared parameter takes the subclass's default; an inherited one keeps the base's
    Given the LF program for the tools:
      """
      target Scala
      reactor A(p: Int = 1) { }
      reactor B(p: Int = 2) extends A { }
      reactor C extends A { }
      main reactor { b = new B()  c = new C() }
      """
    When the elaborator assembles the program
    Then the elaborated reactor "main.b" has the parameter p = "2"
    And the elaborated reactor "main.c" has the parameter p = "1"
    When the Scala generator generates the program
    Then the generated Scala contains "class B(val p: Int = 2) extends Reactor, B.Body"
    And the generated Scala contains "class C(val p: Int = 1) extends Reactor, C.Body"

  @obligation:invariant.ChainEndsWithClassOnce
  Scenario: invariant ChainEndsWithClassOnce — every class of every LF example has a well-formed chain
    Then every reactor class of every LF example file has a chain that ends with the class and holds each class once

  @obligation:invariant.OracleProgramsRun
  Scenario: invariant OracleProgramsRun — every LF program with inheritance runs on this family without a fault
    Then these LF programs run on this family without a fault:
      | conformance/InheritanceAction      |
      | conformance/RepeatedInheritance    |
      | conformance/CompositionInheritance |
      | conformance/SubclassesAndStartup   |
      | inheritance/DiamondOrder           |
      | inheritance/InheritedReaction      |
      | inheritance/PreambleInherited      |
      | inheritance/ImportedBase           |
