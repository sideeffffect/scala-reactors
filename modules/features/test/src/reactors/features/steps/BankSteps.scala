package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import org.scalacheck.{Gen, Prop}
import org.scalacheck.Prop.propBoolean
import reactors.*
import reactors.RandomNetworks.*
import reactors.features.{Steps, World}
import reactors.features.steps.BankStepsPrograms.*

/** A bank `b` of sources (class `srcClass`, output `out`) and a multiport reader `g`, connected (or
  * broadcast) as the steps say. Built from data: the connection is dynamic (the assembly checks
  * it).
  */
final class BankTopology(
    width: Int,
    make: Int => cap.Reactor,
    srcClass: String,
    gatherWidth: Int,
    broadcastIt: Boolean,
    allow: Set[Warning] = Set.empty
) extends cap.Reactor:
  val b: cap.Bank = bankNamed("b", width)(make)
  val g: BankGather = childNamed("g", BankGather(gatherWidth))
  val _ = connectAll(
    Vector(b.outputsNamed[Int](srcClass, "out")),
    Vector(g.in),
    broadcastIt,
    None,
    physical = false,
    allow
  )

/** `k` copies of a random network in a bank, one level deeper. */
final class BankOfNetworks(spec: NetSpec, k: Int) extends cap.Reactor:
  val b: cap.Bank = bankNamed("b", k)(_ => RNet(spec))

