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

  /** One mode of a [[ModeProbe]]. Its reactions are named `<mode>_<what>`. */
  final case class ModeDef(
      name: String,
      initial: Boolean,
      timer: Option[(Duration, Option[Duration])] = None,
      action: Option[Duration] = None,
      resetCounter: Boolean = false,
      builtins: Boolean = false
  )

  /** At `at`, a reaction of mode `from` sets mode `to`; `declared = false` omits the effect. */
  final case class Switch(
      at: Duration,
      from: String,
      to: String,
      history: Boolean,
      declared: Boolean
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

  /** A tag at which one modal reactor runs reactions of two of its modes, if any. Shutdown
    * reactions at the last tag are exempt: they run for every mode that was ever active.
    */
  def twoModesAtOneTag(main: Reactor, r: RunResult): Option[String] =
    val asm = Assembly.of(main)
    val info = asm.reactions.map(ri => ri.reaction.fqn -> ri).toMap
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
        ms.groupBy(_.owner).collect {
          case (o, xs) if xs.size > 1 => s"$o runs the modes ${xs.mkString(", ")} at $tag"
        }
      }
      .headOption

/** A modal reactor built from [[ModeSteps.ModeDef]]s. Each mode has a counter state; its timer
  * reaction increments it and writes it to `out`; the timer may schedule a mode-local action. Each
  * switch is a reaction of its source mode, triggered by `next` (the indices of the switches due).
  */
final class ModeProbe(modes: Vector[ModeSteps.ModeDef], switches: Vector[ModeSteps.Switch])
    extends Reactor:
  val next: Input[Vector[Int]] = inputNamed("next", "Vector[Int]")
  val out: Output[String] = outputNamed("out", "String")
  private val ms = modes.map(d => d.name -> modeNamed(d.name, d.initial)).toMap

  modes.foreach { d =>
    inMode(ms(d.name)) {
      val count = stateNamed[Int](s"${d.name}_count", () => 0, d.resetCounter, "Int", "0")
      val act =
        d.action.map(delay =>
          actionNamed[Unit](s"${d.name}_act", false, delay, None, Policy.Defer, "Unit")
        )
      d.timer.foreach { (o, p) =>
        val t = timerNamed(s"${d.name}_t", o, p)
        reaction(t).named(s"${d.name}_timer").effects((Vector[EffectRef](out) ++ act)*) {
          count.update(_ + 1)
          out.set(count.get.toString)
          act.foreach(_.schedule(()))
        }
      }
      act.foreach(a => reaction(a).named(s"${d.name}_action")(()))
      if d.builtins then
        reaction(startup).named(s"${d.name}_startup")(())
        reaction(reset).named(s"${d.name}_reset")(())
        reaction(shutdown).named(s"${d.name}_shutdown")(())
      switches.zipWithIndex.filter(_._1.from == d.name).foreach { (s, i) =>
        val target = ms(s.to)
        val effects =
          if !s.declared then Vector.empty
          else Vector(if s.history then target.history else target.reset)
        reaction(next).named(s"switch_$i").effects(effects*) {
          if next.get.contains(i) then setMode(target)
        }
      }
    }
  }

/** Drives a [[ModeProbe]] `m`: at each switch time, writes the indices of the switches due. */
final class ModeProbeTop(modes: Vector[ModeSteps.ModeDef], switches: Vector[ModeSteps.Switch])
    extends Reactor:
  val m: ModeProbe = childNamed("m", ModeProbe(modes, switches))
  switches.map(_.at).distinct.foreach { at =>
    val due = switches.indices.filter(switches(_).at == at).toVector
    val t = timerNamed(s"at_${at.toNanos}", at, None)
    reaction(t).effects(m.next)(m.next.set(due))
  }

/** A modal reactor whose reaction declares a mode of its child as a target. */
final class ModeForeignTarget extends Reactor:
  val c: ModeProbe =
    childNamed("c", ModeProbe(Vector(ModeSteps.ModeDef("x", initial = true)), Vector.empty))
  val a: Mode = modeNamed("a", initial = true)
  private val cx = c.decls.collectFirst { case Decl.ModeDecl(m) => m }.get
  inMode(a)(reaction(startup).effects(cx.reset)(setMode(cx)))

