Feature: Footprint parallelism
  A reaction may declare the part of its reactor's state that it uses, with `.state[F]`. Reactions
  of one reactor with separate footprints and separate accesses share a level and run in
  parallel; the outputs equal the serial LF order. A deviation from LF, which orders all reactions
  of one reactor by priority.
  Spec: specs/035-footprint-parallelism.allium. Document: docs/features/035-footprint-parallelism.md.

  @obligation:rule-success.FootprintIsChecked @obligation:rule-success.StrayWriteFails
  Scenario: rule FootprintIsChecked, StrayWriteFails — bodies read and write their own fields; parallel writes are all kept
    Given a reactor whose four reactions on one timer each update their own field
    When the program runs in fast mode for 3 tags with 4 workers
    Then the run writes the four fields' values at each tag, as with 1 worker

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

  @obligation:rule-failure.StrayWriteFails.1
  Scenario: rule StrayWriteFails — a write outside the footprint through a chained updater fails the run
    # It compiles: `withA` returns the whole state, whose `withB` the body then calls (register S7-1).
    Given a reactor whose reaction with a footprint of field a also writes field b through a chained updater
    When the program runs in fast mode for 2 tags with 1 workers
    Then the run fails with an error that mentions "writes state b, which is not in its footprint"

  @obligation:invariant.ParallelEqualsSerial
  Scenario: invariant ParallelEqualsSerial — footprint-parallel runs give the outputs of the serial LF order
    Then for random reactors, footprints on 4 workers give the outputs of the serial LF order
    And Quad with 2000 rounds per body gives one output for 1 and 4 workers
