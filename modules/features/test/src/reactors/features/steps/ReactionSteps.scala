package reactors.features.steps

import reactors.*
import reactors.features.{Steps, World}

/** Reactors of `features/002-reactions`. */
object ReactionSteps:

  private def idle[S](t: TriggerRef): Reaction[S] =
    Reaction[S](on = Vector(t))((s, _) => (s, Effects.none))

  /** Three reactions; the second has the label `second`. */
  final class Labelled(second: String) extends Stateless:
    override def reactions =
      Vector(idle[S](startup), idle[S](startup).named(second), idle[S](startup))

  /** Triggered by `a`; `b` is only a source. */
  final class Watcher extends Stateless:
    val a = Input[Int]
    val b = Input[Int]
    val seen = Output[String]
    override def inputs = Vector(a, b)
    override def outputs = Vector(seen)
    override def reactions = Vector(
      Reaction[S](on = Vector(a), uses = Vector(b), effects = Vector(seen)) { (s, v) =>
        (s, seen := s"a=${v.get(a)}, b=${v(b).fold("absent")(_.toString)}")
      }.named("watch")
    )

  /** Feeds `b` alone at startup, then `a` and `b` at 1 ms. */
  final class WatcherTop extends Stateless:
    val w = Child(Watcher())
    val t = Timer(1.ms)
    override def children = Vector(w)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(w(_.b)))((s, _) => (s, w(_.b) := 1)),
      Reaction[S](on = Vector(t), effects = Vector(w(_.a), w(_.b))) { (s, _) =>
        (s, (w(_.a) := 2) ++ (w(_.b) := 3))
      }
    )

  /** A first reaction writes 5 to `out`; the second logs what it reads from its trigger, its source
    * and its effect `out`. A body cannot see its own writes (they are its result), so the write
    * comes from the reaction before it.
    */
  final class Reads extends Stateless:
    val in = Input[Int]
    val out = Output[Int]
    val log = Output[String]
    override def inputs = Vector(in)
    override def outputs = Vector(out, log)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(out))((s, _) => (s, out := 5)),
      Reaction[S](on = Vector(startup), uses = Vector(in), effects = Vector(out, log)) { (s, v) =>
        val st = if v.present(startup) then "startup" else "no startup"
        (s, log := s"$st, ${v(in).fold("absent")(_.toString)}, ${v.get(out)}")
      }
    )

  final class BadRead extends Stateless:
    val in = Input[Int]
    val out = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(out))((s, v) =>
        (s, out := v(in).getOrElse(0))
      )
    )

  final class BadWrite extends Stateless:
    val in = Input[Int]
    val out = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(Reaction[S](on = Vector(startup))((s, _) => (s, out := 1)))

  final class Writes7 extends Stateless:
    val out = Output[Int]
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(out))((s, _) => (s, out := 7))
    )

  final class CounterTop extends Stateless:
    val c = Child(Counter())
    override def children = Vector(c)

  /** Whether a body of a stateful parent can return its own state, and the state of its child
    * counter, as its new state. The second must not type-check: the state types differ.
    */
  val ownStateTypeChecks: Boolean = scala.compiletime.testing.typeChecks("""
    new Reactor {
      type S <: Rec { val n: Int; def withN(v: Int): S }
      def initial: S = Rec.of[S](n = 0)
      val c = Child(Counter())
      override def children = Vector(c)
      override def reactions = Vector(Reaction[S](on = Vector(startup))((s, _) => (s, Effects.none)))
    }
  """)

  val childStateTypeChecks: Boolean = scala.compiletime.testing.typeChecks("""
    new Reactor {
      type S <: Rec { val n: Int; def withN(v: Int): S }
      def initial: S = Rec.of[S](n = 0)
      val c = Child(Counter())
      override def children = Vector(c)
      override def reactions =
        Vector(Reaction[S](on = Vector(startup))((_, _) => (c.reactor.initial, Effects.none)))
    }
  """)

  final class Boom(msg: String) extends Stateless:
    override def reactions = Vector(
      Reaction[S](on = Vector(startup))((_, _) => throw IllegalStateException(msg))
    )

  final class SupervisedBoom(msg: String) extends Stateless:
    val b = Child(Boom(msg))
    val sup = Supervisor(Strategy.oneForOne.otherwise(Directive.Resume), b)
    override def children = Vector(b)
    override def supervisors = Vector(sup)

  /** Three reactions on one timer; each appends its number to `log`; the third outputs it. */
  final class Three extends Reactor:
    type S <: Rec { val log: Vector[Int]; def withLog(v: Vector[Int]): S }
    def initial: S = Rec.of[S](log = Vector.empty[Int])
    val t = Timer(Duration.Zero, 10.ms)
    val out = Output[Vector[Int]]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(t))((s, _) => (s.withLog(s.log :+ 1), Effects.none)),
      Reaction[S](on = Vector(t))((s, _) => (s.withLog(s.log :+ 2), Effects.none)),
      Reaction[S](on = Vector(t), effects = Vector(out)) { (s, _) =>
        val l = s.log :+ 3
        (s.withLog(l), out := l.takeRight(3))
      }
    )

  /** `n` reactions on one timer write 1, 2, ..., n to `out`. */
  final class Writers(n: Int) extends Stateless:
    val out = Output[Int]
    val t = Timer()
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = (1 to n).toVector.map { i =>
      Reaction[S](on = Vector(t), effects = Vector(out))((s, _) => (s, out := i))
    }

  final class WritersTop(n: Int) extends Stateless:
    val two = Child(Writers(n))
    val s = Child(Sink())
    val seen = Output[Int]
    override def children = Vector(two, s)
    override def connections = Vector(two(_.out) ~> s(_.in))
    override def outputs = Vector(seen)
    override def reactions = Vector(
      Reaction[S](on = Vector(two(_.out)), effects = Vector(seen))((st, v) =>
        (st, seen := v.get(two(_.out)))
      )
    )

  /** LF `DoubleTrigger.lf`: two timers at 0 trigger one reaction, which counts its runs. */
  final class DoubleTrigger extends Reactor:
    type S <: Shapes.N[S]
    def initial: S = Rec.of[S](n = 0)
    val t1 = Timer()
    val t2 = Timer()
    val out = Output[Int]
    override def timers = Vector(t1, t2)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(t1, t2), effects = Vector(out)) { (s, _) =>
        (s.withN(s.n + 1), out := s.n + 1)
      }.named("both")
    )

  /** Sums its present inputs; one run per tag. */
  final class SumBoth extends Stateless:
    val x = Input[Int]
    val w = Input[Int]
    val out = Output[Int]
    override def inputs = Vector(x, w)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S](on = Vector(x, w), effects = Vector(out)) { (s, v) =>
        (s, out := v(x).getOrElse(0) + v(w).getOrElse(0))
      }.named("sum")
    )

  /** LF `DoubleReaction.lf`: two clocks feed both inputs of one reaction at each tag. */
  final class DoubleReaction extends Stateless:
    val c1 = Child(Counter())
    val c2 = Child(Counter())
    val d = Child(SumBoth())
    override def children = Vector(c1, c2, d)
    override def connections = Vector(c1(_.out) ~> d(_.x), c2(_.out) ~> d(_.w))

  /** LF `Microsteps.lf`: `d.x` at (0, 0) and `d.y` at (0, 1), through a zero-delay action. */
  final class Microsteps extends Stateless:
    val d = Child(SumBoth())
    val repeat = LogicalAction[Unit]()
    override def children = Vector(d)
    override def actions = Vector(repeat)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(d(_.x), repeat)) { (s, _) =>
        (s, (d(_.x) := 1) ++ repeat.scheduled(()))
      },
      Reaction[S](on = Vector(repeat), effects = Vector(d(_.w)))((s, _) => (s, d(_.w) := 10))
    )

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
    program = Some(() => BadRead())
  }

  Given("""a reaction that writes a port that is not among its effects""") { () =>
    program = Some(() => BadWrite())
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
    Steps.check(ownStateTypeChecks, "a body that returns its own state does not type-check")
    Steps.check(!childStateTypeChecks, "a body that returns the state of its child type-checks")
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
