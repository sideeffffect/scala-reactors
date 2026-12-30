package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

// Reactors of features/005-timers (capture-checked, safe mode).

/** A main reactor with the given timers; each has a reaction named like the timer. With `stopAt`, a
  * reaction of a timer requests stop at the first tag at or after it.
  */
final class TimerProbe(specs: Vector[TimerSpec], stopAt: Option[Duration]) extends Stateless:
  private val ts: Vector[Timer ^ {}] =
    Elements.map(specs)(s => Timer.named(s.name, s.offset, s.period))
  override def timers = ts
  override def reactions =
    ts.map { t =>
      Reaction[S]
        .on(t) { (s, v) =>
          (s, Effects.when(stopAt.exists(at => v.elapsedTag.time >= at.toNanos))(Effects.stop))
        }
        .named(t.name)
    } :+ Reaction[S].on(startup)((s, _) => (s, Effects.none)).named("startup")

/** Port of LF `Rust/TimerIsPresent.lf`: timers `a(0, 5 ms)`, `b(1 ms, 5 ms)`, `c(1 ms)`; one
  * reaction to startup and all three writes which timers are present, as `"1 ms: b c"`.
  */
final class TimerPresenceProbe extends Stateless:
  val a: Timer = Timer(Duration.Zero, 5.ms)
  val b: Timer = Timer(1.ms, 5.ms)
  val c: Timer = Timer(1.ms)
  val out: Output[String] = Output[String]
  override def timers = Vector(a, b, c)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S].on(startup, a, b, c).effects(out) { (s, v) =>
      val present = Vector("a" -> v.present(a), "b" -> v.present(b), "c" -> v.present(c)).collect {
        case (n, true) => n
      }
      (s, out := s"${v.elapsedTag.time / 1000000} ms: ${present.mkString(" ")}")
    }
  )

/** A timer of [[TimerProbe]]. */
final case class TimerSpec(name: String, offset: Duration, period: Option[Duration])
