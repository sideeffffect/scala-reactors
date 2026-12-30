Feature: Footprint parallelism
  A reaction may declare the part of its reactor's state that it uses, with `.state[F]`. Reactions
  of one reactor with separate footprints and separate accesses share a level and run in
  parallel; the outputs equal the serial LF order. A deviation from LF, which orders all reactions
  of one reactor by priority.
  Spec: specs/035-footprint-parallelism.allium. Document: docs/features/035-footprint-parallelism.md.

  @obligation:rule-success.FootprintIsChecked @obligation:rule-success.WritesStayInFootprint @obligation:rule-success.HiddenFieldFailsAtRunTime
  Scenario: rule FootprintIsChecked, WritesStayInFootprint, HiddenFieldFailsAtRunTime — bodies read and write their own fields; parallel writes are all kept
    Given a reactor whose four reactions on one timer each update their own field
    When the program runs in fast mode for 3 tags with 4 workers
    Then the run writes the four fields' values at each tag, as with 1 worker

  @obligation:rule-success.WritesStayInFootprint
  Scenario: rule WritesStayInFootprint — `withN` updates a field whose name starts with a capital letter
    Given a reactor with a footprint of a state field that is named N
    When the program runs in fast mode for 3 tags with 1 workers
    Then the outputs are "out=1, out=2, out=3"

  @obligation:rule-failure.FootprintIsChecked.1
  Scenario: rule FootprintIsChecked — a footprint that is not a supertype of the state does not compile
    Given a reaction whose footprint names a field that the state does not have
    Then the program does not compile, with an error that contains "Cannot prove"

  @obligation:rule-failure.FootprintIsChecked.2
  Scenario: rule FootprintIsChecked — a body that reads a field outside its footprint does not compile
    Given a reaction with a footprint of field a whose body reads field b
    Then the program does not compile, with an error that contains "value b is not a member of"

  @obligation:rule-success.SeparateFootprintsShareLevel @obligation:rule-success.LoopCheckKeepsPriority
  Scenario: rule SeparateFootprintsShareLevel, LoopCheckKeepsPriority — four reactions with separate footprints share one level
    Given a reactor whose four reactions on one timer each update their own field
    Then the reactions of "main" are at the levels "0, 0, 0, 0"

  @obligation:rule-success.SeparateFootprintsShareLevel
  Scenario: rule SeparateFootprintsShareLevel — two readers of one field share a level; the writer of the field runs after them
    # a = 1 at the first tag, then 2: `o1` is a, `o2` is ten times a.
    Given a reactor whose first two reactions read field a and whose third reaction updates it
    When the program runs in fast mode for 2 tags with 4 workers
    Then the reactions of "main" are at the levels "0, 0, 1"
    And the outputs are "o1=1, o2=10, o1=2, o2=20"

  @obligation:rule-failure.SeparateFootprintsShareLevel.1
  Scenario: rule SeparateFootprintsShareLevel — reactions of two reactors are ordered by their connection, not by their footprints
    Given two connected reactors whose reactions have separate footprints
    Then the reactions of "main.src" are at the levels "0"
    And the reactions of "main.add" are at the levels "1"

  @obligation:rule-failure.SeparateFootprintsShareLevel.2
  Scenario: rule SeparateFootprintsShareLevel — without footprints the reactions keep the LF priority order
    Given the same four reactions without footprints
    Then the reactions of "main" are at the levels "0, 1, 2, 3"

  @obligation:rule-failure.SeparateFootprintsShareLevel.3
  Scenario: rule SeparateFootprintsShareLevel — a reaction with a deadline keeps the priority order
    Given the same four reactions with footprints, where the first one has a deadline
    Then the reactions of "main" are at the levels "0, 1, 1, 1"

  @obligation:rule-failure.SeparateFootprintsShareLevel.4
  Scenario: rule SeparateFootprintsShareLevel — two footprints that write one field keep the priority order and the LF values
    # a = 1: reaction 1 outputs 1 and sets 2; reaction 2 outputs 2 and sets 3. Next tag: 3, then 6.
    Given a reactor whose two reactions on one timer both update field a
    When the program runs in fast mode for 2 tags with 4 workers
    Then the reactions of "main" are at the levels "0, 1"
    And the outputs are "o1=1, o2=2, o1=3, o2=6"

  @obligation:rule-failure.LoopCheckKeepsPriority.1
  Scenario: rule LoopCheckKeepsPriority — a causality loop through two reactions with separate footprints is rejected
    Given two reactions of one reactor with separate footprints, where the second feeds the first through a connection
    When the program runs in fast mode for 2 tags with 1 workers
    Then the run fails with an error that mentions "causality loop"

  @obligation:rule-failure.WritesStayInFootprint.1
  Scenario: rule WritesStayInFootprint — a chained update of a field outside the footprint does not compile
    Given a reaction with a footprint of field a whose body updates field a and then field b
    Then the program does not compile, with an error that contains "value withB is not a member of"

  @obligation:rule-failure.HiddenFieldFailsAtRunTime.1
  Scenario: rule HiddenFieldFailsAtRunTime — a body that asks for a hidden field by its name fails the run
    # It compiles: `selectDynamic("b")` is a member of every `Rec`.
    Given a reactor whose reaction with a footprint of field a asks for field b by its name
    When the program runs in fast mode for 2 tags with 1 workers
    Then the run fails with an error that mentions "field b is not in the footprint"

  @obligation:invariant.ParallelEqualsSerial
  Scenario: invariant ParallelEqualsSerial — footprint-parallel runs give the outputs of the serial LF order
    Then for random reactors, footprints on 4 workers give the outputs of the serial LF order
    And Quad with 2000 rounds per body gives one output for 1 and 4 workers
