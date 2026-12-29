package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import org.scalacheck.{Gen, Prop}
import reactors.*
import reactors.features.{Steps, World}

/** A main reactor with the given timers; each has a reaction named like the timer. With `stopAt`, a
  * reaction of a timer requests stop at the first tag at or after it.
  */
final class TimerProbe(specs: Vector[TimerSteps.Spec], stopAt: Option[Duration]) extends Stateless:
  private val ts = specs.map(s => Timer.named(s.name, s.offset, s.period))
  override def timers = ts
  override def reactions =
    ts.map { t =>
      Reaction[S](on = Vector(t)) { (s, v) =>
        (s, Effects.when(stopAt.exists(at => v.elapsedTag.time >= at.toNanos))(Effects.stop))
      }.named(t.name)
    } :+ Reaction[S](on = Vector(startup))((s, _) => (s, Effects.none)).named("startup")

/** Port of LF `Rust/TimerIsPresent.lf`: timers `a(0, 5 ms)`, `b(1 ms, 5 ms)`, `c(1 ms)`; one
  * reaction to startup and all three writes which timers are present, as `"1 ms: b c"`.
  */
final class TimerPresenceProbe extends Stateless:
  val a = Timer(Duration.Zero, 5.ms)
  val b = Timer(1.ms, 5.ms)
  val c = Timer(1.ms)
  val out = Output[String]
  override def timers = Vector(a, b, c)
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S](on = Vector(startup, a, b, c), effects = Vector(out)) { (s, v) =>
      val present = Vector("a" -> a, "b" -> b, "c" -> c).collect {
        case (n, t) if v.present(t) => n
      }
      (s, out := s"${v.elapsedTag.time / 1000000} ms: ${present.mkString(" ")}")
    }
  )

object TimerSteps:
  final case class Spec(name: String, offset: Duration, period: Option[Duration])

  /** The relative times at which a timer fires up to `end`, by the rule `TimerFires`. */
  def expected(s: Spec, end: Duration): Vector[Long] =
    s.period match
      case None    => Vector(s.offset.toNanos).filter(_ <= end.toNanos)
      case Some(p) =>
        Iterator.iterate(s.offset.toNanos)(_ + p.toNanos).takeWhile(_ <= end.toNanos).toVector

/** Steps of `features/005-timers`. */
trait TimerSteps extends World:
  import TimerSteps.*

  private var timers = Vector.empty[Spec]
  private var stopAt = Option.empty[Duration]

  private def useTimers(): Unit = program = Some(() => TimerProbe(timers, stopAt))

  Given("""a timer {string} with offset {duration} and period {duration}""") {
    (n: String, o: Duration, p: Duration) =>
      timers :+= Spec(n, o, Some(p))
      useTimers()
  }

  Given("""a timer {string} with offset {duration} and no period""") { (n: String, o: Duration) =>
    timers :+= Spec(n, o, None)
    useTimers()
  }

  Given("""a timer {string} without arguments""") { (n: String) =>
    timers :+= Spec(n, Duration.Zero, None)
    useTimers()
  }

  Given("""the program requests stop at the first timer event at or after {duration}""") {
    (d: Duration) =>
      stopAt = Some(d)
      useTimers()
  }

  Then("""timer {string} fires at the times {durations}""") { (n: String, ds: Vector[Duration]) =>
    Steps.equal(tagsOf(n).map(_.time), ds.map(_.toNanos), s"times of timer $n")
  }

  Given(
    """timers "a" \(0, 5 ms\), "b" \(1 ms, 5 ms\) and "c" \(1 ms, one-shot\) trigger one reaction that logs which are present"""
  ) { () =>
    program = Some(() => TimerPresenceProbe())
  }

  Then("""the reaction logs the present timers {string}""") { (s: String) =>
    Steps.equal(run.valuesOf("main.out").map(_._2).mkString("; "), s, "present timers per tag")
  }

  Then("""timer {string} never fires""") { (n: String) =>
    Steps.equal(tagsOf(n), Vector.empty, s"events of timer $n")
  }

  Then("""timer {string} fires only once""") { (n: String) =>
    Steps.equal(tagsOf(n).size, 1, s"events of timer $n")
  }

  Then("""every event of timer {string} is at microstep 0""") { (n: String) =>
    Steps.check(tagsOf(n).nonEmpty, s"timer $n never fired")
    Steps.check(tagsOf(n).forall(_.microstep == 0), s"tags of $n: ${tagsOf(n)}")
  }

  Then("""timer {string} fires at the tag of startup""") { (n: String) =>
    Steps.equal(tagsOf(n), tagsOf("startup"), s"tags of $n vs startup")
  }

  Then("""timers {string} and {string} fire at the same tags""") { (a: String, b: String) =>
    Steps.check(tagsOf(a).nonEmpty, s"timer $a never fired")
    Steps.equal(tagsOf(a), tagsOf(b), s"tags of $a vs $b")
  }

  private val genSpec: Gen[Spec] =
    for
      o <- Gen.choose(0, 40).map(_.ms)
      p <- Gen.option(Gen.choose(1, 30).map(_.ms))
    yield Spec("t", o, p)

  Then(
    """for any offset and period, the timer fires exactly at offset + k × period up to the timeout"""
  ) { () =>
    val end = 100.ms
    val prop = Prop.forAll(genSpec) { s =>
      val r =
        family.runSync(TimerProbe(Vector(s), None), RunConfig(fast = true, timeout = Some(end)))
      val got = r.trace.filter(_.reaction.endsWith(".t")).map(_.tag)
      got.map(_.time) == expected(s, end) && got.forall(_.microstep == 0) &&
      got.forall(_.time >= s.offset.toNanos)
    }
    PropertyCheck.run("TimerSchedule", prop, minSuccessfulTests = 50).orThrow
  }

  Then("""for any offset and period, two timers with that schedule fire at the same tags""") { () =>
    val end = 100.ms
    val prop = Prop.forAll(genSpec) { s =>
      val r = family.runSync(
        TimerProbe(Vector(s.copy(name = "a"), s.copy(name = "b")), None),
        RunConfig(fast = true, timeout = Some(end))
      )
      def tags(n: String) = r.trace.filter(_.reaction.endsWith(s".$n")).map(_.tag)
      tags("a") == tags("b") && tags("a").nonEmpty
    }
    PropertyCheck.run("SameScheduleSameTags", prop, minSuccessfulTests = 50).orThrow
  }
