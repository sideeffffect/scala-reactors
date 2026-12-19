package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import org.scalacheck.{Gen, Prop}
import org.scalacheck.Prop.propBoolean
import reactors.*
import reactors.RandomNetworks.*
import reactors.features.{Steps, World}

/** Writes its bank index on `out` at startup. */
final class BankIndexSource extends Reactor:
  val out: Out[Int] = outputNamed("out", "Int")
  reaction(startup).effects(out)(out.set(bankIndex.getOrElse(-1)))

/** Writes `value` on `out` at startup. */
final class BankValueSource(value: Int) extends Reactor:
  val out: Out[Int] = outputNamed("out", "Int")
  reaction(startup).effects(out)(out.set(value))

/** At startup writes `10 * index + j` on each channel `j` of `out` that is in `only`. */
final class BankMultiSource(index: Int, width: Int, only: Set[Int]) extends Reactor:
  val out: MultiOut[Int] = multiOutputNamed("out", "Int", width, width.toString)
  reaction(startup).effects(out)(only.foreach(j => out(j).set(10 * index + j)))

/** Reads a multiport: writes the channel values (`-` when absent) and the present channels. */
final class BankGather(width: Int) extends Reactor:
  val in: MultiIn[Int] = multiInputNamed("in", "Int", width, width.toString)
  val got: Out[String] = outputNamed("got", "String")
  val present: Out[String] = outputNamed("present", "String")
  reaction(in).effects(got, present) {
    got.set(in.values.map(_.fold("-")(_.toString)).mkString(", "))
    present.set(in.presentChannels.mkString(", "))
  }

/** A member of a mesh: sends `10 * idx + j` on channel `j`, writes what it receives. */
final class BankNode(idx: Int, n: Int) extends Reactor:
  val in: MultiIn[Int] = multiInputNamed("in", "Int", n, n.toString)
  val out: MultiOut[Int] = multiOutputNamed("out", "Int", n, n.toString)
  val got: Out[String] = outputNamed("got", "String")
  reaction(startup).effects(out)((0 until n).foreach(j => out(j).set(10 * idx + j)))
  reaction(in).effects(got)(got.set(in.values.map(_.fold("-")(_.toString)).mkString(", ")))

/** A bank `b` of sources and a multiport reader `g`, connected (or broadcast) as the steps say. */
final class BankTopology(
    width: Int,
    make: Int => Reactor,
    port: Reactor => PortSet[Int],
    gatherWidth: Int,
    broadcastIt: Boolean,
    allow: Set[Warning] = Set.empty
) extends Reactor:
  val b: Bank[Reactor] = bankNamed("b", width)(make)
  val g: BankGather = childNamed("g", BankGather(gatherWidth))
  // The port is chosen by the scenario: a dynamic connection (the assembly checks it).
  val _ =
    connectDynamic(Vector(b.ports(port)), Vector(g.in), broadcastIt, None, physical = false, allow)

/** A bank of [[BankNode]]s connected to itself: `nodes.out -> interleaved(nodes.in)`. */
final class BankMesh(n: Int) extends Reactor:
  val nodes = bankNamed("nodes", n)(BankNode(_, n))
  connect(nodes.ports(_.out), interleaved(nodes.ports(_.in)))

/** `k` copies of a random network in a bank, one level deeper. */
final class BankOfNetworks(spec: NetSpec, k: Int) extends Reactor:
  val b = bankNamed("b", k)(_ => RNet(spec))

/** A child that holds a bank of [[BankUpstream.TestCount]]. */
final class BankHolder extends Reactor:
  val test = bankNamed("test", 2)(_ => BankUpstream.TestCount())

/** A reaction that writes the inputs of the bank of its child [[BankHolder]]. */
final class BankGrandchildWriter extends Reactor:
  val h = childNamed("h", BankHolder())
  reaction(startup).effects(h.test.ports(_.in))(h.test.members.foreach(_.in.set(1)))

