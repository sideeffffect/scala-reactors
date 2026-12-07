package reactors.features.steps

import reactors.*
import reactors.features.*
import reactors.safe.{Compile, SafeReactor}

/** Programs of `features/033-safe-dsl`. */
object SafeDslSteps:

  /** Keeps the context of its startup reaction and writes through it at 1 ms (`keep = true`), or
    * writes through the context of the 1 ms reaction (`keep = false`).
    */
  final class Keeper(keep: Boolean) extends Reactor:
    private var kept: Option[ReactionContext] = None
    val t = timer(1.ms)
    val out = output[Int]
    reaction(startup).effects(out) { kept = Some(summon[ReactionContext]) }
    reaction(t).effects(out) {
      val c = if keep then kept.getOrElse(summon[ReactionContext]) else summon[ReactionContext]
      c.write(out, 1)
    }

  /** Counts timer events and writes twice the count: a safe reactor. */
  final class SafeCounter extends SafeReactor:
    val t = timer(Duration.Zero, 1.ms)
    val n = state(0)
    val out = output[Int]
    reaction(t).effects(out) {
      n.update(_ + 1)
      out.set(n.get * 2)
    }

  /** [[SafeCounter]] as a core reactor. */
  final class CoreCounter extends Reactor:
    val t = timer(Duration.Zero, 1.ms)
    val n = state(0)
    val out = output[Int]
    reaction(t).effects(out) {
      n.update(_ + 1)
      out.set(n.get * 2)
    }

/** Steps of `features/033-safe-dsl`. */
trait SafeDslSteps extends World:
  import SafeDslSteps.*

  private var source = ""
  private var errors = Vector.empty[String]

  Given(
    """a core reactor that keeps the context of its startup reaction and writes through it at 1 ms"""
  ) { () =>
    program = Some(() => Keeper(keep = true))
  }

  Given("""a core reactor that writes through the context of its own reaction at 1 ms""") { () =>
    program = Some(() => Keeper(keep = false))
  }

  Then("""the run fails with an error that mentions {string}""") { (s: String) =>
    Steps.check(result.isEmpty, "the run succeeded")
    val text = failure.fold("")(e =>
      Iterator
        .iterate[Throwable](e)(_.getCause)
        .takeWhile(_ != null)
        .map(_.toString)
        .mkString(" / ")
    )
    Steps.check(text.contains(s), s"error does not mention '$s': $text")
  }

  Given("""the safe source:""") { (text: String) => source = text }

  Given("""the safe doubler source""") { () =>
    source = """class Doubler extends SafeReactor:
                |  val in = input[Int]
                |  val out = output[Int]
                |  val count = state(0)
                |  reaction(in).effects(out) {
                |    count.update(_ + 1)
                |    out.set(in.get * 2)
                |  }
                |""".stripMargin
  }

  When("""the source is compiled""") { () => errors = Compile.errors(Compile.safe(source)) }

  Then("""it compiles without errors""") { () =>
    Steps.equal(errors, Vector.empty, "compile errors")
  }

  Then("""compilation fails with an error that mentions {string}""") { (s: String) =>
    Steps.check(errors.nonEmpty, "the source compiled")
    Steps.check(errors.exists(_.contains(s)), s"no error mentions '$s':\n${errors.mkString("\n")}")
  }

  Then("""the safe counter and the core counter give the same trace with timeout {duration}""") {
    (d: Duration) =>
      val cfg = RunConfig(fast = true, timeout = Some(d))
      val safe = family.runSync(SafeCounter().reactor, cfg).trace.map(_.toString)
      val core = family.runSync(CoreCounter(), cfg).trace.map(_.toString)
      Steps.check(core.nonEmpty, "the core counter wrote nothing")
      Steps.equal(safe, core, "trace")
  }
