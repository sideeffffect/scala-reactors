package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/** Reactors of `features/002-reactions` (capture-checked, safe mode). */
object ReactionReactors:

  private def idle[S](t: TriggerRef^): Reaction[S] =
    Reaction[S].on(t)((s, _) => (s, Effects.none))

  /** Three reactions; the second has the label `second`. */
  final class Labelled(second: String) extends Stateless:
    override def reactions =
      Vector(idle[S](startup), idle[S](startup).named(second), idle[S](startup))

  /** Triggered by `a`; `b` is only a source. */
  final class Watcher extends Stateless:
    val a: Input[Int] = Input[Int]
    val b: Input[Int] = Input[Int]
    val seen: Output[String] = Output[String]
    override def inputs = Vector(a, b)
    override def outputs = Vector(seen)
    override def reactions = Vector(
      Reaction[S].on(a).uses(b).effects(seen).named("watch") { (s, v) =>
        (s, seen := s"a=${v.get(a)}, b=${v(b).fold("absent")(_.toString)}")
      }
    )

  /** Feeds `b` alone at startup, then `a` and `b` at 1 ms. */
  final class WatcherTop extends Stateless:
    val watcher: Watcher = Watcher()
    val w: Child.One[Watcher] = Child.named("w", watcher)
    val t: Timer = Timer(1.ms)
    override def children = Vector(w)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(watcher.b)((s, _) => (s, watcher.b := 1)),
      Reaction[S].on(t).effects(watcher.a, watcher.b) { (s, _) =>
        (s, (watcher.a := 2) ++ (watcher.b := 3))
      }
    )

  /** A first reaction writes 5 to `out`; the second logs what it reads from its trigger, its source
    * and its effect `out`. A body cannot see its own writes (they are its result), so the write
    * comes from the reaction before it.
    */
  final class Reads extends Stateless:
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    val log: Output[String] = Output[String]
    override def inputs = Vector(in)
    override def outputs = Vector(out, log)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(out)((s, _) => (s, out := 5)),
      Reaction[S].on(startup).uses(in).effects(out, log) { (s, v) =>
        val st = if v.present(startup) then "startup" else "no startup"
        (s, log := s"$st, ${v(in).fold("absent")(_.toString)}, ${v.get(out)}")
      }
    )

  final class Writes7 extends Stateless:
    val out: Output[Int] = Output[Int]
    override def outputs = Vector(out)
    override def reactions = Vector(Reaction[S].on(startup).effects(out)((s, _) => (s, out := 7)))

  final class CounterTop extends Stateless:
    val c: Child.One[Counter] = Child(Counter())
    override def children = Vector(c)

  final class Boom(msg: String) extends Stateless:
    override def reactions = Vector(
      Reaction[S].on(startup)((_, _) => throw IllegalStateException(msg))
    )

  final class SupervisedBoom(msg: String) extends Stateless:
    val b: Child.One[Boom] = Child(Boom(msg))
    val sup: Supervisor = Supervisor(Strategy.oneForOne.otherwise(Directive.Resume), b)
    override def children = Vector(b)
    override def supervisors = Vector(sup)

  /** Three reactions on one timer; each appends its number to `log`; the third outputs it. */
  final class Three extends Reactor:
    type S <: Rec { val log: Vector[Int]; def withLog(v: Vector[Int]): S }
    def initial: S = Rec.of[S](log = Vector.empty[Int])
    val t: Timer = Timer(Duration.Zero, 10.ms)
    val out: Output[Vector[Int]] = Output[Vector[Int]]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(t)((s, _) => (s.withLog(s.log :+ 1), Effects.none)),
      Reaction[S].on(t)((s, _) => (s.withLog(s.log :+ 2), Effects.none)),
      Reaction[S].on(t).effects(out) { (s, _) =>
        val l = s.log :+ 3
        (s.withLog(l), out := l.takeRight(3))
      }
    )

  /** `n` reactions on one timer write 1, 2, ..., n to `out`. */
  final class Writers(n: Int) extends Stateless:
    val out: Output[Int] = Output[Int]
    val t: Timer = Timer()
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = (1 to n).toVector.map { i =>
      Reaction[S].on(t).effects(out)((s, _) => (s, out := i))
    }

  final class WritersTop(n: Int) extends Stateless:
    val writers: Writers = Writers(n)
    val sink: Sink = Sink()
    val two: Child.One[Writers] = Child.named("two", writers)
    val s: Child.One[Sink] = Child.named("s", sink)
    val seen: Output[Int] = Output[Int]
    override def children = Vector(two, s)
    override def connections = Vector(writers.out ~> sink.in)
    override def outputs = Vector(seen)
    override def reactions = Vector(
      Reaction[S].on(writers.out).effects(seen)((st, v) => (st, seen := v.get(writers.out)))
    )

  /** LF `DoubleTrigger.lf`: two timers at 0 trigger one reaction, which counts its runs. */
  final class DoubleTrigger extends Reactor:
    type S <: Shapes.N[S]
    def initial: S = Rec.of[S](n = 0)
    val t1: Timer = Timer()
    val t2: Timer = Timer()
    val out: Output[Int] = Output[Int]
    override def timers = Vector(t1, t2)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(t1, t2).effects(out).named("both") { (s, _) =>
        (s.withN(s.n + 1), out := s.n + 1)
      }
    )

  /** Sums its present inputs; one run per tag. */
  final class SumBoth extends Stateless:
    val x: Input[Int] = Input[Int]
    val w: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    override def inputs = Vector(x, w)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(x, w).effects(out).named("sum") { (s, v) =>
        (s, out := v(x).getOrElse(0) + v(w).getOrElse(0))
      }
    )

  /** LF `DoubleReaction.lf`: two clocks feed both inputs of one reaction at each tag. */
  final class DoubleReaction extends Stateless:
    val counter1: Counter = Counter()
    val counter2: Counter = Counter()
    val sum: SumBoth = SumBoth()
    val c1: Child.One[Counter] = Child.named("c1", counter1)
    val c2: Child.One[Counter] = Child.named("c2", counter2)
    val d: Child.One[SumBoth] = Child.named("d", sum)
    override def children = Vector(c1, c2, d)
    override def connections = Vector(counter1.out ~> sum.x, counter2.out ~> sum.w)

  /** LF `Microsteps.lf`: `d.x` at (0, 0) and `d.y` at (0, 1), through a zero-delay action. */
  final class Microsteps extends Stateless:
    val sum: SumBoth = SumBoth()
    val d: Child.One[SumBoth] = Child.named("d", sum)
    val repeat: Action[Unit] = LogicalAction[Unit]()
    override def children = Vector(d)
    override def actions = Vector(repeat)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(sum.x, repeat) { (s, _) =>
        (s, (sum.x := 1) ++ repeat.scheduled(()))
      },
      Reaction[S].on(repeat).effects(sum.w)((s, _) => (s, sum.w := 10))
    )
