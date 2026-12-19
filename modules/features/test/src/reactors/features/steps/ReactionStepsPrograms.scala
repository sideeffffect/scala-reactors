package reactors.features.steps

import language.experimental.captureChecking

import reactors.cap.*
import reactors.features.Steps
import reactors.{Counter, Doubler, PureDoubler, Sink}

/** Reactors of `features/002-reactions`. */
object ReactionStepsPrograms:

  /** Three reactions; the second has the label `second`. */
  final class Labelled(second: String) extends Reactor:
    reaction(startup)(())
    reaction(startup).named(second)(())
    reaction(startup)(())

  /** Triggered by `a`; `b` is only a source. */
  final class Watcher extends Reactor:
    val a: Input[Int]^ = input[Int]
    val b: Input[Int]^ = input[Int]
    val seen: Output[String]^ = output[String]
    reaction(a)
      .sources(b)
      .effects(seen)
      .named("watch")(
        seen.set(s"a=${a.get}, b=${b.getOption.fold("absent")(_.toString)}")
      )

  /** Feeds `b` alone at startup, then `a` and `b` at 1 ms. */
  final class WatcherTop extends Reactor:
    val w: Watcher^ = child(Watcher())
    val t: Timer^ = timer(1.ms)
    reaction(startup).effects(w.b)(w.b.set(1))
    reaction(t).effects(w.a, w.b) {
      w.a.set(2)
      w.b.set(3)
    }

  /** Writes 5 to `out`, then logs what it reads from its trigger, its source and its effect. */
  final class Reads extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    val log: Output[String]^ = output[String]
    reaction(startup).sources(in).effects(out, log) {
      out.set(5)
      val s = if startup.isPresent then "startup" else "no startup"
      log.set(s"$s, ${in.getOption.fold("absent")(_.toString)}, ${out.get}")
    }

  /** Reads `in` without declaring it. A static reaction is a compile error ([[badReadStatic]]);
    * this dynamic one is checked by the engine at run time.
    */
  final class BadRead extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    dynamicReaction().trigger(startup).effect(out)(out.set(in.getOption.getOrElse(0)))

  /** [[BadRead]] with a static reaction: rejected by the compiler. */
  val badReadStatic: String =
    """final class BadRead extends Reactor:
      |  val in: Input[Int]^ = input[Int]
      |  val out: Output[Int]^ = output[Int]
      |  reaction(startup).effects(out)(out.set(in.getOption.getOrElse(0)))
      |""".stripMargin

  /** Writes `out` without declaring it: a compile error in a static reaction
    * ([[badWriteStatic]]); this dynamic one is checked by the engine at run time.
    */
  final class BadWrite extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    dynamicReaction().trigger(startup)(out.set(1))

  /** [[BadWrite]] with a static reaction: rejected by the compiler. */
  val badWriteStatic: String =
    """final class BadWrite extends Reactor:
      |  val out: Output[Int]^ = output[Int]
      |  reaction(startup)(out.set(1))
      |""".stripMargin

  final class Writes7 extends Reactor:
    val out: Output[Int]^ = output[Int]
    reaction(startup).effects(out)(out.set(7))

  final class CounterTop extends Reactor:
    val c: Counter^ = child(Counter())

  /** Writes the state of its child. A static reaction is a compile error ([[stateThiefStatic]]),
    * and so is `c.count.set(5)` in a dynamic body (`BodyCheck`); through a helper, which the
    * compiler does not see, the engine checks it at run time.
    */
  final class StateThief extends Reactor:
    val c: Counter^ = child(Counter())
    dynamicReaction().trigger(startup)(poke(c))

  /** Sets the count of `c` to 5: a helper that hides the state from `BodyCheck`. */
  def poke(c: Counter^)(using Ctx): Unit = c.count.set(5)

  /** [[StateThief]] with a static reaction: rejected by the compiler. */
  val stateThiefStatic: String =
    """final class StateThief extends Reactor:
      |  val c: reactors.Counter^ = child(reactors.Counter())
      |  reaction(startup).writes(c.count)(c.count.set(5))
      |""".stripMargin

  final class Boom(msg: String) extends Reactor:
    reaction(startup)(throw IllegalStateException(msg))

  final class SupervisedBoom(msg: String) extends Reactor:
    val b: Boom^ = child(Boom(msg))
    val sup: Supervisor^ = supervise(Strategy.oneForOne.otherwise(Directive.Resume), b)

  /** Three reactions on one timer; each appends its number to `log`; the third outputs it. */
  final class Three extends Reactor:
    val t: Timer^ = timer(Duration.Zero, 10.ms)
    val log: State.Of[Vector[Int], this.type]^ = state(Vector.empty[Int])
    val out: Output[Vector[Int]]^ = output[Vector[Int]]
    reaction(t).writes(log)(log.update(_ :+ 1))
    reaction(t).writes(log)(log.update(_ :+ 2))
    reaction(t).effects(out).writes(log) {
      log.update(_ :+ 3)
      out.set(log.get.takeRight(3))
    }

  /** `n` reactions on one timer write 1, 2, ..., n to `out`. */
  final class Writers(n: Int) extends Reactor:
    val out: Output[Int]^ = output[Int]
    val t: Timer^ = timer()
    var i = 1
    while i <= n do
      val v = i
      reaction(t).effects(out)(out.set(v))
      i += 1

  final class WritersTop(n: Int) extends Reactor:
    val two: Writers^ = child(Writers(n))
    val s: Sink^ = child(Sink())
    connect(two.out, s.in)
    val seen: Output[Int]^ = output[Int]
    reaction(two.out).effects(seen)(seen.set(two.out.get))

  /** LF `DoubleTrigger.lf`: two timers at 0 trigger one reaction, which counts its runs. */
  final class DoubleTrigger extends Reactor:
    val t1: Timer^ = timer()
    val t2: Timer^ = timer()
    val runs: State.Of[Int, this.type]^ = state(0)
    val out: Output[Int]^ = output[Int]
    reaction(t1, t2).effects(out).writes(runs).named("both") {
      runs.update(_ + 1)
      out.set(runs.get)
    }

  /** Sums its present inputs; one run per tag. */
  final class SumBoth extends Reactor:
    val x: Input[Int]^ = input[Int]
    val w: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    reaction(x, w)
      .effects(out)
      .named("sum")(out.set(x.getOption.getOrElse(0) + w.getOption.getOrElse(0)))

  /** LF `DoubleReaction.lf`: two clocks feed both inputs of one reaction at each tag. */
  final class DoubleReaction extends Reactor:
    val c1: Counter^ = child(Counter())
    val c2: Counter^ = child(Counter())
    val d: SumBoth^ = child(SumBoth())
    connect(c1.out, d.x)
    connect(c2.out, d.w)

  /** LF `Microsteps.lf`: `d.x` at (0, 0) and `d.y` at (0, 1), through a zero-delay action. */
  final class Microsteps extends Reactor:
    val d: SumBoth^ = child(SumBoth())
    val repeat: LogicalAction[Unit]^ = logicalAction[Unit]()
    reaction(startup).effects(d.x, repeat) {
      d.x.set(1)
      repeat.schedule(())
    }
    reaction(repeat).effects(d.w)(d.w.set(10))

  final class PureTop extends Reactor:
    val c: Counter^ = child(Counter())
    val d: PureDoubler^ = child(PureDoubler())
    connect(c.out, d.in)

  final class ImperativeTop extends Reactor:
    val c: Counter^ = child(Counter())
    val d: Doubler^ = child(Doubler())
    connect(c.out, d.in)

  /** The first reaction of `r`, as the engine has it. */
  def reactionOf(r: Reactor): reactors.Reaction =
    Program.coreOf(r).decls.collectFirst { case reactors.Decl.ReactionDecl(x) => x }.get

  /** `"(10 ms, 0), (1 s, 2)"` as relative tags. */
  def tags(s: String): Vector[Tag] =
    """\((\d+ \w+), (\d+)\)""".r
      .findAllMatchIn(s)
      .map(m => Tag(Steps.duration(m.group(1)).toNanos, m.group(2).toLong))
      .toVector
