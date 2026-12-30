package reactors.bench

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/** One reactor with 4 reactions on one timer; each writes its own state field and output and burns
  * about `work` xorshift steps. With `footprints`, each reaction declares its field (`.state[F]`),
  * so the assembly puts all 4 on one level; without, each sees all of `S` and LF's priority order
  * chains them (4 levels).
  */
final class Quad(work: Int, footprints: Boolean) extends Reactor:
  type S <: Quad.Fields[S]
  def initial: S = Rec.of[S](s0 = 0L, s1 = 1L, s2 = 2L, s3 = 3L)
  val t: Timer = Timer(Duration.Zero, 1.ns)
  val o0: Output[Long] = Output[Long]
  val o1: Output[Long] = Output[Long]
  val o2: Output[Long] = Output[Long]
  val o3: Output[Long] = Output[Long]
  override def timers = Vector(t)
  override def outputs = Vector(o0, o1, o2, o3)
  override def reactions =
    if footprints then
      Vector(
        Reaction[S].on(t).effects(o0).state[Quad.F0[S]] { (f, _) =>
          val v = Busy.spin(f.s0 | 1L, work); (f.withS0(v), o0 := v)
        },
        Reaction[S].on(t).effects(o1).state[Quad.F1[S]] { (f, _) =>
          val v = Busy.spin(f.s1 | 1L, work); (f.withS1(v), o1 := v)
        },
        Reaction[S].on(t).effects(o2).state[Quad.F2[S]] { (f, _) =>
          val v = Busy.spin(f.s2 | 1L, work); (f.withS2(v), o2 := v)
        },
        Reaction[S].on(t).effects(o3).state[Quad.F3[S]] { (f, _) =>
          val v = Busy.spin(f.s3 | 1L, work); (f.withS3(v), o3 := v)
        }
      )
    else
      Vector(
        Reaction[S].on(t).effects(o0) { (s, _) =>
          val v = Busy.spin(s.s0 | 1L, work); (s.withS0(v), o0 := v)
        },
        Reaction[S].on(t).effects(o1) { (s, _) =>
          val v = Busy.spin(s.s1 | 1L, work); (s.withS1(v), o1 := v)
        },
        Reaction[S].on(t).effects(o2) { (s, _) =>
          val v = Busy.spin(s.s2 | 1L, work); (s.withS2(v), o2 := v)
        },
        Reaction[S].on(t).effects(o3) { (s, _) =>
          val v = Busy.spin(s.s3 | 1L, work); (s.withS3(v), o3 := v)
        }
      )

object Quad:
  type Fields[S] = Rec {
    val s0: Long; def withS0(v: Long): S
    val s1: Long; def withS1(v: Long): S
    val s2: Long; def withS2(v: Long): S
    val s3: Long; def withS3(v: Long): S
  }
  type F0[S] = Rec { val s0: Long; def withS0(v: Long): S }
  type F1[S] = Rec { val s1: Long; def withS1(v: Long): S }
  type F2[S] = Rec { val s2: Long; def withS2(v: Long): S }
  type F3[S] = Rec { val s3: Long; def withS3(v: Long): S }