/** Steps of `features/011-banks-and-multiports`. */
trait BankSteps extends World:

  private def topology(t: => BankTopology): Unit = program = Some(() => t)

  private def parseInts(s: String): Set[Int] =
    if s == "none" then Set.empty else s.split(",").map(_.trim.toInt).toSet

  Given(
    """a bank of {int} sources, each writing its bank index, connected to a multiport of width {int}"""
  ) { (n: Int, w: Int) =>
    topology(BankTopology(n, BankIndexSource(_), "BankIndexSource", w, broadcastIt = false))
  }

  Given(
    """a bank of {int} sources, each writing its bank index, broadcast to a multiport of width {int}"""
  ) { (n: Int, w: Int) =>
    topology(BankTopology(n, BankIndexSource(_), "BankIndexSource", w, broadcastIt = true))
  }

  private def kind(id: String): Warning =
    Warning.of(id).getOrElse(throw AssertionError(s"no warning kind $id"))

  Given(
    """a bank of {int} sources, each writing its bank index, connected to a multiport of width {int}, allowing {string}"""
  ) { (n: Int, w: Int, id: String) =>
    topology(BankTopology(n, BankIndexSource(_), "BankIndexSource", w, false, Set(kind(id))))
  }

  Given(
    """a bank of {int} sources, each writing its bank index, broadcast to a multiport of width {int}, allowing {string}"""
  ) { (n: Int, w: Int, id: String) =>
    topology(BankTopology(n, BankIndexSource(_), "BankIndexSource", w, true, Set(kind(id))))
  }

  Given("""one source writing {int} broadcast to a multiport of width {int}""") {
    (v: Int, w: Int) =>
      topology(BankTopology(1, _ => BankValueSource(v), "BankValueSource", w, broadcastIt = true))
  }

  Given(
    """a bank of {int} sources with output multiports of width {int}, connected to a multiport of width {int}"""
  ) { (n: Int, pw: Int, w: Int) =>
    val all = (0 until pw).toSet
    topology(
      BankTopology(n, i => BankMultiSource(i, pw, all), "BankMultiSource", w, broadcastIt = false)
    )
  }

  Given(
    """one source that writes the channels {string} of an output multiport of width {int}, connected to a multiport of width {int}"""
  ) { (chs: String, pw: Int, w: Int) =>
    val only = parseInts(chs)
    topology(
      BankTopology(1, i => BankMultiSource(i, pw, only), "BankMultiSource", w, broadcastIt = false)
    )
  }

  Given("""a bank of {int} nodes connected to themselves with interleaved""") { (n: Int) =>
    program = Some(() => BankMesh(n))
  }

  private def gotOf(port: String): Vector[String] = run.valuesOf(port).map(_._2.toString)

  Given(
    """a bank of 2 doubling workers whose inputs are split into one view per member, each fed by its own reaction"""
  ) { () =>
    program = Some(() => SplitFarm())
  }

  Given("""a reactor that takes two views of one port of its bank""") { () =>
    program = Some(() => TwoViews())
  }

  Given("""a reactor that splits a multiport of width 3 into 2 views""") { () =>
    program = Some(() => BadSplit())
  }

  Then("""the multiport receives {string}""") { (exp: String) =>
    Steps.equal(gotOf("main.g.got"), Vector(exp), "values on the multiport")
  }

  Then("""the multiport sees the present channels {string}""") { (exp: String) =>
    Steps.equal(gotOf("main.g.present"), Vector(exp), "present channels")
  }

  Then("""the multiport reaction never runs""") { () =>
    Steps.equal(gotOf("main.g.got"), Vector.empty, "values on the multiport")
  }

  Then("""bank node {int} receives {string}""") { (i: Int, exp: String) =>
    Steps.equal(gotOf(s"main.nodes[$i].got"), Vector(exp), s"node $i")
  }

  Then("""the bank has {int} members with the bank indexes {string}""") { (n: Int, s: String) =>
    val top = program.get().asInstanceOf[BankTopology]
    Steps.equal(top.b.width, n, "bank width")
    Steps.equal(top.b.members.size, n, "members")
    val idx = s.split(",").toVector.map(_.trim.toInt)
    Steps.equal(top.b.members.map(_.bankIndex.getOrElse(-1)), idx, "bank indexes")
    Steps.equal(
      top.b.members.indices.toVector.flatMap(i => gotOf(s"main.b[$i].out")),
      idx.map(_.toString),
      "indexes written by the members"
    )
  }

  private def warnings: Vector[String] =
    Assembly.lenient(mainReactor()).warnings.map(_.toString)

  Then("""assembly fails with the warning {string}""") { (w: String) =>
    scala.util.Try(Assembly.of(mainReactor())) match
      case scala.util.Failure(e: AssemblyError) =>
        Steps.check(e.errors.exists(_.contains(w)), s"no '$w' in ${e.errors}")
      case other => throw AssertionError(s"expected an assembly error with '$w', got $other")
  }

  Then("""the connection gives a width warning""") { () =>
    Steps.check(warnings.exists(_.contains("width")), s"no width warning: $warnings")
  }

  Then("""the connection gives the warning {string}""") { (w: String) =>
    Steps.check(warnings.exists(_.contains(w)), s"no warning '$w': $warnings")
  }

  Given("""a reaction that writes the inputs of a bank inside its child""") { () =>
    program = Some(() => BankGrandchildWriter())
  }

  Given("""a reaction that writes the inputs of a child bank without declaring them""") { () =>
    program = Some(() => BankUndeclaredWriter())
  }

  Then("""the connection gives no width warning""") { () =>
    Steps.equal(warnings, Vector.empty, "warnings")
  }

  Then("""the bank program is rejected with an error containing {string}""") { (s: String) =>
    val msg = failure.map(_.getMessage).getOrElse(throw AssertionError(s"the run succeeded: $run"))
    Steps.check(msg.contains(s), s"error '$msg' does not contain '$s'")
  }

  Then(
    """for any network, each member of a bank of 1 to 3 copies runs exactly like the network alone"""
  ) { () =>
    val fast = RunConfig(fast = true, timeout = Some(40.ms))
    val prop = Prop.forAllNoShrink(Gen.resize(8, genNet(maxNodes = 5)), Gen.choose(1, 3)) {
      (spec, k) =>
        val top = BankOfNetworks(spec, k)
        val alone = family.runSync(net(spec), fast)
        val banked = family.runSync(top, fast)
        val exp = fired(alone.trace, "main", spec)
        top.b.members.forall(m => fired(banked.trace, m.name, spec) == exp) :| spec.toString
    }
    PropertyCheck.run("MemberRunsLikeAlone", prop, minSuccessfulTests = 150).orThrow
  }
