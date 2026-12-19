package reactors.features.steps

import language.experimental.captureChecking

import reactors.cap.*

/** A main reactor with the given timers; each has a reaction named like the timer. With `stopAt`, a
  * reaction of a timer requests stop at the first tag at or after it.
  */
final class TimerProbe(timers: Vector[TimerSteps.Spec], stopAt: Option[Duration]) extends Reactor:
  timers.foreach { s =>
    val t = timerNamed(s.name, s.offset, s.period)
    reaction(t).named(s.name) {
      stopAt.foreach(at => if elapsedTag.time >= at.toNanos then requestStop())
    }
    () // a lambda must not return the reaction (it captures the local timer)
  }
  reaction(startup).named("startup")(())

/** Port of LF `Rust/TimerIsPresent.lf`: timers `a(0, 5 ms)`, `b(1 ms, 5 ms)`, `c(1 ms)`; one
  * reaction to startup and all three writes which timers are present, as `"1 ms: b c"`.
  */
final class TimerPresenceProbe extends Reactor:
  val a: Timer^ = timerNamed("a", Duration.Zero, Some(5.ms))
  val b: Timer^ = timerNamed("b", 1.ms, Some(5.ms))
  val c: Timer^ = timerNamed("c", 1.ms, None)
  val out: Output[String]^ = outputNamed[String]("out", "String")
  reaction(startup, a, b, c).effects(out) {
    val present = Vector(
      if a.isPresent then "a" else "",
      if b.isPresent then "b" else "",
      if c.isPresent then "c" else ""
    ).filter(_.nonEmpty)
    out.set(s"${elapsedTag.time / 1000000} ms: ${present.mkString(" ")}")
  }