/** Inner modal reactor: mode `x` (initial) and `y`, each with a 10 ms timer; `next` goes x -> y. */
final class ModeInner extends Reactor:
  val next: Input[Unit] = inputNamed("next", "Unit")
  val x: Mode = modeNamed("x", initial = true)
  val y: Mode = modeNamed("y", initial = false)
  inMode(x) {
    val tx = timerNamed("tx", Duration.Zero, Some(10.ms))
    reaction(tx).named("x_timer")(())
    reaction(next).named("switch_xy").effects(y.reset)(setMode(y))
  }
  inMode(y) {
    val ty = timerNamed("ty", Duration.Zero, Some(10.ms))
    reaction(ty).named("y_timer")(())
  }

/** Outer modal reactor with [[ModeInner]] in mode `b`. Commands: 1 = a -> b (reset), 2 = inner x ->
  * y, 3 = b -> a (history), 4 = a -> b with `reentry`.
  */
final class ModeOuter(historyReentry: Boolean) extends Reactor:
  val cmd: Input[Int] = inputNamed("cmd", "Int")
  val a: Mode = modeNamed("a", initial = true)
  val b: Mode = modeNamed("b", initial = false)
  inMode(a) {
    reaction(cmd).effects(b.reset)(if cmd.get == 1 then setMode(b))
    reaction(cmd).effects(if historyReentry then b.history else b.reset)(
      if cmd.get == 4 then setMode(b)
    )
  }
  inMode(b) {
    val inner = childNamed("inner", ModeInner())
    reaction(cmd).effects(inner.next)(if cmd.get == 2 then inner.next.set(()))
    reaction(cmd).effects(a.history)(if cmd.get == 3 then setMode(a))
  }

final class ModeNestedTop(historyReentry: Boolean) extends Reactor:
  val outer: ModeOuter = childNamed("outer", ModeOuter(historyReentry))
  Vector(5 -> 1, 12 -> 2, 20 -> 3, 30 -> 4).foreach { (at, c) =>
    val t = timerNamed(s"cmd$c", at.ms, None)
    reaction(t).effects(outer.cmd)(outer.cmd.set(c))
  }

/** Two copies of a network in modes `a` (initial) and `b`; a reset transition at `switch`. */
final class ModeSwitched(spec: NetSpec, switch: Duration) extends Reactor:
  val a: Mode = modeNamed("a", initial = true)
  val b: Mode = modeNamed("b", initial = false)
  inMode(a) {
    childNamed("x", RNet(spec))
    val t = timerNamed("go", switch, None)
    reaction(t).effects(b.reset)(setMode(b))
  }
  inMode(b)(childNamed("y", RNet(spec)))

/** Copies of a network in modes `a` (initial) and `b`: reset to `b` at `s1`, history back at `s2`.
  */
final class ModeToggled(spec: NetSpec, s1: Duration, s2: Duration) extends Reactor:
  val a: Mode = modeNamed("a", initial = true)
  val b: Mode = modeNamed("b", initial = false)
  inMode(a) {
    childNamed("x", RNet(spec))
    val go = timerNamed("go", s1, None)
    reaction(go).effects(b.reset)(setMode(b))
  }
  inMode(b) {
    childNamed("y", RNet(spec))
    val back = timerNamed("back", s2 - s1, None)
    reaction(back).effects(a.history)(setMode(a))
  }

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
      switches :+= Switch(at, from, to, kind(k), declared = true)
      useProbe()
  }

  Given(
    """at {duration} mode {string} switches to mode {string} without declaring the transition"""
  ) { (at: Duration, from: String, to: String) =>
    switches :+= Switch(at, from, to, history = false, declared = false)
    useProbe()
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

  private var upstreamCfg = fast

  Given("""the modal test program {string} of the LF test suite""") { (n: String) =>
    val (make, cfg) =
      ModeUpstream.programs.getOrElse(n, throw AssertionError(s"no ported program $n"))
    program = Some(make)
    upstreamCfg = cfg
  }

  Given("""the MultipleOutputFeeder program with a second {word} source of "count" {string}""") {
    (second: String, where: String) =>
      program = Some(() => ModeUpstream.FeederClashMain(where, second))
  }

  When("""the program runs with the options of its LF target""") { () =>
    runProgram(upstreamCfg)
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
