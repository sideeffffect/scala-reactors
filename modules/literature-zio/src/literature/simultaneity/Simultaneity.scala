package literature.simultaneity

import literature.Run
// `Source` is the LF name of the counter below, not `reactors.Source`.
import reactors.{Source as _, *}

/* LF playground `patterns/Simultaneity.lf`; LF handbook, "Superdense Time". */

/** Counts 0, 1, 2, ... every `period`. */
final class Source(period: Duration) extends Reactor:
  type S <: Rec { val count: Int; def withCount(c: Int): S }
  def initial: S = Rec.of[S](count = 0)

  val out = Output[Int]
  val t = Timer(Duration.Zero, period)

  override def outputs = Vector(out)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction(on = Vector(t), effects = Vector(out))((s, _) =>
      (s.withCount(s.count + 1), out := s.count)
    )
  )

/** One reaction to two inputs. It runs once per tag, and sees which inputs are present. */
final class Sink extends Stateless:
  val in1 = Input[Int]
  val in2 = Input[Int]
  val log = Output[(Option[Int], Option[Int])]

  override def inputs = Vector(in1, in2)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction(on = Vector(in1, in2), effects = Vector(log))((s, v) => (s, log := ((v(in1), v(in2)))))
  )

/** Two sources with periods 100 ms and 200 ms: every second tag has both inputs present. */
final class Simultaneity extends Stateless:
  val s1 = Child(Source(100.ms))
  val s2 = Child(Source(200.ms))
  val s = Child(Sink())

  override def children = Vector(s1, s2, s)
  override def connections = Vector(s1(_.out) ~> s(_.in1), s2(_.out) ~> s(_.in2))

/** A zero-delay action: each schedule advances the microstep, not the time. */
final class Microsteps extends Reactor:
  type S <: Rec { val count: Int; def withCount(c: Int): S }
  def initial: S = Rec.of[S](count = 1)

  val log = Output[Int]
  val a = LogicalAction[Unit]()

  override def outputs = Vector(log)
  override def actions = Vector(a)
  override def reactions = Vector(
    Reaction(on = Vector(startup, a), effects = Vector(a, log)) { (s, _) =>
      (s.withCount(s.count + 1), (log := s.count) ++ Effects.when(s.count < 5)(a.scheduled(())))
    }
  )

/** Reports which of its inputs are present. */
final class Destination extends Stateless:
  val x = Input[Int]
  val y = Input[Int]
  val log = Output[String]

  override def inputs = Vector(x, y)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction(on = Vector(x, y), effects = Vector(log)) { (s, v) =>
      (s, log := Seq(x -> "x", y -> "y").collect { case (p, n) if v.present(p) => n }.mkString(","))
    }
  )

/** `x` at (0, 0) and `y` at (0, 1): same time, different tags, so never simultaneous. */
final class NotSimultaneous extends Stateless:
  val d = Child(Destination())
  val repeat = LogicalAction[Unit]()

  override def children = Vector(d)
  override def actions = Vector(repeat)
  override def reactions = Vector(
    Reaction(on = Vector(startup), effects = Vector(d(_.x), repeat)) { (s, _) =>
      (s, (d(_.x) := 1) ++ repeat.scheduled(()))
    },
    Reaction(on = Vector(repeat), effects = Vector(d(_.y)))((s, _) => (s, d(_.y) := 1))
  )

@main def simultaneityMain(): Unit =
  Run.print(Run.fast(Simultaneity(), 1.sec))
  Run.print(Run.fast(Microsteps(), 1.sec))
  Run.print(Run.fast(NotSimultaneous(), 1.sec))
