Feature: Determinism
  A run shows its canonical trace: the tags in order and, at each tag, the set of executed
  reactions with the values they wrote. It depends only on the program and its inputs: not on the
  worker count, the schedule, the duration of reaction bodies, the runtime family or the latency
  of the transport. A mutant scheduler that ignores the precedence graph must fail these checks.
  Spec: specs/029-determinism.allium. Document: docs/features/029-determinism.md.

  @obligation:rule-success.RunObserved @obligation:rule-entity-creation.RunObserved.1
  Scenario: rule RunObserved — the observation lists each tag, each reaction and its writes, then the final tag (the queue is empty after (0, 0))
    Given two reactors that each write a value at startup
    When the program runs in fast mode with timeout 1 ms
    Then the observation of the run is:
      """
      (0, 0) main.a.reaction_1 [main.a.out=1]
      (0, 0) main.b.reaction_1 [main.b.out=2]
      final (0, 1)
      """
    And the raw trace of the run is in reaction order:
      """
      (0, 0) main.a.reaction_1 [main.a.out=1]
      (0, 0) main.b.reaction_1 [main.b.out=2]
      """

  @obligation:rule-success.IndependentReactionsCommute
  Scenario: rule IndependentReactionsCommute — independent reactions in another order give the same observation, not the same raw trace
    Given two reactors that each write a value at startup
    Then for seeds 0 to 20, any topological order gives the observation of the runtime, and some seed gives another raw trace

  @obligation:rule-success.IndependentReactionsCommute
  Scenario: rule IndependentReactionsCommute — for any network, any order that respects the precedence graph gives the reference trace (Lean swap lemma)
    Then for any network of up to 30 nodes and any seed, any topological order gives the trace of the reference simulator and of the runtime

  @obligation:rule-failure.IndependentReactionsCommute.1
  Scenario: rule IndependentReactionsCommute — an order that breaks the precedence graph can change the trace
    Given a writer and a reader that only uses the written value, both on one 1 ms timer
    Then some seed in 0 to 50 with 2 workers makes the precedence-ignoring mutant read an absent value

  @obligation:rule-success.MutantIsDetected @obligation:rule-entity-creation.MutantIsDetected.1
  Scenario: rule MutantIsDetected — the determinism check fails for a scheduler without levels
    Then for any network of up to 30 nodes, 2 to 8 workers and random body durations, the determinism check of the precedence-ignoring mutant fails

  @obligation:rule-success.MutantIsDetected
  Scenario: rule MutantIsDetected — the mutant is right with one worker: the worker count changes its trace
    Given a writer and a reader that only uses the written value, both on one 1 ms timer
    Then with 1 worker the precedence-ignoring mutant gives the runtime's observation for seeds 0 to 20
    And some seed in 0 to 50 with 2 workers makes the precedence-ignoring mutant read an absent value

  @obligation:rule-failure.MutantIsDetected.1
  Scenario: rule MutantIsDetected — the same check passes for the runtime's level-barrier policy
    Then for any network of up to 30 nodes, 2 to 8 workers and random body durations, the determinism check of the level-barrier policy passes

  @obligation:rule-success.LetOutputAtFixedDelay @obligation:rule-entity-creation.LetOutputAtFixedDelay.1
  Scenario: rule LetOutputAtFixedDelay — a task that takes 3 ms of each 10 ms period publishes exactly 10 ms after it reads (real time)
    When the example "LogicalExecutionTime" runs
    Then the example port "main.a.log" carries, at times in ms:
      | 10 | 10 |
      | 20 | 20 |
      | 30 | 30 |
      | 40 | 40 |

  @obligation:invariant.RepeatedRunsAgree
  Scenario: invariant RepeatedRunsAgree — repeated runs give one observation
    Then for any network of up to 30 nodes, three runs with 4 workers give one observation, and three runs with 1 worker give one raw trace

  @obligation:invariant.WorkerCountIrrelevant
  Scenario: invariant WorkerCountIrrelevant — real workers with random body delays give the observation of one worker
    Then for any network of up to 30 nodes and 1 to 8 workers, with random real body delays, the observation equals that of one worker

  @obligation:invariant.ScheduleAndBodyDelaysIrrelevant
  Scenario: invariant ScheduleAndBodyDelaysIrrelevant — the schedule seed and the body durations do not change the observation
    Then for any network of up to 30 nodes, 1 to 8 modelled workers and any seed, the level-barrier policy with random body durations gives the runtime's observation

  @obligation:invariant.TraceEqualsReferenceSemantics
  Scenario: invariant TraceEqualsReferenceSemantics — for any network of up to 30 nodes, the run equals the reference simulator
    Then for any network of up to 30 nodes, every node of the run fires as in the reference simulator

  @obligation:invariant.TransportJitterIrrelevant
  Scenario Outline: invariant TransportJitterIrrelevant — random transport latency does not change a federated run (<coordination>)
    Then for any network of up to 6 nodes, one federate per node with <coordination> coordination and 0 to 500 µs of random transport latency per frame, the merged run fires as in the reference simulator

    Examples:
      | coordination  |
      | decentralized |
      | centralized   |

  @obligation:invariant.PlacementIrrelevant
  Scenario: invariant PlacementIrrelevant — an enclave per node gives the trace of one program
    Then for any network of up to 12 nodes with each node in its own enclave, 1 to 4 workers and random real body delays, every node fires as in the reference simulator

  @obligation:invariant.PlacementIrrelevant
  Scenario: invariant PlacementIrrelevant — two messages of one link that land on one tag (after > 0 drops the microstep) pile up as in one program
    Given the federation whose link n3 -> n2 after 11 ms carries two messages for the tag (14 ms, 0)
    Then with decentralized and with centralized coordination and 0 to 500 µs of random transport latency, 20 runs each fire as in the reference simulator

  # Scenarios tagged @cross need both families in one JVM: the crosscheck module runs them.
  @cross @obligation:invariant.FamiliesAgree
  Scenario: invariant FamiliesAgree — for any network, Typelevel and ZIO give the same observation
    Then for any network of up to 30 nodes and 1 to 8 workers, Typelevel and ZIO give the same observation
