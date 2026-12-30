package reactors.features.steps

import reactors.*
import reactors.features.{Steps, World}

/** Reactors of `features/002-reactions`. */
object ReactionSteps:
  export ReactionReactors.*

  /** A body that reads `in`, which its reaction does not declare. */
  val badRead: String = Compile.checked(
    """final class BadRead extends Stateless:
      |  val in: Input[Int] = Input[Int]
      |  val out: Output[Int] = Output[Int]
      |  override def inputs = Vector(in)
      |  override def outputs = Vector(out)
      |  override def reactions = Vector(
      |    Reaction[S].on(startup).effects(out)((s, v) => (s, out := v(in).getOrElse(0)))
      |  )""".stripMargin
  )

  /** A body that writes `out`, which is not among the effects of its reaction. */
  val badWrite: String = Compile.checked(
    """final class BadWrite extends Stateless:
      |  val in: Input[Int] = Input[Int]
      |  val out: Output[Int] = Output[Int]
      |  override def inputs = Vector(in)
      |  override def outputs = Vector(out)
      |  override def reactions = Vector(Reaction[S].on(startup)((s, _) => (s, out := 1)))""".stripMargin
  )

  /** A stateful parent whose body returns `state` as its new state. */
  private def stateful(state: String): String = Compile.checked(
    s"""final class P extends Reactor:
       |  type S <: Rec { val n: Int; def withN(v: Int): S }
       |  def initial: S = Rec.of[S](n = 0)
       |  val counter: Counter = Counter()
       |  val c: Child.One[Counter] = Child.named("c", counter)
       |  override def children = Vector(c)
       |  override def reactions = Vector(Reaction[S].on(startup)((s, _) => ($state, Effects.none)))""".stripMargin
  )

  /** A body of a stateful parent can return its own state as its new state; the state of its child
    * counter must not type-check: the state types differ.
    */
  val ownState: String = stateful("s")
  val childState: String = stateful("Counter().initial")

  def reactionOf(r: Reactor): Reaction[?] = r.reactions.head

  /** `"(10 ms, 0), (1 s, 2)"` as relative tags. */
  def tags(s: String): Vector[Tag] =
    """\((\d+ \w+), (\d+)\)""".r
      .findAllMatchIn(s)
      .map(m => Tag(Steps.duration(m.group(1)).toNanos, m.group(2).toLong))
      .toVector

/** Steps of `features/002-reactions`. */
trait ReactionSteps extends World:
  import ReactionSteps.*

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
    val got = Assembly.of(program.get()).reactions.map(_.fqn)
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
      val d = Doubler()
      Steps.equal((d.in.name, d.in.typeName), (n, t), "input metadata")
  }

  Then("""the initial state of the counter has the field {string} with the value {string}""") {
    (n: String, init: String) =>
      Steps.equal(Counter().initial.toMap.map((k, v) => k -> v.toString), Map(n -> init), "state")
  }

  // LF keeps the type and the initial source of a state variable: the generator records them as
  // `LfExtra.State`, and the initial record holds the evaluated source.
  Then(
    """the child {string} of the LF program {string} declares the state {string} with type {string}, initial source {string} and value {string}"""
  ) { (child: String, rel: String, n: String, tn: String, src: String, value: String) =>
    given reactors.lf.LfParser = family.parser
    val (make, _) = LfPrograms.mainOf(rel)
    val r = make().children
      .find(_.name == child)
      .flatMap(_.members.headOption)
      .getOrElse(throw AssertionError(s"$rel has no child $child"))
    val states = r.lfExtras.collect { case LfExtra.State(None, `n`, t, i, _) => (t, i) }
    Steps.equal(states, Vector((tn, src)), s"LF state $n of $child")
    Steps.equal(r.initial.toMap.get(n).map(_.toString), Some(value), s"initial $n of $child")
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
    """a reaction writes 5 to an output, and the next reaction reads its trigger, its source and that output, its effect"""
  ) { () =>
    program = Some(() => Reads())
  }

  Then("""the reaction read {string}""") { (s: String) =>
    Steps.equal(run.valuesOf("main.log").map(_._2), Vector(s), "what the reaction read")
  }

  Given("""a reaction that reads a port it does not declare""") { () =>
    snippet = Some(badRead)
  }

  Given("""a reaction that writes a port that is not among its effects""") { () =>
    snippet = Some(badWrite)
  }

  Given("""a reaction that writes 7 to its effect at startup""") { () =>
    program = Some(() => Writes7())
  }

  Given("""a counter with state 0 that counts each second and outputs the count""") { () =>
    program = Some(() => CounterTop())
  }

  Then(
    """a body that returns its own state type-checks, and a body that returns the state of its child counter does not"""
  ) { () =>
    Steps.equal(
      Compile.errors(ownState),
      Vector.empty,
      "errors of a body that returns its own state"
    )
    val errs = Compile.errors(childState)
    Steps.check(
      errs.exists(_.contains("Required: P.this.S")),
      s"a body that returns the state of its child: $errs"
    )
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
