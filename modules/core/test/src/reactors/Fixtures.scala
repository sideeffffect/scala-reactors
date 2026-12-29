package reactors

// Small reactors shared by the tests.

/** State shapes of the test reactors. */
object Shapes:
  type Count[S] = Rec { val count: Int; def withCount(v: Int): S }
  type N[S] = Rec { val n: Int; def withN(v: Int): S }
  type Made[S] = Rec { val made: Boolean; def withMade(v: Boolean): S }

final class Counter(period: Duration = 1.sec) extends Reactor:
  type S <: Shapes.Count[S]
  def initial: S = Rec.of[S](count = 0)
  val out = Output[Int]
  val t = Timer(Duration.Zero, period)
  override def outputs = Vector(out)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction[S](on = Vector(t), effects = Vector(out)) { (s, _) =>
      (s.withCount(s.count + 1), out := s.count + 1)
    }
  )

final class Doubler extends Stateless:
  val in = Input[Int]
  val out = Output[Int]
  override def inputs = Vector(in)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S](on = Vector(in), effects = Vector(out))((s, v) => (s, out := v.get(in) * 2))
  )

final class Sink extends Reactor:
  type S <: Rec { val seen: Vector[(Tag, Int)]; def withSeen(v: Vector[(Tag, Int)]): S }
  def initial: S = Rec.of[S](seen = Vector.empty[(Tag, Int)])
  val in = Input[Int]
  override def inputs = Vector(in)
  override def reactions = Vector(
    Reaction[S](on = Vector(in)) { (s, v) =>
      (s.withSeen(s.seen :+ (v.elapsedTag, v.get(in))), Effects.none)
    }
  )

final class Pipeline(delay: Option[Duration]) extends Stateless:
  val c = Child(Counter())
  val d = Child(Doubler())
  val s = Child(Sink())
  override def children = Vector(c, d, s)
  override def connections =
    val first = c(_.out) ~> d(_.in)
    Vector(delay.fold(first)(first.after), d(_.out) ~> s(_.in))

/** Doubles and counts inputs in its state. */
final class PureDoubler extends Reactor:
  type S <: Shapes.N[S]
  def initial: S = Rec.of[S](n = 0)
  val in = Input[Int]
  val out = Output[Int]
  override def inputs = Vector(in)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S](on = Vector(in), effects = Vector(out)) { (s, v) =>
      v(in).fold((s, Effects.none))(x => (s.withN(s.n + 1), out := x * 2))
    }
  )
