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

  /** Member `i` of a bank: writes `i + 1` at each tick of its timer. */
  final class SafeGen(i: Int) extends SafeReactor:
    val t = timer(Duration.Zero, 1.ms)
    val out = output[Int]
    reaction(t).effects(out)(out.set(i + 1))

  /** Sums a multiport, counts the sums in a state, writes on two channels. */
  final class SafeSum extends SafeReactor:
    val in = multiInput[Int](3)
    val outs = multiOutput[Int](2)
    val n = state(0)
    reaction(in).effects(outs) {
      n.update(_ + 1)
      val s = in.values.flatten.sum * 10 + n.get
      for i <- 0 until outs.width do outs.set(i, s + i)
    }

  /** A bank of three generators into a sum: a bank, multiports, a bank port set. */
  final class SafeFanIn extends SafeReactor:
    val gens = bank(3)(i => SafeGen(i))
    val sum = child(SafeSum())
    connect(gens.ports(_.out), sum.in)

  final class CoreGen(i: Int) extends Reactor:
    val t = timer(Duration.Zero, 1.ms)
    val out = output[Int]
    reaction(t).effects(out)(out.set(i + 1))

  final class CoreSum extends Reactor:
    val in = multiInput[Int](3)
    val outs = multiOutput[Int](2)
    val n = state(0)
    reaction(in).effects(outs) {
      n.update(_ + 1)
      val s = in.values.flatten.sum * 10 + n.get
      for i <- 0 until outs.width do outs(i).set(s + i)
    }

  /** [[SafeFanIn]] as a core reactor. */
  final class CoreFanIn extends Reactor:
    val gens = bank(3)(i => CoreGen(i))
    val sum = child(CoreSum())
    connect(gens.ports(_.out), sum.in)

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

  Given("""the safe source:""") { (text: String) => source = Compile.safe(text) }

  Given("""the capture-checked core source:""") { (text: String) =>
    source = s"""import language.experimental.captureChecking
                |import reactors.*
                |
                |$text
                |""".stripMargin
  }

  Given("""the safe doubler source""") { () =>
    source = Compile.safe("""class Doubler extends SafeReactor:
                |  val in = input[Int]
                |  val out = output[Int]
                |  val count = state(0)
                |  reaction(in).effects(out) {
                |    count.update(_ + 1)
                |    out.set(in.get * 2)
                |  }
                |""".stripMargin)
  }

  When("""the source is compiled""") { () => errors = Compile.errors(source) }

  Then("""it compiles without errors""") { () =>
    Steps.equal(errors, Vector.empty, "compile errors")
  }

  Then("""compilation fails with an error that mentions {string}""") { (s: String) =>
    Steps.check(errors.nonEmpty, "the source compiled")
    Steps.check(errors.exists(_.contains(s)), s"no error mentions '$s':\n${errors.mkString("\n")}")
  }

  private def sameTrace(safe: Reactor, core: Reactor, d: Duration): Unit =
    val cfg = RunConfig(fast = true, timeout = Some(d))
    val s = family.runSync(safe, cfg).trace.map(_.toString)
    val c = family.runSync(core, cfg).trace.map(_.toString)
    Steps.check(c.nonEmpty, "the core program wrote nothing")
    Steps.equal(s, c, "trace")

  Then("""the safe counter and the core counter give the same trace with timeout {duration}""") {
    (d: Duration) => sameTrace(SafeCounter().reactor, CoreCounter(), d)
  }

  Then(
    """the safe fan-in and the core fan-in \(bank, multiports\) give the same trace with timeout {duration}"""
  ) { (d: Duration) => sameTrace(SafeFanIn().reactor, CoreFanIn(), d) }
