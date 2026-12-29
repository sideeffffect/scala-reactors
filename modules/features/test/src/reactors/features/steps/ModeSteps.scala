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

/** A modal reactor built from [[ModeSteps.ModeDef]]s. Each mode has a counter in the state; its
  * timer reaction increments it and writes it to `out`; the timer may schedule a mode-local action.
  * Each switch is a reaction of its source mode, triggered by `next` (the indices of the switches
  * due).
  */
final class ModeProbe(defs: Vector[ModeSteps.ModeDef], switches: Vector[ModeSteps.Switch])
    extends Reactor:
  type S <: Rec { val counts: Map[String, Int]; def withCounts(c: Map[String, Int]): S }
  def initial: S = Rec.of[S](counts = defs.map(_.name -> 0).toMap)
  val next = Input[Vector[Int]]
  val out = Output[String]
  private val ms: Map[String, Mode[S]] = defs.map { d =>
    val reset: S => S =
      if d.resetCounter then s => s.withCounts(s.counts.updated(d.name, 0)) else s => s
    d.name -> Mode.named[S](d.name, d.initial, reset)
  }.toMap
  private val acts: Map[String, Action[Unit]] = defs.flatMap { d =>
    d.action.map { delay =>
      d.name -> Action.named[Unit](
        s"${d.name}_act",
        false,
        delay,
        None,
        Policy.Defer,
        "Unit",
        mode = Some(ms(d.name))
      )
    }
  }.toMap
  private val ts: Map[String, Timer] = defs.flatMap { d =>
    d.timer.map((o, p) => d.name -> Timer.named(s"${d.name}_t", o, p, mode = Some(ms(d.name))))
  }.toMap

  override def inputs = Vector(next)
  override def outputs = Vector(out)
  override def modes = defs.map(d => ms(d.name))
  override def timers = defs.flatMap(d => ts.get(d.name))
  override def actions = defs.flatMap(d => acts.get(d.name))
  override def reactions = defs.flatMap { d =>
    val m = Some(ms(d.name))
    val act = acts.get(d.name)
    def none(n: String, t: TriggerRef) =
      Reaction[S](on = Vector(t), mode = m)((s, _) => (s, Effects.none)).named(n)
    val timer = ts.get(d.name).toVector.map { t =>
      Reaction[S](on = Vector(t), effects = Vector[EffectRef](out) ++ act, mode = m) { (s, _) =>
        val c = s.counts(d.name) + 1
        (
          s.withCounts(s.counts.updated(d.name, c)),
          (out := c.toString) ++ act.fold(Effects.none)(_.scheduled(()))
        )
      }.named(s"${d.name}_timer")
    }
    val action = act.toVector.map(a => none(s"${d.name}_action", a))
    val builtins =
      if d.builtins then
        Vector(
          none(s"${d.name}_startup", startup),
          none(s"${d.name}_reset", reset),
          none(s"${d.name}_shutdown", shutdown)
        )
      else Vector.empty
    val sw = switches.zipWithIndex.filter(_._1.from == d.name).map { (w, i) =>
      val target = ms(w.to)
      val transition = if w.history then target.history else target.reset
      val effects = if w.declared then Vector(transition) else Vector.empty
      Reaction[S](on = Vector(next), effects = effects, mode = m) { (s, v) =>
        (s, Effects.when(v.get(next).contains(i))(transition.effect))
      }.named(s"switch_$i")
    }
    timer ++ action ++ builtins ++ sw
  }

/** Drives a [[ModeProbe]] `m`: at each switch time, writes the indices of the switches due. */
final class ModeProbeTop(defs: Vector[ModeSteps.ModeDef], switches: Vector[ModeSteps.Switch])
    extends Stateless:
  val m = Child(ModeProbe(defs, switches))
  private val ts = switches.map(_.at).distinct.map { at =>
    val due = switches.indices.filter(switches(_).at == at).toVector
    Timer.named(s"at_${at.toNanos}", at, None) -> due
  }
  override def children = Vector(m)
  override def timers = ts.map(_._1)
  override def reactions = ts.map { (t, due) =>
    Reaction[S](on = Vector(t), effects = Vector(m(_.next)))((s, _) => (s, m(_.next) := due))
  }

