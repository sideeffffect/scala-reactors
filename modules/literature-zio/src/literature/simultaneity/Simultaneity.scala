package literature.simultaneity

import language.experimental.captureChecking
import language.experimental.safe

// `Source` is the LF name of the counter below, not `reactors.Source`.
import reactors.{Source as _, *}

/* LF playground `patterns/Simultaneity.lf`; LF handbook, "Superdense Time". */

/** Counts 0, 1, 2, ... every `period`. */
final class Source(period: Duration) extends Reactor:
  type S <: Rec { val count: Int; def withCount(c: Int): S }
  def initial: S = Rec.of[S](count = 0)

  val out: Output[Int] = Output[Int]
  val t: Timer = Timer(Duration.Zero, period)

  override def outputs = Vector(out)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction[S].on(t).effects(out)((s, _) => (s.withCount(s.count + 1), out := s.count))
  )

/** One reaction to two inputs. It runs once per tag, and sees which inputs are present. */
final class Sink extends Stateless:
  val in1: Input[Int] = Input[Int]
  val in2: Input[Int] = Input[Int]
  val log: Output[(Option[Int], Option[Int])] = Output[(Option[Int], Option[Int])]

  override def inputs = Vector(in1, in2)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S].on(in1, in2).effects(log)((s, v) => (s, log := ((v(in1), v(in2)))))
  )

/** Two sources with periods 100 ms and 200 ms: every second tag has both inputs present. */
final class Simultaneity extends Stateless:
  val s1R: Source = Source(100.ms)
  val s1: Child.One[Source] = Child(s1R)
  val s2R: Source = Source(200.ms)
  val s2: Child.One[Source] = Child(s2R)
  val sR: Sink = Sink()
  val s: Child.One[Sink] = Child(sR)

  override def children = Vector(s1, s2, s)
  override def connections = Vector(s1R.out ~> sR.in1, s2R.out ~> sR.in2)

/** A zero-delay action: each schedule advances the microstep, not the time. */
final class Microsteps extends Reactor:
  type S <: Rec { val count: Int; def withCount(c: Int): S }
  def initial: S = Rec.of[S](count = 1)

  val log: Output[Int] = Output[Int]
  val a: Action[Unit] = LogicalAction[Unit]()

  override def outputs = Vector(log)
  override def actions = Vector(a)
  override def reactions = Vector(
    Reaction[S].on(startup, a).effects(a, log) { (s, _) =>
      (s.withCount(s.count + 1), (log := s.count) ++ Effects.when(s.count < 5)(a.scheduled(())))
    }
  )

/** Reports which of its inputs are present. */
final class Destination extends Stateless:
  val x: Input[Int] = Input[Int]
  val y: Input[Int] = Input[Int]
  val log: Output[String] = Output[String]

  override def inputs = Vector(x, y)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction[S].on(x, y).effects(log) { (s, v) =>
      val names = Seq("x" -> v.present(x), "y" -> v.present(y)).collect { case (n, true) => n }
      (s, log := names.mkString(","))
    }
  )

/** `x` at (0, 0) and `y` at (0, 1): same time, different tags, so never simultaneous. */
final class NotSimultaneous extends Stateless:
  val dR: Destination = Destination()
  val d: Child.One[Destination] = Child(dR)
  val repeat: Action[Unit] = LogicalAction[Unit]()

  override def children = Vector(d)
  override def actions = Vector(repeat)
  override def reactions = Vector(
    Reaction[S].on(startup).effects(dR.x, repeat) { (s, _) =>
      (s, (dR.x := 1) ++ repeat.scheduled(()))
    },
    Reaction[S].on(repeat).effects(dR.y)((s, _) => (s, dR.y := 1))
  )
