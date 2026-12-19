package reactors.features.steps

import reactors.*
import reactors.features.{Steps, World}

/** Steps of `features/002-reactions`. */
trait ReactionSteps extends World:
  import ReactionStepsPrograms.*

  ParameterType("valueList", """-?\d+(?:, -?\d+)*""") { (s: String) =>
    s.split(", ").toVector.map(_.toInt)
  }

  ParameterType("tagList", """\(\d+ \w+, \d+\)(?:, \(\d+ \w+, \d+\))*""") { (s: String) =>
    tags(s)
  }

  Then("""the run writes {valueList} to port {string} at the tags {tagList}""") {
    (vs: Vector[Int], p: String, ts: Vector[Tag]) =>
      Steps.equal(run.valuesOf(p), ts.zip(vs), s"values of $p")
  }

  Then("""the reaction error of the run contains {string}""") { (s: String) =>
    val e = failure.getOrElse(throw AssertionError(s"the run did not fail: $result"))
    Steps.check(e.isInstanceOf[ReactorError], s"not a ReactorError: $e")
    Steps.check(Option(e.getMessage).exists(_.contains(s)), s"error '${e.getMessage}' lacks '$s'")
  }

  Given("""a reactor with three reactions, the second named {string}""") { (n: String) =>
    program = Some(() => Labelled(n))
  }

  Then("""the reactions of the program are named {string}""") { (names: String) =>
    val got = Assembly.of(mainReactor()).reactions.map(_.reaction.fqn)
    Steps.equal(got, names.split(", ").toVector, "reaction names")
  }

  Then("""the body source of the doubling reaction is {string}""") { (s: String) =>
    Steps.equal(reactionOf(Doubler()).body.source, s, "body source")
  }

  Then("""the body source of the pure doubling reaction starts with {string}""") { (s: String) =>
    val src = reactionOf(PureDoubler()).body.source
    Steps.check(src.startsWith(s), s"body source: $src")
  }

  Then("""a body that starts on its own line keeps its relative indentation""") { () =>
    val src = "\n    for i <- 0 until 2 do\n      f(i)\n    g()\n  "
    Steps.equal(Code.dedent(src), "for i <- 0 until 2 do\n  f(i)\ng()", "dedent")
  }

  Then("""a body that starts after other text loses only the common indentation""") { () =>
    Steps.equal(Code.dedent("x = 1\n    y = 2\n    z = 3"), "x = 1\ny = 2\nz = 3", "dedent")
  }

  Then("""the input of the doubler is named {string} with type {string}""") {
    (n: String, t: String) =>
      val in =
        cap.Program.coreOf(Doubler()).decls.collectFirst { case Decl.PortDecl(p: Port[?]) => p }.get
      Steps.equal((in.name, in.typeName), (n, t), "input metadata")
  }

  Then(
    """the state of the counter is named {string} with type {string} and initial value {string}"""
  ) { (n: String, t: String, init: String) =>
    val st = cap.Program.coreOf(Counter()).decls.collectFirst { case Decl.StateDecl(s) => s }.get
    Steps.equal((st.name, st.typeName, st.initSource), (n, t, init), "state metadata")
  }

  Given(
    """a watcher triggered by {string} that uses {string}, fed b at startup and a and b at 1 ms"""
  ) { (_: String, _: String) =>
    program = Some(() => WatcherTop())
  }

  Then("""the watcher runs only at the times {durations}""") { (ds: Vector[Duration]) =>
    Steps.equal(tagsOf("watch").map(_.time), ds.map(_.toNanos), "tags of the watcher")
  }

  Then("""the watcher saw {string}""") { (s: String) =>
    Steps.equal(run.valuesOf("main.w.seen").map(_._2), Vector(s), "seen")
  }

  Then("""the watcher does not run at the tag of startup""") { () =>
    Steps.check(!tagsOf("watch").contains(Tag(0, 0)), s"watcher ran at ${tagsOf("watch")}")
    Steps.check(run.valuesOf("main.w.b").exists(_._1 == Tag(0, 0)), "b was not set at startup")
  }

  Given(
    """a reaction that writes 5 to its effect and then reads its trigger, its source and its effect"""
  ) { () =>
    program = Some(() => Reads())
  }

  Then("""the reaction read {string}""") { (s: String) =>
    Steps.equal(run.valuesOf("main.log").map(_._2), Vector(s), "what the reaction read")
  }

  // A static reaction of the capability DSL that breaks a rule does not compile: the step proves
  // it with the compiler, then runs the dynamic form, which the engine checks at run time.
  Given("""a reaction that reads a port it does not declare""") { () =>
    Steps.rejected(badReadStatic, "is not included in the allowed capture set")
    program = Some(() => BadRead())
  }

  Given("""a reaction that writes a port that is not among its effects""") { () =>
    Steps.rejected(badWriteStatic, "is not included in the allowed capture set")
    program = Some(() => BadWrite())
  }

  Given("""a reaction that writes 7 to its effect at startup""") { () =>
    program = Some(() => Writes7())
  }

  Given("""a counter with state 0 that counts each second and outputs the count""") { () =>
    program = Some(() => CounterTop())
  }

  Given("""a reaction that writes the state of its child counter""") { () =>
    Steps.rejected(stateThiefStatic, "StateThief.this")
    program = Some(() => StateThief())
  }

  Given("""a reaction that throws {string} at startup""") { (m: String) =>
    program = Some(() => Boom(m))
  }

  Given("""a reaction that throws {string} at startup, under a supervisor that resumes""") {
    (m: String) => program = Some(() => SupervisedBoom(m))
  }

  Given(
    """a reactor with three reactions on one timer that each append their number to a state"""
  ) { () =>
    program = Some(() => Three())
  }

  Then("""at every tag the three reactions ran in the order 1, 2, 3""") { () =>
    val byTag = run.trace.groupBy(_.tag)
    Steps.check(byTag.size == 3, s"tags: ${byTag.keys}")
    byTag.values.foreach { es =>
      Steps.equal(es.map(_.reaction), Vector(1, 2, 3).map(i => s"main.reaction_$i"), "order")
    }
  }

  Then("""the state lists 1, 2, 3 for each tag""") { () =>
    val vs = run.valuesOf("main.out").map(_._2)
    Steps.equal(vs, Vector.fill(3)(Vector(1, 2, 3)), "state per tag")
  }

  Given(
    """two reactions of one reactor that write 1 and then 2 to one output, read by a parent"""
  ) { () =>
    program = Some(() => WritersTop(2))
  }

  Given(
    """three reactions of one reactor that write 1, 2 and then 3 to one output, read by a parent"""
  ) { () =>
    program = Some(() => WritersTop(3))
  }

  Given("""one reaction triggered by two timers that both fire at startup""") { () =>
    program = Some(() => DoubleTrigger())
  }

  Given("""two clocks connected to the two inputs of one reaction""") { () =>
    program = Some(() => DoubleReaction())
  }

  Given(
    """one reaction triggered by two inputs, set at startup and one microstep later"""
  ) { () =>
    program = Some(() => Microsteps())
  }

  Then("""the reaction {string} runs once at each of the tags {tagList}""") {
    (n: String, ts: Vector[Tag]) => Steps.equal(tagsOf(n), ts, s"runs of $n")
  }

  Given("""a counter connected to a pure doubler""") { () =>
    program = Some(() => PureTop())
  }

  Then("""a counter connected to an imperative doubler writes the same values at the same tags""") {
    () =>
      val imp = family.runSync(ImperativeTop(), RunConfig(fast = true, timeout = Some(3.sec)))
      Steps.equal(run.valuesOf("main.d.out"), imp.valuesOf("main.d.out"), "pure vs imperative")
  }
