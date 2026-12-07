Feature: Safe DSL
  A reactor written in Safe Scala extends `reactors.safe.SafeReactor`. The compiler rejects
  misuse: an undeclared effect, an undeclared read, the state of another reactor, a context or
  handle kept after the reaction, hidden state, I/O, nondeterminism, and physical time in a
  logical reaction. At run time every context, also of a
  core reactor, closes when its reaction ends.
  Spec: specs/033-safe-dsl.allium. Document: docs/features/033-safe-dsl.md.

  @obligation:rule-success.ContextClosedAfterReaction @obligation:rule-entity-creation.ContextClosedAfterReaction.1
  Scenario: rule ContextClosedAfterReaction — a context kept after its reaction fails when it is used
    Given a core reactor that keeps the context of its startup reaction and writes through it at 1 ms
    When the program runs in fast mode with timeout 5 ms
    Then the run fails with an error that mentions "reaction context used after its reaction"

  @obligation:rule-failure.ContextClosedAfterReaction.1
  Scenario: rule ContextClosedAfterReaction — the context of the running reaction works
    Given a core reactor that writes through the context of its own reaction at 1 ms
    When the program runs in fast mode with timeout 5 ms
    Then the run succeeds

  @obligation:rule-success.SafeReactorAccepted @obligation:rule-entity-creation.SafeReactorAccepted.1
  Scenario: rule SafeReactorAccepted — a safe reactor with state, declared effects and a physical reaction compiles
    Given the safe source:
      """
      class Doubler extends SafeReactor:
        val in = input[Int]
        val out = output[Int]
        val count = state(0)
        reaction(in).effects(out) {
          count.update(_ + 1)
          out.set(in.get * 2)
        }

      class Sensor extends SafeReactor:
        val a = physicalAction[Int]()
        val lag = output[Long]
        physicalReaction(a).effects(lag) { lag.set(physicalNow - physicalTime) }
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.SafeReactorAccepted
  Scenario: rule SafeReactorAccepted — banks, multiports, watchdogs, supervisors, enclaves and mutations compile
    Given the safe source:
      """
      import reactors.safe.time.*
      import reactors.safe.supervision.*
      import reactors.safe.mutations

      class Gen(i: Int) extends SafeReactor:
        val out = output[Int]
        val alarm = logicalAction[Int]()
        val dog = watchdog(10.ms).effects(alarm) { alarm.schedule(1) }
        reaction(startup).effects(out, dog) {
          out.set(i)
          dog.start()
        }

      class Sum extends SafeReactor:
        val in = multiInput[Int](3)
        val total = output[Int]
        reaction(in).effects(total) { total.set(in.values.flatten.sum) }

      class Top extends SafeReactor:
        val gens = bank(3)(i => Gen(i))
        val sum = enclave(Sum())
        val s = supervise(oneForOne.on(Crashed, Restart), sum)
        connect(gens.ports(_.out), sum.in)
        mutation(s.faults) { mutations.delete(sum) }
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-failure.SafeReactorAccepted.1
  Scenario: rule SafeReactorAccepted — a source outside the safe subset is not accepted
    Given the safe source:
      """
      class Shouter extends SafeReactor:
        val in = input[Int]
        reaction(in) { println("now") }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "from safe code"

  @obligation:rule-failure.UndeclaredEffectRejected.1
  Scenario: rule UndeclaredEffectRejected — the safe doubler, which keeps to the rule, compiles
    Given the safe doubler source
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-failure.LeakRejected.1
  Scenario: rule LeakRejected — the safe doubler, which keeps to the rule, compiles
    Given the safe doubler source
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-failure.HiddenStateRejected.1
  Scenario: rule HiddenStateRejected — the safe doubler, which keeps to the rule, compiles
    Given the safe doubler source
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-failure.UnsafeOperationRejected.1
  Scenario: rule UnsafeOperationRejected — the safe doubler, which keeps to the rule, compiles
    Given the safe doubler source
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-failure.NondeterminismRejected.1
  Scenario: rule NondeterminismRejected — the safe doubler, which keeps to the rule, compiles
    Given the safe doubler source
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-failure.UndeclaredReadRejected.1
  Scenario: rule UndeclaredReadRejected — the safe doubler, which keeps to the rule, compiles
    Given the safe doubler source
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-failure.ForeignStateRejected.1
  Scenario: rule ForeignStateRejected — the safe doubler, which keeps to the rule, compiles
    Given the safe doubler source
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-failure.PhysicalTimeOnlyInPhysicalReactions.1
  Scenario: rule PhysicalTimeOnlyInPhysicalReactions — the safe doubler, which keeps to the rule, compiles
    Given the safe doubler source
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.HiddenStateRejected @obligation:rule-entity-creation.HiddenStateRejected.1
  Scenario: rule HiddenStateRejected — a var in a safe reactor does not compile
    Given the safe source:
      """
      class Counter extends SafeReactor:
        val in = input[Int]
        var n = 0
        reaction(in) { n += 1 }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Mutable variable n"

  @obligation:rule-success.HiddenStateRejected
  Scenario: rule HiddenStateRejected — a safe reactor cannot hold a mutable object, so two reactors cannot share one
    Given the safe source:
      """
      class Cnt extends caps.Mutable:
        var n = 0
        update def inc(): Unit = n += 1

      class Holder(c: Cnt^) extends SafeReactor:
        val t = timer()
        reaction(t) { c.inc() }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "self type of class Holder"

  @obligation:rule-success.UndeclaredEffectRejected @obligation:rule-entity-creation.UndeclaredEffectRejected.1
  Scenario: rule UndeclaredEffectRejected — a write to a port that is not a declared effect does not compile
    Given the safe source:
      """
      class Undeclared extends SafeReactor:
        val in = input[Int]
        val out = output[Int]
        reaction(in) { out.set(1) }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "No given instance of type reactors.safe.Handle"

  @obligation:rule-success.LeakRejected @obligation:rule-entity-creation.LeakRejected.1
  Scenario: rule LeakRejected — the context cannot be kept in a state
    Given the safe source:
      """
      class LeakCtx extends SafeReactor:
        val in = input[Int]
        val box: State[Option[Ctx]] = state(None)
        reaction(in) { box.set(Some(summon[Ctx])) }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "cannot flow"

  @obligation:rule-success.LeakRejected
  Scenario: rule LeakRejected — a closure that writes a port cannot be kept in a state
    Given the safe source:
      """
      class LeakClosure extends SafeReactor:
        val in = input[Int]
        val out = output[Int]
        val later: State[Option[() -> Unit]] = state(None)
        reaction(in).effects(out) { later.set(Some(() => out.set(1))) }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "cannot flow"

  @obligation:rule-success.UnsafeOperationRejected @obligation:rule-entity-creation.UnsafeOperationRejected.1
  Scenario: rule UnsafeOperationRejected — I/O in a reaction body does not compile
    Given the safe source:
      """
      class Printer extends SafeReactor:
        val in = input[Int]
        reaction(in) { println(in.get) }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "from safe code"

  @obligation:rule-success.UnsafeOperationRejected
  Scenario: rule UnsafeOperationRejected — a core reactor cannot be defined in safe code
    Given the safe source:
      """
      class Plain extends reactors.Reactor
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Cannot refer to class Reactor"

  @obligation:rule-success.NondeterminismRejected @obligation:rule-entity-creation.NondeterminismRejected.1
  Scenario: rule NondeterminismRejected — scala.util.Random in a reaction body does not compile
    Given the safe source:
      """
      class Dice extends SafeReactor:
        val t = timer()
        val out = output[Int]
        reaction(t).effects(out) { out.set(scala.util.Random.nextInt(6)) }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "nondeterministic reaction body"

  @obligation:rule-success.NondeterminismRejected
  Scenario: rule NondeterminismRejected — the physical clock of java.time in a reaction body does not compile
    Given the safe source:
      """
      class Clock extends SafeReactor:
        val t = timer()
        val out = output[Long]
        reaction(t).effects(out) { out.set(java.time.Instant.now().toEpochMilli) }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "reads the physical clock"

  @obligation:rule-success.PhysicalTimeOnlyInPhysicalReactions @obligation:rule-entity-creation.PhysicalTimeOnlyInPhysicalReactions.1
  Scenario: rule PhysicalTimeOnlyInPhysicalReactions — a timer reaction cannot read physical time
    Given the safe source:
      """
      class Clocked extends SafeReactor:
        val t = timer()
        val out = output[Long]
        reaction(t).effects(out) { out.set(physicalNow) }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "PhysicalCtx"

  @obligation:rule-success.UndeclaredReadRejected @obligation:rule-entity-creation.UndeclaredReadRejected.1
  Scenario: rule UndeclaredReadRejected — a read of a port that is not a trigger, a source or an effect does not compile
    Given the safe source:
      """
      class Reader extends SafeReactor:
        val a = input[Int]
        val b = input[Int]
        val out = output[Int]
        reaction(a).effects(out) { out.set(a.get + b.get) }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "undeclared read: the reaction reads b"

  @obligation:rule-success.UndeclaredReadRejected
  Scenario: rule UndeclaredReadRejected — a watchdog handler cannot read a port
    Given the safe source:
      """
      import reactors.safe.time.*
      class Dog extends SafeReactor:
        val in = input[Int]
        val n = state(0)
        val w = watchdog(1.ms) { n.set(in.get) }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "undeclared read: the reaction reads in"

  @obligation:rule-success.ForeignStateRejected @obligation:rule-entity-creation.ForeignStateRejected.1
  Scenario: rule ForeignStateRejected — a reaction cannot update the state of a child
    Given the safe source:
      """
      class Inner extends SafeReactor:
        val count = state(0)

      class Outer extends SafeReactor:
        val c = child(Inner())
        val t = timer()
        reaction(t) { c.count.update(_ + 1) }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "state of another reactor: c.count"

  @obligation:rule-success.CoreLeakRejected @obligation:rule-entity-creation.CoreLeakRejected.1
  Scenario: rule CoreLeakRejected — a capture-checked core reactor cannot keep its context in a state
    Given the capture-checked core source:
      """
      class Keep extends Reactor:
        val in = input[Int]
        val box = state[Option[ReactionContext]](None)
        reaction(in) { box.set(Some(summon[ReactionContext])) }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "cannot flow"

  @obligation:rule-success.CoreLeakRejected
  Scenario: rule CoreLeakRejected — a capture-checked core reactor cannot keep a closure that writes a port
    Given the capture-checked core source:
      """
      class Later extends Reactor:
        val in = input[Int]
        val out = output[Int]
        val later = state[Option[() -> Unit]](None)
        reaction(in).effects(out) { later.set(Some(() => out.set(1))) }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "cannot flow"

  @obligation:rule-failure.CoreLeakRejected.1
  Scenario: rule CoreLeakRejected — a capture-checked core reactor that keeps to the rule compiles
    Given the capture-checked core source:
      """
      class Doubler extends Reactor:
        val in = input[Int]
        val out = output[Int]
        val n = state(0)
        reaction(in).effects(out) {
          n.update(_ + 1)
          out.set(in.get * 2)
        }
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:invariant.SafeReactorRunsLikeCore
  Scenario: invariant SafeReactorRunsLikeCore — a safe reactor gives the trace of the same core reactor
    Then the safe counter and the core counter give the same trace with timeout 5 ms

  @obligation:invariant.SafeReactorRunsLikeCore
  Scenario: invariant SafeReactorRunsLikeCore — a safe bank of generators into a multiport gives the trace of the same core program
    Then the safe fan-in and the core fan-in (bank, multiports) give the same trace with timeout 5 ms
