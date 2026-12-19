Feature: Mutations
  A mutation is a reaction that changes the structure of the program at run time: it creates and
  deletes child reactors, and adds and removes connections. It returns a pure description of the
  changes; the runtime applies them at the tag of the mutation, after the mutation's level.
  Spec: specs/012-mutations.allium. Document: docs/features/012-mutations.md.

  @obligation:rule-success.CreatedReactorStartsAtTag @obligation:rule-entity-creation.CreatedReactorStartsAtTag.1
  Scenario: rule CreatedReactorStartsAtTag — a created reactor runs startup at the creation tag, after the mutation
    Given the mutation program "a spawner that creates a worker every 10 ms"
    When the program runs in fast mode with timeout 25 ms
    Then the reactions run in this order, ignoring shutdown
      | time  | reaction           |
      | 0 ms  | main.reaction_1    |
      | 0 ms  | main.w0.reaction_1 |
      | 10 ms | main.reaction_1    |
      | 10 ms | main.w1.reaction_1 |
      | 20 ms | main.reaction_1    |
      | 20 ms | main.w2.reaction_1 |
    And port "main.w2.out" has the values "20 at 20 ms"
    And the program ends at 20 ms, microstep 1, where "main.w0, main.w1, main.w2" shut down

  @obligation:rule-failure.CreatedReactorStartsAtTag.1
  Scenario: rule CreatedReactorStartsAtTag — a child name can be used only once
    Given the mutation program "a mutation that creates two children with the same name"
    When the program runs in fast mode with timeout 10 ms
    Then the mutation is rejected with an error containing "main already has a child w"

  @obligation:rule-success.DeletedReactorShutsDown
  Scenario: rule DeletedReactorShutsDown — a deleted reactor runs shutdown at the deletion tag and is gone after it
    Given the mutation program "a spawner that creates a worker every 10 ms and deletes the previous one"
    When the program runs in fast mode with timeout 25 ms
    # w0 and w1 are deleted at (10 ms, 0) and (20 ms, 0); w2 shuts down with the program, which
    # starves after its last event (20 ms, 0): the timer event at 30 ms is past the timeout.
    Then the shutdown reactions run at
      | time  | microstep | reaction           |
      | 10 ms | 0         | main.w0.reaction_3 |
      | 20 ms | 0         | main.w1.reaction_3 |
      | 20 ms | 1         | main.w2.reaction_3 |
    And "main.w0" does not react after 10 ms

  @obligation:rule-success.DeletedReactorShutsDown
  Scenario: rule DeletedReactorShutsDown — deletion is recursive: the reactors inside a deleted child shut down at the same tag (thesis Algorithm 6)
    Given the mutation program "a mutation that deletes at 10 ms a child that contains a worker"
    When the program runs in fast mode with timeout 40 ms
    Then the shutdown reactions run at
      | time  | microstep | reaction            |
      | 10 ms | 0         | main.h.on_shutdown  |
      | 10 ms | 0         | main.h.w.reaction_3 |
    And "main.h" does not react after 10 ms

  @obligation:rule-failure.DeletedReactorShutsDown.1
  Scenario: rule DeletedReactorShutsDown — a mutation can delete only its own children
    Given the mutation program "a mutation that deletes a reactor inside a child"
    When the program runs in fast mode with timeout 10 ms
    Then the mutation is rejected with an error containing "main.h.w is not a child of main outside a bank"

  @obligation:rule-failure.DeletedReactorShutsDown.2
  Scenario: rule DeletedReactorShutsDown — a member of a bank cannot be deleted
    Given the mutation program "a mutation that deletes a member of a bank"
    When the program runs in fast mode with timeout 10 ms
    Then the mutation is rejected with an error containing "main.b[0] is not a child of main outside a bank"

  @obligation:rule-success.ConnectionAdded @obligation:invariant.StateSurvivesReassembly
  Scenario: rule ConnectionAdded — a new connection carries a value already present at the tag
    Given the mutation program "a reactor that connects its input to a worker it creates on its first input"
    When the program runs in fast mode with timeout 25 ms
    Then port "main.l.w.out" has the values "1000 at 0 ms, 101 at 0 ms, 102 at 10 ms, 103 at 20 ms"

  @obligation:rule-failure.ConnectionAdded.1
  Scenario: rule ConnectionAdded — in a dynamic mutation, an own output as destination must be a declared effect
    Given the mutation program "a mutation that connects a new worker to an own output it does not declare"
    When the program runs in fast mode with timeout 10 ms
    Then the mutation is rejected with an error containing "not among its effects"

  @obligation:rule-failure.ConnectionAdded.2
  Scenario: rule ConnectionAdded — a connection that closes a causality loop is rejected
    Given the mutation program "a mutation that connects a new worker's output to its own input"
    When the program runs in fast mode with timeout 10 ms
    Then the mutation is rejected with an error containing "causality loop"

  @obligation:rule-failure.ConnectionAdded.3
  Scenario: rule ConnectionAdded — a port takes only one source
    Given the mutation program "a mutation that connects a second source to a worker's input"
    When the program runs in fast mode with timeout 10 ms
    Then the mutation is rejected with an error containing "port main.s.in has 2 sources"

  @obligation:rule-success.ConnectionRemoved
  Scenario: rule ConnectionRemoved — connect at startup, disconnect later
    Given the mutation program "a reactor that connects a ticker to a new worker at startup and disconnects it at 20 ms"
    When the program runs in fast mode with timeout 45 ms
    Then port "main.w.out" has the values "10 at 0 ms, 2 at 0 ms, 3 at 10 ms"

  @obligation:rule-failure.ConnectionRemoved.1
  Scenario: rule ConnectionRemoved — only an existing connection can be removed
    Given the mutation program "a mutation that disconnects a connection that does not exist"
    When the program runs in fast mode with timeout 10 ms
    Then the mutation is rejected with an error containing "to remove"

  @obligation:invariant.MutationsBeforeContainedReactions
  Scenario: invariant MutationsBeforeContainedReactions — a mutation comes before the reactions it contains
    Given the mutation program "a reactor that connects a ticker to a new worker at startup and disconnects it at 20 ms"
    Then every mutation has a lower level than each reaction of its reactor and of the reactors inside it

  @obligation:invariant.MutationsBeforeContainedReactions
  Scenario: invariant MutationsBeforeContainedReactions — a mutation triggered by a contained reactor's output is a causality loop
    Given a mutation triggered by an output of a contained reactor
    When the program runs in fast mode with timeout 10 ms
    Then the mutation is rejected with an error containing "causality loop"

  @obligation:invariant.WorkersDoNotChangeTrace
  Scenario: invariant WorkersDoNotChangeTrace — for any sequence of structural changes, parallel workers give the trace of one worker
    Then for any sequence of creates, connects, disconnects and deletes, a run with 2, 4 or 8 workers gives the trace of one worker

  @obligation:invariant.WorkersDoNotChangeTrace
  Scenario: invariant WorkersDoNotChangeTrace — the sieve of Eratosthenes grows a filter per prime, with the same trace on 4 workers
    Given the mutation program "the sieve of Eratosthenes that adds a filter per prime"
    When the program runs in fast mode with timeout 60 ms
    Then the found primes are "2, 3, 5, 7, 11, 13, 17, 19, 23, 29, 31, 37, 41, 43, 47, 53, 59, 61"
    And a fast run with timeout 60 ms and 4 workers gives the same trace

  @obligation:rule-success.RequestSpawnsResponder @obligation:rule-failure.RequestWaits.1
  Scenario: rule RequestSpawnsResponder, RequestWaits — a request to a bank with a free slot starts a responder at once
    # 0 ms: 3 -> slot 0 (answers at 3 ms). 1 ms: 0 -> slot 1, answers at once.
    Given a dynamic bank of capacity 2 that receives the requests "3, 0", one per ms
    When the program runs in fast mode with timeout 30 ms
    Then the dynamic bank answers
      | time | microstep | responses |
      | 1 ms | 0         | 0         |
      | 3 ms | 0         | 6         |

  @obligation:rule-failure.ResponderReleasesSlot.1
  Scenario: rule ResponderReleasesSlot — an answer with no waiting request starts no responder
    Given a dynamic bank of capacity 2 that receives the requests "3, 0", one per ms
    When the program runs in fast mode with timeout 30 ms
    Then the dynamic bank starts 2 responders

  @obligation:rule-success.RequestWaits @obligation:rule-failure.RequestSpawnsResponder.1
  @obligation:rule-success.ResponderReleasesSlot
  Scenario: rule RequestWaits, RequestSpawnsResponder, ResponderReleasesSlot — a request to a full bank waits and starts one microstep after a slot is free
    # 0 ms: 2 -> the one slot (answers at 2 ms). 1 ms: 0 waits. 2 ms: the slot answers 4; 0 starts
    # at (2 ms, 1) and answers at once.
    Given a dynamic bank of capacity 1 that receives the requests "2, 0", one per ms
    When the program runs in fast mode with timeout 30 ms
    Then the dynamic bank answers
      | time | microstep | responses |
      | 2 ms | 0         | 4         |
      | 2 ms | 1         | 0         |
    And the dynamic bank starts 2 responders

  @obligation:invariant.AtMostCapacity
  Scenario: invariant AtMostCapacity — a dynamic bank serves requests within its capacity, in FIFO order
    # 0 ms: 3 -> slot 0 (answers at 3 ms). 1 ms: 0 -> slot 1, answers at once; slot 1 is free at
    # (1 ms, 1). 2 ms: 2 -> slot 1 (answers at 4 ms). 3 ms: 1 waits; slot 0 answers 6 and is freed;
    # 1 starts there at (3 ms, 1) and answers at 4 ms. 4 ms: 0 waits; slots 0 and 1 answer 2 and 4;
    # 0 starts at (4 ms, 1) and answers at once. 5 ms: 4 -> slot 0 (answers at 9 ms).
    # 6 ms: 0 -> slot 1, answers at once.
    Given the mutation program "a dynamic bank of capacity 2 that receives the requests 3, 0, 2, 1, 0, 4, 0, one per ms"
    When the program runs in fast mode with timeout 30 ms
    Then the dynamic bank answers
      | time | microstep | responses |
      | 1 ms | 0         | 0         |
      | 3 ms | 0         | 6         |
      | 4 ms | 0         | 2, 4      |
      | 4 ms | 1         | 0         |
      | 6 ms | 0         | 0         |
      | 9 ms | 0         | 8         |
    And at most 2 responders of the dynamic bank are alive at any tag
    And a fast run with timeout 30 ms and 4 workers gives the same trace

  @obligation:invariant.IncrementalLevelsEqualFull
  Scenario: invariant IncrementalLevelsEqualFull — for any graph and change, the incremental update equals a full rebuild
    Then for any graph and change, the incremental level update equals a full rebuild

  @obligation:invariant.UnreachableLevelsUntouched
  Scenario: invariant UnreachableLevelsUntouched — for any graph and change, unreachable nodes keep their levels
    Then for any graph and change, nodes the change cannot reach keep their levels and every edge respects the levels

  @obligation:invariant.ReassembleEqualsAssemble
  Scenario: invariant ReassembleEqualsAssemble — for any sequence of structural changes, reassembly equals a full assembly
    Then for any sequence of creates, connects, disconnects and deletes, reassembly equals a full assembly

  @obligation:rule-success.StaticMutationChangesDeclared @obligation:rule-entity-creation.StaticMutationChangesDeclared.1
  Scenario: rule StaticMutationChangesDeclared — a static mutation that connects a new worker to an own output it does not declare does not compile
    Given the capture-checked source:
      """
      final class Worker(val i: Int) extends Reactor:
        val in = input[Int]
        val out = output[Int]
        reaction(in).effects(out)(out.set(in.get))

      final class Undeclared extends Reactor:
        val out: Output[Int]^ = output[Int]
        mutation(startup) {
          val w = Mut.create("w", Worker(1))
          Mut.connect(w.out, out)
        }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Undeclared.this.out.rd` is not included in the allowed capture set"

  @obligation:rule-success.StaticMutationChangesDeclared
  Scenario: rule StaticMutationChangesDeclared — a static mutation must declare the child port it connects (stricter than the run-time rule)
    Given the capture-checked source:
      """
      final class Worker(val i: Int) extends Reactor:
        val in = input[Int]
        val out = output[Int]
        reaction(in).effects(out)(out.set(in.get))

      final class R extends Reactor:
        val w0: Worker^ = child(Worker(0))
        mutation(startup) {
          val w = Mut.create("w", Worker(1))
          Mut.connect(w0.out, w.in)
        }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Reference `R.this.w0.out.rd` is not included in the allowed capture set {R.this.startup.rd}"

  @obligation:rule-failure.StaticMutationChangesDeclared.1 @obligation:rule-failure.DeletedReactorConsumed.2
  Scenario: rule StaticMutationChangesDeclared, DeletedReactorConsumed — a mutation that declares what it changes, wires a created reactor and deletes it last compiles
    Given the separation-checked source:
      """
      final class Worker(val i: Int) extends Reactor:
        val in = input[Int]
        val out = output[Int]
        reaction(in).effects(out)(out.set(in.get))

      final class R extends Reactor:
        val w0: Worker^ = child(Worker(0))
        val old: Worker^ = child(Worker(9))
        val out: Output[Int]^ = output[Int]
        mutation(startup).effects(out).changes(w0.out, old) {
          val w = Mut.create("w", Worker(1))
          Mut.connect(w0.out, w.in)
          Mut.connect(w.out, out)
          Mut.deleteChild(old)
          Mut.delete(w)
        }
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.DeletedReactorConsumed @obligation:rule-entity-creation.DeletedReactorConsumed.1
  Scenario: rule DeletedReactorConsumed — a deleted reactor cannot be used afterwards
    Given the separation-checked source:
      """
      final class Worker(val i: Int) extends Reactor:
        val in = input[Int]
        val out = output[Int]
        reaction(in).effects(out)(out.set(in.get))

      final class R extends Reactor:
        val w0: Worker^ = child(Worker(0))
        mutation(startup).changes(w0.out) {
          val w = Mut.create("w", Worker(1))
          Mut.delete(w)
          Mut.connect(w0.out, w.in)
        }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Illegal access to w.in.rd, which was passed as a consume parameter to method delete"

  @obligation:rule-failure.DeletedReactorConsumed.1
  Scenario: rule DeletedReactorConsumed — without separation checking, a use after delete compiles
    Given the capture-checked source:
      """
      final class Worker(val i: Int) extends Reactor:
        val in = input[Int]
        val out = output[Int]
        reaction(in).effects(out)(out.set(in.get))

      final class R extends Reactor:
        val w0: Worker^ = child(Worker(0))
        mutation(startup).changes(w0.out) {
          val w = Mut.create("w", Worker(1))
          Mut.delete(w)
          Mut.connect(w0.out, w.in)
        }
      """
    When the source is compiled
    Then it compiles without errors
