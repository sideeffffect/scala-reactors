package reactors

import language.experimental.captureChecking
import language.experimental.safe

// Small reactors shared by the tests (capture-checked, safe mode).

/** State shapes of the test reactors. */
object Shapes:
  type Count[S] = Rec { val count: Int; def withCount(v: Int): S }
  type N[S] = Rec { val n: Int; def withN(v: Int): S }
  type Made[S] = Rec { val made: Boolean; def withMade(v: Boolean): S }

final class Counter(period: Duration = 1.sec) extends Reactor:
  type S <: Shapes.Count[S]
  def initial: S = Rec.of[S](count = 0)
  val out: Output[Int] = Output[Int]
  val t: Timer = Timer(Duration.Zero, period)
  override def outputs = Vector(out)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction[S].on(t).effects(out) { (s, _) =>
      (s.withCount(s.count + 1), out := s.count + 1)
    }
  )

final class Doubler extends Stateless:
  val in: Input[Int] = Input[Int]
  val out: Output[Int] = Output[Int]
  override def inputs = Vector(in)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S].on(in).effects(out)((s, v) => (s, out := v.get(in) * 2))
  )

final class Sink extends Reactor:
  type S <: Rec { val seen: Vector[(Tag, Int)]; def withSeen(v: Vector[(Tag, Int)]): S }
  def initial: S = Rec.of[S](seen = Vector.empty[(Tag, Int)])
  val in: Input[Int] = Input[Int]
  override def inputs = Vector(in)
  override def reactions = Vector(
    Reaction[S].on(in) { (s, v) =>
      (s.withSeen(s.seen :+ (v.elapsedTag, v.get(in))), Effects.none)
    }
  )

final class Pipeline(delay: Option[Duration]) extends Stateless:
  val counter: Counter = Counter()
  val doubler: Doubler = Doubler()
  val sink: Sink = Sink()
  val c: Child.One[Counter] = Child.named("c", counter)
  val d: Child.One[Doubler] = Child.named("d", doubler)
  val s: Child.One[Sink] = Child.named("s", sink)
  override def children = Vector(c, d, s)
  override def connections =
    val first = counter.out ~> doubler.in
    Vector(delay.fold(first)(first.after), doubler.out ~> sink.in)

/** Doubles and counts inputs in its state. */
final class PureDoubler extends Reactor:
  type S <: Shapes.N[S]
  def initial: S = Rec.of[S](n = 0)
  val in: Input[Int] = Input[Int]
  val out: Output[Int] = Output[Int]
  override def inputs = Vector(in)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S].on(in).effects(out) { (s, v) =>
      v(in).fold((s, Effects.none))(x => (s.withN(s.n + 1), out := x * 2))
    }
  )
