package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import io.cucumber.datatable.DataTable
import org.scalacheck.{Gen, Prop}
import org.scalacheck.Prop.propBoolean
import reactors.*
import reactors.RandomNetworks.*
import reactors.features.{Steps, World}

import scala.jdk.CollectionConverters.*

object ModeSteps:

  type Switch = ModeSwitch
  val Switch: ModeSwitch.type = ModeSwitch

  /** A modal reactor whose reaction in mode `from` returns the transition to `to` without declaring
    * it.
    */
  def undeclaredSwitch(from: String, to: String): String = Compile.checked(
    s"""final class Undeclared extends Stateless:
       |  val next: Input[Int] = Input[Int]
       |  val $from: Mode[Rec] = Mode[Rec](initial = true)
       |  val $to: Mode[Rec] = Mode[Rec]()
       |  override def inputs = Vector(next)
       |  override def modes = Vector($from, $to)
       |  override def reactions = Vector(
       |    Reaction[S].on(next).inMode($from)((s, _) => (s, $to.reset.effect))
       |  )""".stripMargin
  )

  /** Parses `"one (initial), two"`. */
  def parseModes(s: String): Vector[ModeDef] =
    s.split(",").toVector.map(_.trim).map { m =>
      val name = m.stripSuffix("(initial)").trim
      ModeDef(name, initial = m.endsWith("(initial)"))
    }

  /** `(time ns, microstep, reaction, out)` of the reactions owned by `path` itself, without the
    * reactions that only drive transitions (`switch*`).
    */
  def rows(r: RunResult, path: String): Vector[(Long, Long, String, String)] =
    r.trace.collect {
      case e
          if e.reaction.startsWith(s"$path.") && !e.reaction.drop(path.length + 1).contains('.') &&
            !e.reaction.drop(path.length + 1).startsWith("switch") =>
        val out = e.writes.collectFirst { case (p, v) if p == s"$path.out" => v.toString }
        (e.tag.time, e.tag.microstep, e.reaction.drop(path.length + 1), out.getOrElse(""))
    }

  /** A tag at which one modal reactor runs reactions of two of its modes, if any. Shutdown
    * reactions at the last tag are exempt: they run for every mode that was ever active.
    */
  def twoModesAtOneTag(main: Reactor, r: RunResult): Option[String] =
    val asm = Assembly.of(main)
    val info = asm.reactions.map(ri => ri.fqn -> ri).toMap
    Steps.check(asm.modes.nonEmpty, "the program has no modes")
    r.trace
      .groupBy(_.tag)
      .toVector
      .sortBy(_._1)
      .flatMap { (tag, es) =>
        val ms = es.flatMap { e =>
          val ri =
            info.getOrElse(e.reaction, throw AssertionError(s"unknown reaction ${e.reaction}"))
          val atEnd = tag == r.finalTag && ri.triggerBuiltins.contains(BuiltinKind.Shutdown)
          if atEnd then Nil else ri.chain
        }.distinct
        ms.groupBy(asm.ownerOf).collect {
          case (o, xs) if xs.size > 1 => s"$o runs the modes ${xs.mkString(", ")} at $tag"
        }
      }
      .headOption

/* `ModeSwitched` and `ModeToggled` stay on the old API, without capture checking: they hold
 * generated networks ([[RandomNetworks]], not capture-checked). The other reactors are in
 * `ModeReactors.scala`. */

/** Two copies of a network in modes `a` (initial) and `b`; a reset transition at `switch`. */
final class ModeSwitched(spec: NetSpec, switch: Duration) extends Stateless:
  val a = Mode[Rec](initial = true)
  val b = Mode[Rec]()
  val x = Child(RNet(spec), mode = Some(a))
  val y = Child(RNet(spec), mode = Some(b))
  val go = Timer(switch, mode = Some(a))
  override def modes = Vector(a, b)
  override def children = Vector(x, y)
  override def timers = Vector(go)
  override def reactions = Vector(
    Reaction[S](on = Vector(go), effects = Vector(b.reset), mode = Some(a)) { (s, _) =>
      (s, b.reset.effect)
    }
  )

/** Copies of a network in modes `a` (initial) and `b`: reset to `b` at `s1`, history back at `s2`.
  */
final class ModeToggled(spec: NetSpec, s1: Duration, s2: Duration) extends Stateless:
  val a = Mode[Rec](initial = true)
  val b = Mode[Rec]()
  val x = Child(RNet(spec), mode = Some(a))
  val y = Child(RNet(spec), mode = Some(b))
  val go = Timer(s1, mode = Some(a))
  val back = Timer(s2 - s1, mode = Some(b))
  override def modes = Vector(a, b)
  override def children = Vector(x, y)
  override def timers = Vector(go, back)
  override def reactions = Vector(
    Reaction[S](on = Vector(go), effects = Vector(b.reset), mode = Some(a)) { (s, _) =>
      (s, b.reset.effect)
    },
    Reaction[S](on = Vector(back), effects = Vector(a.history), mode = Some(b)) { (s, _) =>
      (s, a.history.effect)
    }
  )

