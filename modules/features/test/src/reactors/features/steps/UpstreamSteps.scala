package reactors.features.steps

import io.cucumber.datatable.DataTable
import reactors.*
import reactors.features.Steps

import scala.jdk.CollectionConverters.*

/** Programs ported from the LF test suite (`~/Projects/lingua-franca/test/C/src`), by file name,
  * with the run configuration of their LF target.
  */
object UpstreamPrograms:
  val all: Map[String, (() => Reactor, RunConfig)] =
    ModeUpstream.programs ++ BankUpstream.programs ++ EnclaveUpstream.programs

  /** Body costs of the programs that run under a virtual clock (their LF bodies sleep). */
  val costs: Map[String, (String, Tag) => Duration] = EnclaveUpstream.costs

  /** Parses `"0 @ 0 ms; 2 @ 500 ms; 0 @ 500 ms/1"` (value @ time/microstep); `"none"` is empty. */
  def parseTagged(s: String): Vector[(Tag, String)] =
    if s.trim == "none" then Vector.empty
    else
      s.split(";").toVector.map(_.trim).map { item =>
        val i = item.lastIndexOf(" @ ")
        Steps.check(i > 0, s"bad entry '$item', expected 'value @ time[/microstep]'")
        val (d, m) = item.drop(i + 3).split("/").toList match
          case List(d)    => (d, 0L)
          case List(d, m) => (d, m.trim.toLong)
          case _          => throw AssertionError(s"bad tag in '$item'")
        Tag(Steps.duration(d).toNanos, m) -> item.take(i).trim
      }

  /** Expands `a{1,2}[0..1].b` to `a1[0].b`, `a1[1].b`, `a2[0].b`, `a2[1].b`. */
  def expand(port: String): Vector[String] =
    val range = """\[(\d+)\.\.(\d+)\]""".r
    val alts = """\{([^}]*)\}""".r
    (alts.findFirstMatchIn(port), range.findFirstMatchIn(port)) match
      case (Some(m), _) =>
        m.group(1)
          .split(",")
          .toVector
          .flatMap(a => expand(port.take(m.start) + a.trim + port.drop(m.end)))
      case (None, Some(m)) =>
        (m.group(1).toInt to m.group(2).toInt).toVector.flatMap(k =>
          expand(port.take(m.start) + s"[$k]" + port.drop(m.end))
        )
      case (None, None) => Vector(port)

/** Steps that run a ported LF test program and check the values on its ports. A program with a body
  * cost runs under a virtual clock.
  */
trait UpstreamSteps extends VirtualClockSteps:
  import UpstreamPrograms.*

  private var upstreamCfg = RunConfig(fast = true)
  private var upstreamCost = Option.empty[(String, Tag) => Duration]

  Given("""the LF test program {string}""") { (n: String) =>
    val (make, cfg) = all.getOrElse(n, throw AssertionError(s"no ported program $n"))
    program = Some(make)
    upstreamCfg = cfg
    upstreamCost = costs.get(n)
  }

  When("""the program runs with the options of its LF target""") { () =>
    upstreamCost match
      case None    => runProgram(upstreamCfg)
      case Some(c) =>
        bodyCost = c
        runVirtualProgram(upstreamCfg)
  }

  Then("""the ports carry these values at these tags:""") { (table: DataTable) =>
    table.asMaps().asScala.toVector.foreach { row =>
      val m = row.asScala
      val exp = parseTagged(m("values"))
      expand(m("port")).foreach { p =>
        val got = run.valuesOf(p).map((t, v) => t -> v.toString)
        Steps.equal(got, exp, s"values of $p")
      }
    }
  }