/** A reaction that writes the inputs of its child bank without declaring them. The compiler rejects
  * that for a static effect list; with `dynamicEffects` only the engine checks it.
  */
final class BankUndeclaredWriter extends Reactor:
  val test = bankNamed("test", 2)(_ => BankUpstream.TestCount())
  reaction(startup).dynamicEffects()(test.members.foreach(_.in.set(1)))

/** Steps of `features/011-banks-and-multiports`. */
trait BankSteps extends World:

  private def topology(t: => BankTopology): Unit = program = Some(() => t)

  private def outOf(r: Reactor): PortSet[Int] = r match
    case s: BankIndexSource => s.out
    case s: BankValueSource => s.out
    case s: BankMultiSource => s.out
    case other              => throw AssertionError(s"no out port in $other")

  private def parseInts(s: String): Set[Int] =
    if s == "none" then Set.empty else s.split(",").map(_.trim.toInt).toSet

  Given(
    """a bank of {int} sources, each writing its bank index, connected to a multiport of width {int}"""
  ) { (n: Int, w: Int) =>
    topology(BankTopology(n, _ => BankIndexSource(), outOf, w, broadcastIt = false))
  }

  Given(
    """a bank of {int} sources, each writing its bank index, broadcast to a multiport of width {int}"""
  ) { (n: Int, w: Int) =>
    topology(BankTopology(n, _ => BankIndexSource(), outOf, w, broadcastIt = true))
  }

  private def kind(id: String): Warning =
    Warning.of(id).getOrElse(throw AssertionError(s"no warning kind $id"))

  Given(
    """a bank of {int} sources, each writing its bank index, connected to a multiport of width {int}, allowing {string}"""
  ) { (n: Int, w: Int, id: String) =>
    topology(BankTopology(n, _ => BankIndexSource(), outOf, w, false, Set(kind(id))))
  }

  Given(
    """a bank of {int} sources, each writing its bank index, broadcast to a multiport of width {int}, allowing {string}"""
  ) { (n: Int, w: Int, id: String) =>
    topology(BankTopology(n, _ => BankIndexSource(), outOf, w, true, Set(kind(id))))
  }

  Given("""one source writing {int} broadcast to a multiport of width {int}""") {
    (v: Int, w: Int) =>
      topology(BankTopology(1, _ => BankValueSource(v), outOf, w, broadcastIt = true))
  }

  Given(
    """a bank of {int} sources with output multiports of width {int}, connected to a multiport of width {int}"""
  ) { (n: Int, pw: Int, w: Int) =>
    val all = (0 until pw).toSet
    topology(BankTopology(n, i => BankMultiSource(i, pw, all), outOf, w, broadcastIt = false))
  }

  Given(
    """one source that writes the channels {string} of an output multiport of width {int}, connected to a multiport of width {int}"""
  ) { (chs: String, pw: Int, w: Int) =>
    val only = parseInts(chs)
    topology(BankTopology(1, i => BankMultiSource(i, pw, only), outOf, w, broadcastIt = false))
  }

  Given("""a bank of {int} nodes connected to themselves with interleaved""") { (n: Int) =>
    program = Some(() => BankMesh(n))
  }

  private def gotOf(port: String): Vector[String] = run.valuesOf(port).map(_._2.toString)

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
    Assembly.lenient(program.get()).warnings.map(_.toString)

  Then("""assembly fails with the warning {string}""") { (w: String) =>
    scala.util.Try(Assembly.of(program.get())) match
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
        val alone = family.runSync(RNet(spec), fast)
        val banked = family.runSync(top, fast)
        val exp = fired(alone.trace, "main", spec)
        top.b.members.forall(m => fired(banked.trace, m.fqn, spec) == exp) :| spec.toString
    }
    PropertyCheck.run("MemberRunsLikeAlone", prop, minSuccessfulTests = 150).orThrow
  }
