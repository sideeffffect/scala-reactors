package reactors.features.steps

import reactors.*
import reactors.features.{Steps, World}

/** Reactors of `features/002-reactions`. */
object ReactionSteps:

  /** Three reactions; the second has the label `second`. */
  final class Labelled(second: String) extends Reactor:
    reaction(startup)(())
    reaction(startup).named(second)(())
    reaction(startup)(())

  /** Triggered by `a`; `b` is only a source. */
  final class Watcher extends Reactor:
    val a = input[Int]
    val b = input[Int]
    val seen = output[String]
    reaction(a)
      .uses(b)
      .effects(seen)
      .named("watch")(
        seen.set(s"a=${a.get}, b=${b.getOption.fold("absent")(_.toString)}")
      )

  /** Feeds `b` alone at startup, then `a` and `b` at 1 ms. */
  final class WatcherTop extends Reactor:
    val w = child(Watcher())
    val t = timer(1.ms)
    reaction(startup).effects(w.b)(w.b.set(1))
    reaction(t).effects(w.a, w.b) {
      w.a.set(2)
      w.b.set(3)
    }

  /** Writes 5 to `out`, then logs what it reads from its trigger, its source and its effect. */
  final class Reads extends Reactor:
    val in = input[Int]
    val out = output[Int]
    val log = output[String]
    reaction(startup).uses(in).effects(out, log) {
      out.set(5)
      val s = if startup.isPresent then "startup" else "no startup"
      log.set(s"$s, ${in.getOption.fold("absent")(_.toString)}, ${out.get}")
    }

  /** Reads `in` without declaring it. In the body it is a compile error, so a helper reads it:
    * `BodyCheck` sees only the body, and the engine's run-time check catches it.
    */
  final class BadRead extends Reactor:
    val in = input[Int]
    val out = output[Int]
    private def peek(using Ctx[Nothing]): Int = in.getOption.getOrElse(0)
    reaction(startup).effects(out)(out.set(peek))

  /** Writes `out` without declaring it: a compile error with `effects`, so the effect list is
    * dynamic and the engine's run-time check catches it.
    */
  final class BadWrite extends Reactor:
    val in = input[Int]
    val out = output[Int]
    reaction(startup).dynamicEffects()(out.set(1))

  final class Writes7 extends Reactor:
    val out = output[Int]
    reaction(startup).effects(out)(out.set(7))

  final class CounterTop extends Reactor:
    val c = child(Counter())

  final class StateThief extends Reactor:
    val c = child(Counter())
    // In the body this is a compile error; through a helper only the engine catches it.
    private def steal(using Ctx[Nothing]): Unit = c.count.set(5)
    reaction(startup)(steal)

  final class Boom(msg: String) extends Reactor:
    reaction(startup)(throw IllegalStateException(msg))

  final class SupervisedBoom(msg: String) extends Reactor:
    val b = child(Boom(msg))
    val sup = supervise(Strategy.oneForOne.otherwise(Directive.Resume), b)

  /** Three reactions on one timer; each appends its number to `log`; the third outputs it. */
  final class Three extends Reactor:
    val t = timer(Duration.Zero, 10.ms)
    val log = state(Vector.empty[Int])
    val out = output[Vector[Int]]
    reaction(t)(log.update(_ :+ 1))
    reaction(t)(log.update(_ :+ 2))
    reaction(t).effects(out) {
      log.update(_ :+ 3)
      out.set(log.get.takeRight(3))
    }

  /** `n` reactions on one timer write 1, 2, ..., n to `out`. */
  final class Writers(n: Int) extends Reactor:
    val out = output[Int]
    val t = timer()
    (1 to n).foreach(i => reaction(t).effects(out)(out.set(i)))

  final class WritersTop(n: Int) extends Reactor:
    val two = child(Writers(n))
    val s = child(Sink())
    connect(two.out, s.in)
    val seen = output[Int]
    reaction(two.out).effects(seen)(seen.set(two.out.get))

  /** LF `DoubleTrigger.lf`: two timers at 0 trigger one reaction, which counts its runs. */
  final class DoubleTrigger extends Reactor:
    val t1 = timer()
    val t2 = timer()
    val runs = state(0)
    val out = output[Int]
    reaction(t1, t2).effects(out).named("both") {
      runs.update(_ + 1)
      out.set(runs.get)
    }

  /** Sums its present inputs; one run per tag. */
  final class SumBoth extends Reactor:
    val x = input[Int]
    val w = input[Int]
    val out = output[Int]
    reaction(x, w)
      .effects(out)
      .named("sum")(out.set(x.getOption.getOrElse(0) + w.getOption.getOrElse(0)))

  /** LF `DoubleReaction.lf`: two clocks feed both inputs of one reaction at each tag. */
  final class DoubleReaction extends Reactor:
    val c1 = child(Counter())
    val c2 = child(Counter())
    val d = child(SumBoth())
    connect(c1.out, d.x)
    connect(c2.out, d.w)

  /** LF `Microsteps.lf`: `d.x` at (0, 0) and `d.y` at (0, 1), through a zero-delay action. */
  final class Microsteps extends Reactor:
    val d = child(SumBoth())
    val repeat = logicalAction[Unit]()
    reaction(startup).effects(d.x, repeat) {
      d.x.set(1)
      repeat.schedule(())
    }
    reaction(repeat).effects(d.w)(d.w.set(10))

  final class PureTop extends Reactor:
    val c = child(Counter())
    val d = child(PureDoubler())
    connect(c.out, d.in)

  final class ImperativeTop extends Reactor:
    val c = child(Counter())
    val d = child(Doubler())
    connect(c.out, d.in)

  def reactionOf(r: Reactor): Reaction = r.decls.collectFirst { case Decl.ReactionDecl(x) => x }.get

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
    val got = Assembly.of(program.get()).reactions.map(_.reaction.fqn)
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

  Then(
    """the state of the counter is named {string} with type {string} and initial value {string}"""
  ) { (n: String, t: String, init: String) =>
    val st = Counter().decls.collectFirst { case Decl.StateDecl(s) => s }.get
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

  Given("""a reaction that writes the state of its child counter""") { () =>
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