/** A modal reactor whose reaction declares a mode of its child as a target. */
final class ModeForeignTarget extends Stateless:
  val c = Child(ModeProbe(Vector(ModeSteps.ModeDef("x", initial = true)), Vector.empty))
  val a = Mode[Rec](initial = true)
  private val cx = c.reactor.modes.head
  override def children = Vector(c)
  override def modes = Vector(a)
  override def reactions = Vector(
    Reaction[S](on = Vector(startup), effects = Vector(cx.reset), mode = Some(a)) { (s, _) =>
      (s, cx.reset.effect)
    }
  )

/** Inner modal reactor: mode `x` (initial) and `y`, each with a 10 ms timer; `next` goes x -> y. */
final class ModeInner extends Stateless:
  val next = Input[Unit]
  val x = Mode[Rec](initial = true)
  val y = Mode[Rec]()
  val tx = Timer(Duration.Zero, 10.ms, mode = Some(x))
  val ty = Timer(Duration.Zero, 10.ms, mode = Some(y))
  override def inputs = Vector(next)
  override def modes = Vector(x, y)
  override def timers = Vector(tx, ty)
  override def reactions = Vector(
    Reaction[S](on = Vector(tx), mode = Some(x))((s, _) => (s, Effects.none)).named("x_timer"),
    Reaction[S](on = Vector(next), effects = Vector(y.reset), mode = Some(x)) { (s, _) =>
      (s, y.reset.effect)
    }.named("switch_xy"),
    Reaction[S](on = Vector(ty), mode = Some(y))((s, _) => (s, Effects.none)).named("y_timer")
  )

/** Outer modal reactor with [[ModeInner]] in mode `b`. Commands: 1 = a -> b (reset), 2 = inner x ->
  * y, 3 = b -> a (history), 4 = a -> b with `reentry`.
  */
final class ModeOuter(historyReentry: Boolean) extends Stateless:
  val cmd = Input[Int]
  val a = Mode[Rec](initial = true)
  val b = Mode[Rec]()
  val inner = Child(ModeInner(), mode = Some(b))
  private val reentry = if historyReentry then b.history else b.reset
  override def inputs = Vector(cmd)
  override def modes = Vector(a, b)
  override def children = Vector(inner)
  override def reactions = Vector(
    Reaction[S](on = Vector(cmd), effects = Vector(b.reset), mode = Some(a)) { (s, v) =>
      (s, Effects.when(v.get(cmd) == 1)(b.reset.effect))
    },
    Reaction[S](on = Vector(cmd), effects = Vector(reentry), mode = Some(a)) { (s, v) =>
      (s, Effects.when(v.get(cmd) == 4)(reentry.effect))
    },
    Reaction[S](on = Vector(cmd), effects = Vector(inner(_.next)), mode = Some(b)) { (s, v) =>
      (s, Effects.when(v.get(cmd) == 2)(inner(_.next) := ()))
    },
    Reaction[S](on = Vector(cmd), effects = Vector(a.history), mode = Some(b)) { (s, v) =>
      (s, Effects.when(v.get(cmd) == 3)(a.history.effect))
    }
  )

final class ModeNestedTop(historyReentry: Boolean) extends Stateless:
  val outer = Child(ModeOuter(historyReentry))
  private val cmds = Vector(5 -> 1, 12 -> 2, 20 -> 3, 30 -> 4).map { (at, c) =>
    Timer.named(s"cmd$c", at.ms, None) -> c
  }
  override def children = Vector(outer)
  override def timers = cmds.map(_._1)
  override def reactions = cmds.map { (t, c) =>
    Reaction[S](on = Vector(t), effects = Vector(outer(_.cmd)))((s, _) => (s, outer(_.cmd) := c))
  }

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
