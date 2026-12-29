Feature: Reactions
  A reactor has ports, state and an ordered list of reactions. A reaction runs at a tag when one of
  its triggers is present. It reads only what it declares and writes only its effects.
  Spec: specs/002-reactions.allium. Document: docs/features/002-reactions.md.

  @obligation:rule-success.ReactionDeclared @obligation:rule-entity-creation.ReactionDeclared.1
  Scenario: rule ReactionDeclared — reactions get the next index and the name reaction_N unless named
    Given a reactor with three reactions, the second named "ticked"
    Then the reactions of the program are named "main.reaction_1, main.ticked, main.reaction_3"

  @obligation:rule-entity-creation.ReactionDeclared.1
  Scenario: rule ReactionDeclared — the body source is kept without braces and common indentation
    Then the body source of the doubling reaction is "(s, v) => (s, out := v.get(in) * 2)"
    And the body source of the pure doubling reaction starts with "(s, v) =>"
    And a body that starts on its own line keeps its relative indentation
    And a body that starts after other text loses only the common indentation

  @obligation:rule-success.StateDeclared @obligation:rule-entity-creation.StateDeclared.1
  Scenario: rule StateDeclared — names and types of ports, and the fields of the initial state
    # The Scala DSL keeps state as one record (`Rec`): field names and values, no type names or
    # initial sources. LF programs keep those in their AST (see the document).
    Then the input of the doubler is named "in" with type "Int"
    And the initial state of the counter has the field "count" with the value "0"

  @obligation:rule-success.ReactionTriggered @obligation:rule-entity-creation.ReactionTriggered.1
  Scenario: rule ReactionTriggered — a reaction runs at a tag where its trigger is present
    Given a watcher triggered by "a" that uses "b", fed b at startup and a and b at 1 ms
    When the program runs in fast mode with timeout 10 ms
    Then the watcher runs only at the times 1 ms
    And the watcher saw "a=2, b=3"

  @obligation:rule-failure.ReactionTriggered.1
  Scenario: rule ReactionTriggered — a source that is present does not trigger the reaction
    Given a watcher triggered by "a" that uses "b", fed b at startup and a and b at 1 ms
    When the program runs in fast mode with timeout 10 ms
    Then the watcher does not run at the tag of startup

  @obligation:rule-success.ReactionReadsPort @obligation:derived.Reaction.readable
  Scenario: rule ReactionReadsPort — a reaction reads its triggers, its sources and its effects
    # A pure body does not see its own writes (they are its result): an earlier reaction writes.
    Given a reaction writes 5 to an output, and the next reaction reads its trigger, its source and that output, its effect
    When the program runs in fast mode with timeout 10 ms
    Then the run succeeds
    And the reaction read "startup, absent, 5"

  @obligation:rule-failure.ReactionReadsPort.1
  Scenario: rule ReactionReadsPort — reading an undeclared port fails the run
    Given a reaction that reads a port it does not declare
    When the program runs in fast mode with timeout 10 ms
    Then the reaction error of the run contains "which it does not declare"

  @obligation:rule-success.ReactionWritesPort
  Scenario: rule ReactionWritesPort — writing an effect makes the port present with the value
    Given a reaction that writes 7 to its effect at startup
    When the program runs in fast mode with timeout 10 ms
    Then the run writes 7 to port "main.out" at the tags (0 ms, 0)

  @obligation:rule-failure.ReactionWritesPort.1
  Scenario: rule ReactionWritesPort — writing a port that is not an effect fails the run
    Given a reaction that writes a port that is not among its effects
    When the program runs in fast mode with timeout 10 ms
    Then the reaction error of the run contains "not among its effects"

  @obligation:rule-success.StateStartsWithInitialValue @obligation:rule-success.ReactionWritesState
  Scenario: rule StateStartsWithInitialValue — state starts at its initial value and keeps it between tags
    Given a counter with state 0 that counts each second and outputs the count
    When the program runs in fast mode with timeout 3 s
    Then the run writes 1, 2, 3, 4 to port "main.c.out" at the tags (0 s, 0), (1 s, 0), (2 s, 0), (3 s, 0)

  @obligation:rule-failure.ReactionWritesState.1
  Scenario: rule ReactionWritesState — a reaction cannot write the state of another reactor
    # A body returns the new state of its own reactor: the compiler rejects any other state.
    Then a body that returns its own state type-checks, and a body that returns the state of its child counter does not

  @obligation:rule-success.FailingReactionFailsRun
  Scenario: rule FailingReactionFailsRun — an exception in a reaction fails the run
    Given a reaction that throws "boom" at startup
    When the program runs in fast mode with timeout 40 ms
    Then the reaction error of the run contains "boom"

  @obligation:rule-failure.FailingReactionFailsRun.1
  Scenario: rule FailingReactionFailsRun — under a supervisor that resumes, the run does not fail
    Given a reaction that throws "boom" at startup, under a supervisor that resumes
    When the program runs in fast mode with timeout 40 ms
    Then the run succeeds

  @obligation:invariant.ReactionsOfOneReactorRunInDeclarationOrder
  Scenario: invariant ReactionsOfOneReactorRunInDeclarationOrder — reactions of one reactor run in declaration order
    Given a reactor with three reactions on one timer that each append their number to a state
    When the program runs in fast mode with timeout 20 ms
    Then at every tag the three reactions ran in the order 1, 2, 3
    And the state lists 1, 2, 3 for each tag

  @obligation:invariant.LastWriteWins
  Scenario: invariant LastWriteWins — two reactions write one output: readers see the last write
    Given two reactions of one reactor that write 1 and then 2 to one output, read by a parent
    When the program runs in fast mode with timeout 3 s
    Then the run writes 2 to port "main.seen" at the tags (0 s, 0)

  @obligation:invariant.LastWriteWins
  Scenario: invariant LastWriteWins — three reactions write one output: readers see the write with the largest position
    Given three reactions of one reactor that write 1, 2 and then 3 to one output, read by a parent
    When the program runs in fast mode with timeout 3 s
    Then the run writes 3 to port "main.seen" at the tags (0 s, 0)

  @obligation:invariant.ReactionRunsAtMostOncePerTag
  Scenario: invariant ReactionRunsAtMostOncePerTag — two timers present at one tag run their reaction once (LF DoubleTrigger.lf)
    Given one reaction triggered by two timers that both fire at startup
    When the program runs in fast mode with timeout 1 s
    Then the reaction "both" runs once at each of the tags (0 s, 0)
    And the run writes 1 to port "main.out" at the tags (0 s, 0)

  @obligation:invariant.ReactionRunsAtMostOncePerTag
  Scenario: invariant ReactionRunsAtMostOncePerTag — two inputs present at one tag run their reaction once, with both values (LF DoubleReaction.lf)
    Given two clocks connected to the two inputs of one reaction
    When the program runs in fast mode with timeout 3 s
    Then the reaction "sum" runs once at each of the tags (0 s, 0), (1 s, 0), (2 s, 0), (3 s, 0)
    And the run writes 2, 4, 6, 8 to port "main.d.out" at the tags (0 s, 0), (1 s, 0), (2 s, 0), (3 s, 0)

  @obligation:invariant.ReactionRunsAtMostOncePerTag @obligation:rule-success.ReactionTriggered
  Scenario: invariant ReactionRunsAtMostOncePerTag — inputs at two microsteps of one time are two tags: two runs, each with one input (LF Microsteps.lf)
    Given one reaction triggered by two inputs, set at startup and one microstep later
    When the program runs in fast mode with timeout 1 s
    Then the reaction "sum" runs once at each of the tags (0 s, 0), (0 s, 1)
    And the run writes 1, 10 to port "main.d.out" at the tags (0 s, 0), (0 s, 1)

  @obligation:invariant.PureReactionsEqualImperativeOnes
  Scenario: invariant PureReactionsEqualImperativeOnes — a doubler that counts in its state gives the values of a stateless one
    Given a counter connected to a pure doubler
    When the program runs in fast mode with timeout 3 s
    Then the run writes 2, 4, 6, 8 to port "main.d.out" at the tags (0 s, 0), (1 s, 0), (2 s, 0), (3 s, 0)
    And a counter connected to a stateless doubler writes the same values at the same tags
