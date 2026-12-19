Feature: Safe DSL
  The capability DSL (reactors.cap) rejects misuse at compile time: an undeclared effect, an
  undeclared read, the state of another reactor, a context kept after the reaction or handed to
  another thread, nondeterminism, physical time in a logical reaction, and a watchdog handler that
  names a non-action effect or uses a deadline. In safe mode (every generated LF file) it also
  rejects I/O. Connections have typed ends (value type); the assembly checks direction and level.
  At run time every context closes when its reaction ends, and the engine checks the effects of
  dynamic reactions, which the compiler cannot see.
  Spec: specs/034-safe-dsl.allium. Document: docs/features/034-safe-dsl.md.

  @obligation:rule-success.ContextClosedAfterReaction @obligation:rule-entity-creation.ContextClosedAfterReaction.1
  Scenario: rule ContextClosedAfterReaction — a closure over a context, kept after its reaction (no capture checking), fails when it is called
    Given a reactor that keeps a closure over the context of its startup reaction and calls it at 1 ms
    When the program runs in fast mode with timeout 5 ms
    Then the run fails with an error that mentions "reaction context used after its reaction"

  @obligation:rule-failure.ContextClosedAfterReaction.1
  Scenario: rule ContextClosedAfterReaction — the context of the running reaction works
    Given a reactor that writes through the context of its own reaction at 1 ms
    When the program runs in fast mode with timeout 5 ms
    Then the run succeeds

  @obligation:rule-success.DynamicEffectsCheckedAtRunTime @obligation:rule-entity-creation.DynamicEffectsCheckedAtRunTime.1
  Scenario: rule DynamicEffectsCheckedAtRunTime — a write that the dynamic effect list does not declare fails the run
    Given a reactor whose startup reaction has an empty dynamic effect list and writes its output
    When the program runs in fast mode with timeout 5 ms
    Then the run fails with an error that mentions "not among its effects"

  @obligation:rule-failure.DynamicEffectsCheckedAtRunTime.1
  Scenario: rule DynamicEffectsCheckedAtRunTime — a write that the dynamic effect list declares works
    Given a reactor whose startup reaction declares its output in a dynamic effect list and writes it
    When the program runs in fast mode with timeout 5 ms
    Then the run succeeds

  @obligation:rule-success.SafeSourceAccepted @obligation:rule-entity-creation.SafeSourceAccepted.1
  Scenario: rule SafeSourceAccepted — a reactor with state, declared effects and a physical reaction compiles in safe mode
    Given the safe source:
      """
      class Doubler extends Reactor:
        val in = input[Int]
        val out = output[Int]
        val count = state(0)
        reaction(in).effects(out).writes(count) {
          count.update(_ + 1)
          out.set(in.get * 2)
        }

      class Sensor extends Reactor:
        val a = physicalAction[Int]()
        val lag = output[Duration]
        physicalReaction(a).effects(lag)(lag.set(physicalNow - physicalTime))
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.SafeSourceAccepted
  Scenario: rule SafeSourceAccepted — banks, multiports, watchdogs, supervisors, enclaves and mutations compile in safe mode
    Given the safe source:
      """
      class Gen(i: Int) extends Reactor:
        val out = output[Int]
        val alarm = logicalAction[Int]()
        val dog = watchdog(10.ms).effects(alarm)(alarm.schedule(1))
        reaction(startup).effects(out, dog) {
          out.set(i)
          dog.start()
        }

      class Sum extends Reactor:
        val in = multiInput[Int](3)
        val total = output[Int]
        reaction(in).effects(total)(total.set(in.values.flatten.sum))

      class Top extends Reactor:
        val gens: Bank^ = bank(3)(i => Gen(i))
        val sum: Sum^ = enclave(Sum())
        val s: Supervisor^ = supervise(Strategy.oneForOne.on(FaultKind.Crashed, Directive.Restart), sum)
        connect(gens.outputs[Gen](_.out), sum.in)
        mutation(s.faults).changes(sum)(Mut.deleteChild(sum))
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-failure.SafeSourceAccepted.1
  Scenario: rule SafeSourceAccepted — a source outside the safe subset is not accepted
    Given the safe source:
      """
      class Shouter extends Reactor:
        val in = input[Int]
        reaction(in)(println("now"))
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

  @obligation:rule-success.UndeclaredEffectRejected @obligation:rule-entity-creation.UndeclaredEffectRejected.1
  Scenario: rule UndeclaredEffectRejected — a write to a port that is not a declared effect does not compile
    Given the capture-checked source:
      """
      class Undeclared extends Reactor:
        val in = input[Int]
        val out = output[Int]
        reaction(in)(out.set(1))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Reference `Undeclared.this.out` is not included in the allowed capture set"

  @obligation:rule-success.UndeclaredEffectRejected
  Scenario: rule UndeclaredEffectRejected — a write to a port of another bank does not compile
    Given the capture-checked source:
      """
      class Node extends Reactor:
        val in = input[Int]

      class Top extends Reactor:
        val xs: Bank^ = bank(2)(_ => Node())
        val ys: Bank^ = bank(2)(_ => Node())
        val xin: MultiInput[Int]^ = xs.inputs[Node](_.in)
        val yin: MultiInput[Int]^ = ys.inputs[Node](_.in)
        reaction(startup).effects(xin)(yin.set(0, 1))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Reference `Top.this.yin` is not included in the allowed capture set"

  @obligation:rule-success.UndeclaredEffectRejected
  Scenario: rule UndeclaredEffectRejected — a watchdog that the reaction does not declare cannot be started
    Given the capture-checked source:
      """
      class Dog extends Reactor:
        val in = input[Int]
        val w = watchdog(1.ms)(())
        reaction(in)(w.start())
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Reference `Dog.this.w` is not included in the allowed capture set"

  @obligation:rule-success.LeakRejected @obligation:rule-entity-creation.LeakRejected.1
  Scenario: rule LeakRejected — a closure over the context cannot be kept in a state
    Given the safe source:
      """
      class LeakCtx extends Reactor:
        val in = input[Int]
        val box = state[Option[() -> Tag]](None)
        reaction(in).writes(box) {
          val c = summon[Ctx]
          box.set(Some(() => c.tag))
        }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "cannot flow into capture set"

  @obligation:rule-success.LeakRejected
  Scenario: rule LeakRejected — a closure that writes a port cannot be kept in a state
    Given the safe source:
      """
      class LeakClosure extends Reactor:
        val in = input[Int]
        val out = output[Int]
        val later = state[Option[() -> Unit]](None)
        reaction(in).effects(out).writes(later)(later.set(Some(() => out.set(1))))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "cannot flow into capture set"

  @obligation:rule-success.LeakRejected
  Scenario: rule LeakRejected — with capture checking only, a closure that writes a port cannot be kept in a state
    Given the capture-checked source:
      """
      class Keep extends Reactor:
        val in = input[Int]
        val kept = state[Option[() -> Unit]](None)
        val out = output[Int]
        reaction(in).effects(out).writes(kept) { kept.set(Some(() => out.set(1))) }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "cannot flow into capture set"

  @obligation:rule-success.ContextAsValueRejected @obligation:rule-entity-creation.ContextAsValueRejected.1
  Scenario: rule ContextAsValueRejected — without capture checking, the context of a dynamic reaction cannot be kept in a field
    Given the plain source:
      """
      class Keep extends Reactor:
        val in = input[Int]
        var kept: Option[Ctx] = None
        dynamicReaction().trigger(in) { kept = Some(summon[Ctx]) }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "reaction context used as a value"

  @obligation:rule-success.ContextAsValueRejected
  Scenario: rule ContextAsValueRejected — the context cannot be passed as an explicit argument
    Given the safe source:
      """
      object Pass:
        def show(c: Ctx): String = c.tag.toString

      class Pass extends Reactor:
        val in = input[Int]
        reaction(in) { val _ = Pass.show(summon[Ctx]) }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "reaction context used as a value"

  @obligation:rule-failure.ContextAsValueRejected.1
  Scenario: rule ContextAsValueRejected — the context as a using argument and as a receiver compiles, also in a dynamic reaction
    Given the plain source:
      """
      object Use:
        def twice(o: Output[Int], x: Int)(using Ctx): Unit = o.set(2 * x)

      class Use extends Reactor:
        val in = input[Int]
        val out = output[Int]
        dynamicReaction().trigger(in).effect(out) {
          List(1, 2).foreach(x => out.set(x))
          Use.twice(out, summon[Ctx].tag.microstep.toInt)
        }
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.ThreadHandOffRejected @obligation:rule-entity-creation.ThreadHandOffRejected.1
  Scenario: rule ThreadHandOffRejected — in safe mode a body cannot give a closure over the context to an executor
    Given the safe source:
      """
      class Spawn(ex: java.util.concurrent.Executor) extends Reactor:
        val in = input[Int]
        val out = output[Int]
        reaction(in).effects(out)(ex.execute(() => out.set(1)))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "runs code on another thread"

  @obligation:rule-success.ThreadHandOffRejected
  Scenario: rule ThreadHandOffRejected — with capture checking a body cannot start a Future
    Given the capture-checked source:
      """
      import scala.concurrent.*

      class Later(ec: ExecutionContext) extends Reactor:
        val in = input[Int]
        val out = output[Int]
        reaction(in).effects(out) { val _ = Future(out.set(1))(using ec) }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "runs code on another thread"

  @obligation:rule-failure.ThreadHandOffRejected.1
  Scenario: rule ThreadHandOffRejected — a reactor that holds an executor but does not use it in a body compiles
    Given the capture-checked source:
      """
      class Holder(ex: java.util.concurrent.Executor) extends Reactor:
        val in = input[Int]
        val out = output[Int]
        reaction(in).effects(out)(out.set(in.get))
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.WatchdogHandlerEffectNotActionRejected @obligation:rule-entity-creation.WatchdogHandlerEffectNotActionRejected.1
  Scenario: rule WatchdogHandlerEffectNotActionRejected — a watchdog handler cannot name a port as its effect
    Given the safe source:
      """
      class Dog extends Reactor:
        val out = output[Int]
        val w = watchdog(1.ms).effects(out)(out.set(1))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Required: reactors.cap.Action"

  @obligation:rule-success.WatchdogHandlerEffectNotActionRejected
  Scenario: rule WatchdogHandlerEffectNotActionRejected — a watchdog handler cannot name a mode transition as its effect
    Given the safe source:
      """
      class Dog extends Reactor:
        val m = mode
        val w = watchdog(1.ms).effects(m.reset)(m.reset.set())
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Required: reactors.cap.Action"

  @obligation:rule-failure.WatchdogHandlerEffectNotActionRejected.1
  Scenario: rule WatchdogHandlerEffectNotActionRejected — a watchdog handler that schedules its action, updates state and stops compiles
    Given the safe source:
      """
      class Dog extends Reactor:
        val a = logicalAction[Int]()
        val n = state(0)
        val w = watchdog(1.ms).effects(a).writes(n) {
          n.update(_ + 1)
          a.schedule(n.get)
          if (physicalNow - physicalTime).isPositive then requestStop()
        }
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.WatchdogHandlerDeadlineRejected @obligation:rule-entity-creation.WatchdogHandlerDeadlineRejected.1
  Scenario: rule WatchdogHandlerDeadlineRejected — a watchdog handler cannot update a deadline
    Given the safe source:
      """
      class Dog extends Reactor:
        val w = watchdog(1.ms)(updateDeadline(1.ms))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "a watchdog handler has none"

  @obligation:rule-failure.WatchdogHandlerDeadlineRejected.1
  Scenario: rule WatchdogHandlerDeadlineRejected — a deadline handler may update its deadline
    Given the safe source:
      """
      class Late extends Reactor:
        val in = input[Int]
        reaction(in)(()).deadline(1.ms)(updateDeadline(2.ms))
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.HiddenStateRejected @obligation:rule-entity-creation.HiddenStateRejected.1
  Scenario: rule HiddenStateRejected — a reaction cannot use a var of its reactor
    Given the safe source:
      """
      class Counter extends Reactor:
        val in = input[Int]
        var n = 0
        reaction(in) { n += 1 }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Reference `Counter.this` is not included in the allowed capture set"

  @obligation:rule-success.HiddenStateRejected
  Scenario: rule HiddenStateRejected — a reaction cannot use a mutable object that its reactor holds, so two reactors cannot share one
    Given the safe source:
      """
      class Cnt extends caps.Mutable:
        var n = 0
        update def inc(): Unit = n += 1

      class Holder(c: Cnt^) extends Reactor:
        val t = timer()
        reaction(t)(c.inc())
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Reference `Holder.this.c` is not included in the allowed capture set"

  @obligation:rule-success.UnsafeOperationRejected @obligation:rule-entity-creation.UnsafeOperationRejected.1
  Scenario: rule UnsafeOperationRejected — I/O in a reaction body does not compile in safe mode
    Given the safe source:
      """
      class Printer extends Reactor:
        val in = input[Int]
        reaction(in)(println(in.get))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "from safe code"

  @obligation:rule-success.UnsafeOperationRejected
  Scenario: rule UnsafeOperationRejected — a cast does not compile in safe mode
    Given the safe source:
      """
      class Caster extends Reactor:
        val in = input[Any]
        val out = output[Int]
        reaction(in).effects(out)(out.set(in.get.asInstanceOf[Int]))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "asInstanceOf"

  @obligation:rule-success.NondeterminismRejected @obligation:rule-entity-creation.NondeterminismRejected.1
  Scenario: rule NondeterminismRejected — scala.util.Random in a reaction body does not compile
    Given the safe source:
      """
      class Dice extends Reactor:
        val t = timer()
        val out = output[Int]
        reaction(t).effects(out)(out.set(scala.util.Random.nextInt(6)))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "nondeterministic reaction body"

  @obligation:rule-success.NondeterminismRejected
  Scenario: rule NondeterminismRejected — the physical clock of java.time in a reaction body does not compile
    Given the safe source:
      """
      class Clock extends Reactor:
        val t = timer()
        val out = output[Long]
        reaction(t).effects(out)(out.set(java.time.Instant.now().toEpochMilli))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "reads the physical clock"

  @obligation:rule-success.NondeterminismRejected
  Scenario: rule NondeterminismRejected — Thread.sleep in a reaction body does not compile, also outside safe mode
    Given the capture-checked source:
      """
      class Sleeper extends Reactor:
        val t = timer()
        reaction(t)(Thread.sleep(1))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "nondeterministic reaction body"

  @obligation:rule-success.PhysicalTimeOnlyInPhysicalReactions @obligation:rule-entity-creation.PhysicalTimeOnlyInPhysicalReactions.1
  Scenario: rule PhysicalTimeOnlyInPhysicalReactions — a timer reaction cannot read physical time
    Given the safe source:
      """
      class Clocked extends Reactor:
        val t = timer()
        val out = output[PhysicalTime]
        reaction(t).effects(out)(out.set(physicalNow))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "physical time needs `withPhysicalTime`"

  @obligation:rule-success.PhysicalTimeOnlyInPhysicalReactions
  Scenario: rule PhysicalTimeOnlyInPhysicalReactions — withPhysicalTime and handlers may sleep and read physical time
    Given the safe source:
      """
      class Busy extends Reactor:
        val t = timer()
        val out = output[PhysicalTime]
        val w = watchdog(1.ms)(sleep(1.ms))
        reaction(t).effects(out).withPhysicalTime {
          sleep(1.ms)
          out.set(physicalNow)
        }.deadline(1.ms)(out.set(physicalTime))
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.UndeclaredReadRejected @obligation:rule-entity-creation.UndeclaredReadRejected.1
  Scenario: rule UndeclaredReadRejected — a read of a port that is not a trigger, a source or an effect does not compile
    Given the safe source:
      """
      class Reader extends Reactor:
        val a = input[Int]
        val b = input[Int]
        val out = output[Int]
        reaction(a).effects(out)(out.set(a.get + b.get))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Reference `Reader.this.b.rd` is not included in the allowed capture set"

  @obligation:rule-success.UndeclaredReadRejected
  Scenario: rule UndeclaredReadRejected — a watchdog handler cannot read a port
    Given the safe source:
      """
      class Dog extends Reactor:
        val in = input[Int]
        val n = state(0)
        val w = watchdog(1.ms).writes(n)(n.set(in.get))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Reference `Dog.this.in.rd` is not included in the allowed capture set"

  @obligation:rule-success.ForeignStateRejected @obligation:rule-entity-creation.ForeignStateRejected.1
  Scenario: rule ForeignStateRejected — a reaction cannot update the state of a child
    Given the safe source:
      """
      class Inner extends Reactor:
        val count = state(0)

      class Outer extends Reactor:
        val c: Inner^ = child(Inner())
        val t = timer()
        reaction(t)(c.count.update(_ + 1))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Reference `Outer.this.c.count` is not included in the allowed capture set"

  @obligation:invariant.GeneratedCodeIsSafe
  Scenario: invariant GeneratedCodeIsSafe — every generated example file is compiled in safe mode
    Then every Scala file generated from the example LF files imports language.experimental.safe, separationChecking and saferExceptions

  @obligation:rule-success.ConnectionTypeMismatchRejected @obligation:rule-entity-creation.ConnectionTypeMismatchRejected.1
  Scenario: rule ConnectionTypeMismatchRejected — a connection from an Int output to a String input does not compile
    Given the safe source:
      """
      class Src extends Reactor:
        val out = output[Int]

      class Dst extends Reactor:
        val in = input[String]

      class Top extends Reactor:
        val s: Src^ = child(Src())
        val d: Dst^ = child(Dst())
        connect(s.out, d.in)
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Required: reactors.cap.Ports[Int]"

  @obligation:rule-failure.ConnectionTypeMismatchRejected.1
  Scenario: rule ConnectionTypeMismatchRejected — connections of matching types compile
    Given the safe source:
      """
      class Src extends Reactor:
        val out = output[Int]
        val many = multiOutput[Int](2)

      class Dst extends Reactor:
        val in = input[Int]
        val any = input[Any]
        val many = multiInput[Int](2)

      class Mid extends Reactor:
        val in = input[Int]
        val out = output[Int]
        val d: Dst^ = child(Dst())
        connect(in, d.in)
        connect(in, out)

      class Top extends Reactor:
        val s: Src^ = child(Src())
        val m: Mid^ = child(Mid())
        val x: Dst^ = child(Dst())
        val b: Bank^ = bank(2)(_ => Dst())
        connect(s.out, m.in, 1.ms)
        connect(s.out, x.any)
        connect(m.out, x.in)
        connect(s.many, b.inputs[Dst](_.many))
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.ConnectionLevelRejected @obligation:rule-entity-creation.ConnectionLevelRejected.1
  Scenario: rule ConnectionLevelRejected — a connection from an input of a child fails at assembly
    Given a top that connects the input of a child to the input of another child
    When the program is assembled
    Then the assembly fails with an error that mentions "cannot be a source here"

  @obligation:rule-success.ConnectionLevelRejected
  Scenario: rule ConnectionLevelRejected — a connection from the output of a grandchild skips a level and fails at assembly
    Given a top that connects the output of a grandchild to the input of a child
    When the program is assembled
    Then the assembly fails with an error that mentions "cannot be a source here"

  @obligation:rule-failure.ConnectionLevelRejected.1
  Scenario: rule ConnectionLevelRejected — connections that each span one level assemble
    Given a top whose connections each span one level of hierarchy
    When the program is assembled
    Then the assembly succeeds

  @obligation:rule-success.FederateConnectionRejected @obligation:rule-entity-creation.FederateConnectionRejected.1
  Scenario: rule FederateConnectionRejected — a plain connection between two federates fails at assembly
    Given a federation with a plain connection between the reactors of two federates
    When the program is assembled
    Then the assembly fails with an error that mentions "use `link`"

  @obligation:rule-failure.FederateConnectionRejected.1
  Scenario: rule FederateConnectionRejected — federates connected by link assemble
    Given a federation whose federates connect by link
    When the program is assembled
    Then the assembly succeeds

  @obligation:rule-success.ProgramFrozenByOf @obligation:rule-entity-creation.ProgramFrozenByOf.1
  Scenario: rule ProgramFrozenByOf — a second Program.of of one reactor does not compile
    Given the separation-checked source:
      """
      class R extends Reactor:
        val x: Output[Int]^ = output[Int]

      def build(): Unit =
        val main = R()
        val p = Program.of(main)
        val q = Program.of(main)
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Illegal access to (main : R^), which was passed as a consume parameter to method of"

  @obligation:rule-success.ProgramFrozenByOf
  Scenario: rule ProgramFrozenByOf — a reactor cannot be used after Program.of
    Given the separation-checked source:
      """
      class R extends Reactor:
        val x: Output[Int]^ = output[Int]

      def build(): Unit =
        val main = R()
        val p = Program.of(main)
        main.x
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Illegal access to (main.x : reactors.cap.Output[Int]^), which was passed as a consume parameter to method of"

  @obligation:rule-failure.ProgramFrozenByOf.1
  Scenario: rule ProgramFrozenByOf — without separation checking, a second Program.of compiles
    Given the capture-checked source:
      """
      class R extends Reactor:
        val x: Output[Int]^ = output[Int]

      def build(): Unit =
        val main = R()
        val p = Program.of(main)
        val q = Program.of(main)
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-failure.ProgramFrozenByOf.2
  Scenario: rule ProgramFrozenByOf — one Program.of per reactor compiles
    Given the separation-checked source:
      """
      class R extends Reactor:
        val x: Output[Int]^ = output[Int]

      def build(): (Program, Program) =
        (Program.of(R()), Program.of(R()))
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.ContextKindRejected @obligation:rule-entity-creation.ContextKindRejected.1
  Scenario: rule ContextKindRejected — a logical reaction cannot call a helper that needs a physical context
    Given the safe source:
      """
      def lag(using c: PhysicalCtx): Long = c.physicalTime.toNanos

      class K extends Reactor:
        val t: Timer^ = timer()
        val out: Output[Long]^ = output[Long]
        reaction(t).effects(out)(out.set(lag))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "that gives Context[reactors.cap.Physical]"

  @obligation:rule-success.ContextKindRejected
  Scenario: rule ContextKindRejected — a watchdog handler (clock context) cannot call a helper that needs a physical context
    Given the safe source:
      """
      def late(using c: PhysicalCtx): Long = c.physicalTime.toNanos

      class K extends Reactor:
        val n: State.Of[Long, this.type]^ = state(0L)
        val w: Watchdog^ = watchdog(3.ms).writes(n)(n.set(late))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "that gives Context[reactors.cap.Physical]"

  @obligation:rule-failure.ContextKindRejected.1
  Scenario: rule ContextKindRejected — helpers get a context of their kind or a stronger one
    Given the safe source:
      """
      def lag(using c: ClockCtx): Long = c.physicalTime.toNanos
      def late(using c: PhysicalCtx): Long = c.physicalTime.toNanos
      def now(using c: Ctx): Long = c.elapsed.toNanos

      class K extends Reactor:
        val t: Timer^ = timer()
        val out: Output[Long]^ = output[Long]
        val n: State.Of[Long, this.type]^ = state(0L)
        reaction(t).effects(out).withPhysicalTime(out.set(lag + late + now))
        val w: Watchdog^ = watchdog(3.ms).writes(n)(n.set(lag + now))
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.PhysicalTimeIsNotLogicalTime @obligation:rule-entity-creation.PhysicalTimeIsNotLogicalTime.1
  Scenario: rule PhysicalTimeIsNotLogicalTime — physical time minus a raw logical time does not compile
    Given the safe source:
      """
      class Lag extends Reactor:
        val t = timer()
        val out = output[Long]
        reaction(t).effects(out).withPhysicalTime(out.set(physicalNow - tag.time))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "value - is not a member of reactors.cap.PhysicalTime"

  @obligation:rule-failure.PhysicalTimeIsNotLogicalTime.1
  Scenario: rule PhysicalTimeIsNotLogicalTime — the lag of physical time behind a tag and physical durations compile
    Given the safe source:
      """
      class Lag extends Reactor:
        val t = timer()
        val lag = output[Duration]
        val took = output[Duration]
        reaction(t).effects(lag, took).withPhysicalTime {
          val start = physicalNow
          lag.set(start - tag)
          took.set(physicalNow - start)
        }
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.UndeclaredMutationEffectRejected @obligation:rule-entity-creation.UndeclaredMutationEffectRejected.1
  Scenario: rule UndeclaredMutationEffectRejected — a mutation that writes an undeclared port does not compile
    Given the safe source:
      """
      class Grower extends Reactor:
        val t = timer()
        val out = output[Int]
        val other = output[Int]
        mutation(t).effects(out)(other.set(1))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Reference `Grower.this.other` is not included in the allowed capture set"

  @obligation:rule-failure.UndeclaredMutationEffectRejected.1
  Scenario: rule UndeclaredMutationEffectRejected — a direct-style mutation with declared effects compiles
    Given the safe source:
      """
      class Worker extends Reactor:
        val out = output[Int]

      class Grower extends Reactor:
        val t = timer()
        val out = output[Int]
        val a = logicalAction[Int]()
        val n = state(0)
        mutation(t).effects(out, a).writes(n) {
          val w = Mut.create(s"w${n.get}", Worker())
          Mut.connect(w.out, out)
          out.set(1)
          n.set(n.get + 1)
          a.schedule(2)
        }
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.StructuralChangeOutsideMutationRejected @obligation:rule-entity-creation.StructuralChangeOutsideMutationRejected.1
  Scenario: rule StructuralChangeOutsideMutationRejected — a reaction that creates a reactor does not compile
    Given the safe source:
      """
      class Worker extends Reactor:
        val out = output[Int]

      class Grower extends Reactor:
        val t = timer()
        reaction(t) { val _ = Mut.create("w", Worker()) }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "this needs a mutation context"

  @obligation:rule-failure.StructuralChangeOutsideMutationRejected.1
  Scenario: rule StructuralChangeOutsideMutationRejected — a mutation that creates a reactor compiles
    Given the safe source:
      """
      class Worker extends Reactor:
        val out = output[Int]

      class Grower extends Reactor:
        val t = timer()
        mutation(t) { val _ = Mut.create("w", Worker()) }
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.ReceivedMessageIsReadOnly @obligation:rule-entity-creation.ReceivedMessageIsReadOnly.1
  Scenario: rule ReceivedMessageIsReadOnly — a reaction that changes a received array does not compile
    Given the separation-checked safe source:
      """
      class Changer extends Reactor:
        val in = input[Array[Int]]
        reaction(in) { in.get(0) = 1 }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Cannot call update method"

  @obligation:rule-failure.ReceivedMessageIsReadOnly.1
  Scenario: rule ReceivedMessageIsReadOnly — a reaction that changes its own copy compiles
    Given the separation-checked safe source:
      """
      class Changer extends Reactor:
        val in = input[Array[Int]]
        val out = output[Int]
        reaction(in).effects(out) {
          val a = in.take
          a(0) = 1
          out.set(a(0))
        }
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.UseAfterGiveRejected @obligation:rule-entity-creation.UseAfterGiveRejected.1
  Scenario: rule UseAfterGiveRejected — a change of an array after it was given does not compile
    Given the separation-checked safe source:
      """
      class Sender extends Reactor:
        val out = output[Array[Int]]
        reaction(startup).effects(out) {
          val a = Array(1, 2)
          out.give(a)
          a(0) = 9
        }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Separation failure"

  @obligation:rule-failure.UseAfterGiveRejected.1
  Scenario: rule UseAfterGiveRejected — an array changed before it is given compiles
    Given the separation-checked safe source:
      """
      class Sender extends Reactor:
        val out = output[Array[Int]]
        reaction(startup).effects(out) {
          val a = Array(1, 2)
          a(0) = 9
          out.give(a)
        }
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.TakeGivesPrivateCopy @obligation:rule-entity-creation.TakeGivesPrivateCopy.1
  Scenario: rule TakeGivesPrivateCopy — a reader's change to its copy is not seen by another reader
    Given a sender that gives an array to a reader that changes its copy and to a reader that only reads
    When the program runs in fast mode with timeout 5 ms
    Then the first value of port "main.c.got" is 9 at the tag (0 ms, 0)
    And the first value of port "main.o.got" is 1 at the tag (0 ms, 0)

  @obligation:rule-success.UndeclaredReadRejected
  Scenario: rule UndeclaredReadRejected — a take of a port that is not declared does not compile
    Given the separation-checked safe source:
      """
      class Reader extends Reactor:
        val in = input[Array[Int]]
        val other = input[Array[Int]]
        val got = output[Int]
        reaction(in).effects(got)(got.set(other.take(0)))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "Reference `Reader.this.other.rd` is not included in the allowed capture set"

  @obligation:rule-success.LinkWithoutCodecRejected @obligation:rule-entity-creation.LinkWithoutCodecRejected.1
  Scenario: rule LinkWithoutCodecRejected — a link of a class without a codec does not compile
    Given the safe source:
      """
      final class Opaque(val n: Int)

      class Node extends Reactor:
        val in = input[Opaque]
        val out = output[Opaque]

      class Fed extends Federation():
        val a: Federate[Node] = federate[Node](Node())
        val b: Federate[Node] = federate[Node](Node())
        link(a.out(_.out), b.in(_.in))
      """
    When the source is compiled
    Then compilation fails with an error that mentions "No given instance of type reactors.Codec"

  @obligation:rule-failure.LinkWithoutCodecRejected.1
  Scenario: rule LinkWithoutCodecRejected — a link of a case class and an enum with derived codecs compiles
    Given the safe source:
      """
      final case class Point(x: Int, y: Double) derives Codec

      enum Shape derives Codec:
        case Circle(r: Double)
        case Box(a: Point, b: Point)
        case Empty

      final case class Bag(items: Vector[Shape], tag: Option[String], pair: (Int, Long)) derives Codec

      class Node extends Reactor:
        val in = input[Bag]
        val out = output[Bag]

      class Fed extends Federation():
        val a: Federate[Node] = federate[Node](Node())
        val b: Federate[Node] = federate[Node](Node())
        link(a.out(_.out), b.in(_.in))
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.UndeclaredThrowRejected @obligation:rule-entity-creation.UndeclaredThrowRejected.1
  Scenario: rule UndeclaredThrowRejected — a reaction that throws an undeclared checked exception does not compile
    Given the exception-checked safe source:
      """
      class Boom extends Exception("boom")

      class Thrower extends Reactor:
        val t = timer()
        reaction(t)(throw Boom())
      """
    When the source is compiled
    Then compilation fails with an error that mentions "The capability to throw exception"

  @obligation:rule-success.UndeclaredThrowRejected
  Scenario: rule UndeclaredThrowRejected — a declared exception does not cover another one
    Given the exception-checked safe source:
      """
      class Boom extends Exception("boom")
      class Bang extends Exception("bang")

      class Thrower extends Reactor:
        val t = timer()
        mutation(t).throws[Bang](throw Boom())
      """
    When the source is compiled
    Then compilation fails with an error that mentions "The capability to throw exception"

  @obligation:rule-failure.UndeclaredThrowRejected.1
  Scenario: rule UndeclaredThrowRejected — without saferExceptions a checked throw is not tracked
    Given the safe source:
      """
      class Boom extends Exception("boom")

      class Thrower extends Reactor:
        val t = timer()
        reaction(t)(throw Boom())
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-failure.UndeclaredThrowRejected.2
  Scenario: rule UndeclaredThrowRejected — declared checked exceptions and unchecked ones compile
    Given the exception-checked safe source:
      """
      class Boom extends Exception("boom")
      class Bang extends Exception("bang")

      class Thrower extends Reactor:
        val t = timer()
        val out = output[Int]
        reaction(t).effects(out).throws[Boom].throws[Bang] {
          if tag.microstep == 0 then throw Boom()
          if tag.microstep == 1 then throw Bang()
          if tag.microstep == 2 then throw IllegalStateException("unchecked")
          out.set(1)
        }
        mutation(t).throws[Boom](throw Boom())
      """
    When the source is compiled
    Then it compiles without errors

  @obligation:rule-success.ExceptionCheckBypassRejected @obligation:rule-entity-creation.ExceptionCheckBypassRejected.1
  Scenario: rule ExceptionCheckBypassRejected — a body cannot switch the exception check off
    Given the exception-checked safe source:
      """
      class Boom extends Exception("boom")

      class Thrower extends Reactor:
        val t = timer()
        reaction(t) {
          import scala.unsafeExceptions.canThrowAny
          throw Boom()
        }
      """
    When the source is compiled
    Then compilation fails with an error that mentions "unchecked exceptions in a reaction body"

  @obligation:rule-failure.ExceptionCheckBypassRejected.1
  Scenario: rule ExceptionCheckBypassRejected — a body that catches its own checked exception compiles
    Given the exception-checked safe source:
      """
      class Boom extends Exception("boom")

      class Thrower extends Reactor:
        val t = timer()
        val out = output[Int]
        reaction(t).effects(out) {
          val v = try throw Boom() catch case _: Boom => 0
          out.set(v)
        }
      """
    When the source is compiled
    Then it compiles without errors