/** Steps of `features/010-modes`. */
trait ModeSteps extends World:
  import ModeSteps.*

  private var modes = Vector.empty[ModeDef]
  private var switches = Vector.empty[Switch]

  private def useProbe(): Unit = program = Some(() => ModeProbeTop(modes, switches))

  private def changeMode(name: String)(f: ModeDef => ModeDef): Unit =
    Steps.check(modes.exists(_.name == name), s"no mode $name")
    modes = modes.map(d => if d.name == name then f(d) else d)
    useProbe()

  private def kind(w: String): Boolean = w match
    case "reset"   => false
    case "history" => true
    case _         => throw AssertionError(s"unknown transition kind $w")

  Given("""a modal reactor with the modes {string}""") { (s: String) =>
    modes = parseModes(s)
    useProbe()
  }

  Given("""mode {string} has a timer with offset {duration} and period {duration}""") {
    (m: String, o: Duration, p: Duration) => changeMode(m)(_.copy(timer = Some(o -> Some(p))))
  }

  Given(
    """mode {string} has a timer with offset {duration} and period {duration} that schedules a mode action with delay {duration}"""
  ) { (m: String, o: Duration, p: Duration, d: Duration) =>
    changeMode(m)(_.copy(timer = Some(o -> Some(p)), action = Some(d)))
  }

  Given("""the counter of mode {string} is reset on entry""") { (m: String) =>
    changeMode(m)(_.copy(resetCounter = true))
  }

  Given("""mode {string} has startup, reset and shutdown reactions""") { (m: String) =>
    changeMode(m)(_.copy(builtins = true))
  }

  Given("""at {duration} mode {string} switches to mode {string} with a {word} transition""") {
    (at: Duration, from: String, to: String, k: String) =>
      switches :+= Switch(at, from, to, kind(k))
      useProbe()
  }

  Given(
    """at {duration} mode {string} switches to mode {string} without declaring the transition"""
  ) { (_: Duration, from: String, to: String) =>
    snippet = Some(undeclaredSwitch(from, to))
  }

  Given("""a modal reactor whose reaction declares a mode of its child as a target""") { () =>
    program = Some(() => ModeForeignTarget())
  }

  Given(
    """an inner modal reactor in mode "b" of an outer modal reactor that re-enters "b" with a {word} transition"""
  ) { (k: String) =>
    val h = kind(k)
    program = Some(() => ModeNestedTop(h))
  }

  Then("""the mode reactions of {string} run at""") { (path: String, table: DataTable) =>
    val exp = table.asMaps().asScala.toVector.map { row =>
      val m = row.asScala
      def cell(k: String) = Option(m.getOrElse(k, null)).getOrElse("")
      (
        Steps.duration(cell("time")).toNanos,
        cell("microstep").toLong,
        cell("reaction"),
        cell("out")
      )
    }
    val got = rows(run, path).map(r => if table.row(0).contains("out") then r else r.copy(_4 = ""))
    Steps.equal(got, exp, s"reactions of $path")
  }

  Then("""reaction {string} of the modal reactor runs at the times {durations}""") {
    (n: String, ds: Vector[Duration]) =>
      Steps.equal(tagsOf(s"m.$n").map(_.time), ds.map(_.toNanos), s"times of $n")
  }

  Then("""reaction {string} of the modal reactor never runs""") { (n: String) =>
    Steps.equal(tagsOf(s"m.$n"), Vector.empty, s"tags of $n")
  }

  Then("""no tag has reactions of two modes of the modal reactor""") { () =>
    val byTag = rows(run, "main.m").groupBy(r => (r._1, r._2))
    Steps.check(byTag.nonEmpty, "the modal reactor never reacted")
    byTag.foreach { (t, rs) =>
      val ms = rs.map(_._3.takeWhile(_ != '_')).distinct
      Steps.check(ms.size == 1, s"modes $ms react at $t")
    }
  }

  Then("""the modal program is rejected with an error containing {string}""") { (s: String) =>
    val msg = failure.map(_.getMessage).getOrElse(throw AssertionError(s"the run succeeded: $run"))
    Steps.check(msg.contains(s), s"error '$msg' does not contain '$s'")
  }

  private val timeout = 40.ms
  private val fast = RunConfig(fast = true, timeout = Some(timeout))
  private val genSmallNet = Gen.resize(8, genNet(maxNodes = 5))

  /** Tag of an event `rel` after entering a mode at `entry`: time adds; at the entry time,
    * microsteps also add.
    */
  private def shift(rel: Tag, entry: Tag): Tag =
    if rel.time == 0 then Tag(entry.time, entry.microstep + rel.microstep)
    else Tag(entry.time + rel.time, rel.microstep)

  private def sameNodes(got: Map[Int, String], exp: Map[Int, String]): Boolean =
    exp.keys.forall(j => got(j) == exp(j))

  Then(
    """for any network, a copy in the old mode stops at the switch and a copy in the new mode starts fresh one microstep later"""
  ) { () =>
    val prop = Prop.forAllNoShrink(genSmallNet, Gen.choose(1L, 30L)) { (spec, s) =>
      val switch = s.ms
      val entry = Tag(switch.toNanos, 1)
      val before = Ordering[Tag].lt(_, entry)
      val alone = family.runSync(RNet(spec), fast)
      val modal = family.runSync(ModeSwitched(spec, switch), fast)
      val prefix = alone.trace.filter(e => before(e.tag))
      val rest = simulate(spec, timeout.toNanos - switch.toNanos).map((j, fs) =>
        j -> fs.map(f => f.copy(tag = shift(f.tag, entry))).mkString("\n")
      )
      val exp = spec.nodes.indices.map(j => j -> rest.getOrElse(j, "")).toMap
      (fired(modal.trace, "main.x", spec) == fired(prefix, "main", spec)) :| s"mode a\n$spec" &&
      sameNodes(fired(modal.trace, "main.y", spec), exp) :| s"mode b\n$spec"
    }
    PropertyCheck.run("ModeSwitchesAtEndOfTag", prop, minSuccessfulTests = 150).orThrow
  }

  Then(
    """for any network, history entry resumes the old mode shifted by the time it was inactive"""
  ) { () =>
    val prop =
      Prop.forAllNoShrink(genSmallNet, Gen.choose(1L, 20L), Gen.choose(1L, 15L)) {
        (spec, s1ms, gap) =>
          val (s1, s2) = (s1ms.ms, (s1ms + gap).ms)
          val away = s2.toNanos - s1.toNanos
          val lt = Ordering[Tag].lt
          val limit = Tag(timeout.toNanos, 0)
          val alone = family.runSync(RNet(spec), fast)
          val modal = family.runSync(ModeToggled(spec, s1, s2), fast)
          val x = modal.trace.filter(_.reaction.startsWith("main.x."))
          val before = (e: TraceEntry) => lt(e.tag, Tag(s1.toNanos, 1))
          val inactive = x.filter(e => !before(e) && e.tag.time < s2.toNanos)
          // After the instant of re-entry: the plain run after s1, shifted by the time away. Events
          // at the switch instants themselves are not compared.
          val after = x.filter(_.tag.time > s2.toNanos)
          val exp = alone.trace
            .filter(_.tag.time > s1.toNanos)
            .map(e => e.copy(tag = Tag(e.tag.time + away, e.tag.microstep)))
            .filterNot(e => lt(limit, e.tag))
          (fired(x.filter(before), "main.x", spec) ==
            fired(alone.trace.filter(before), "main", spec)) :| s"before\n$spec" &&
          inactive.isEmpty :| s"inactive\n$spec" &&
          (fired(after, "main.x", spec) == fired(exp, "main", spec)) :| s"after\n$spec"
      }
    PropertyCheck.run("HistoryEntry", prop, minSuccessfulTests = 150).orThrow
  }

  Given("""the MultipleOutputFeeder program with a second {word} source of "count" {string}""") {
    (second: String, where: String) =>
      program = Some(() => ModeUpstream.FeederClashMain(where, second))
  }

  Then("""no modal reactor runs reactions of two of its modes at one tag""") { () =>
    twoModesAtOneTag(program.get(), run).foreach(m => throw AssertionError(m))
  }

  Then(
    """for any network in two modes with random switches, no modal reactor runs two modes at one tag"""
  ) { () =>
    val prop =
      Prop.forAllNoShrink(genSmallNet, Gen.choose(1L, 20L), Gen.choose(0L, 15L)) {
        (spec, s1ms, gap) =>
          val (s1, s2) = (s1ms.ms, (s1ms + gap).ms)
          val progs = Vector[() => Reactor](
            () => ModeSwitched(spec, s1),
            () => ModeToggled(spec, s1, s2),
            () => ModeNestedTop(gap % 2 == 0)
          )
          Prop.all(progs.map { p =>
            val clash = twoModesAtOneTag(p(), family.runSync(p(), fast))
            clash.isEmpty :| s"$clash\n$spec"
          }*)
      }
    PropertyCheck.run("OneActiveMode", prop, minSuccessfulTests = 100).orThrow
  }
