package examples

import reactors.*

/** `ResilientFederation.lf` written with the Scala DSL and the library [[DynamicBank]]. Same
  * instance names and reaction order as the LF file, so the traces are equal.
  */
object ResilientDsl:

  final class Requests extends Reactor:
    type S <: Rec { val i: Int; def withI(v: Int): S }
    def initial: S = Rec.of[S](i = 0)
    val out = Output[Int]
    val t = Timer(Duration.Zero, 5.ms)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(t), effects = Vector(out)) { (s, _) =>
        val reqs = Vector(3, 13, 2, 1, 0, 4, 5, 6)
        (s.withI(s.i + 1), Effects.when(s.i < reqs.size)(out := reqs(s.i)))
      }
    )

  final class Job(req: Int) extends Responder[Int], Stateless:
    val response = Output[Int]
    val done = Timer(5.ms)
    override def outputs = Vector(response)
    override def timers = Vector(done)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup)) { (s, _) =>
        if req == 13 then throw IllegalArgumentException(s"bad request $req")
        (s, Effects.none)
      },
      Reaction[S](on = Vector(done), effects = Vector(response)) { (s, _) =>
        (s, response := 2 * req)
      }
    )

  final class Pool extends Stateless:
    val in = Input[Int]
    val out = Output[Int]
    val log = Output[String]
    val bank = Child(DynamicBank[Int, Int](2, Job(_)))
    val sup = Supervisor(Strategy.oneForOne.intensity(5, 1.sec), bank)
    override def inputs = Vector(in)
    override def outputs = Vector(out, log)
    override def children = Vector(bank)
    override def supervisors = Vector(sup)
    override def connections = Vector(in ~> bank(_.in))
    override def reactions = Vector(
      Reaction[S](on = Vector(sup.faults), effects = Vector(log)) { (s, v) =>
        (s, log := v.get(sup.faults).mkString("; "))
      },
      Reaction[S](on = Vector(bank(_.out)), effects = Vector(out)) { (s, v) =>
        (s, out := v.get(bank(_.out)).sum)
      }
    )

  final class Primary(hangAt: Duration = 40.ms) extends Reactor:
    type S <: Rec { val last: Int; def withLast(v: Int): S }
    def initial: S = Rec.of[S](last = 0)
    val value = Input[Int]
    val command = Output[Int]
    val t = Timer(Duration.Zero, 10.ms)
    val alive = Watchdog(25.ms)
    override def inputs = Vector(value)
    override def outputs = Vector(command)
    override def timers = Vector(t)
    override def watchdogs = Vector(alive)
    override def reactions = Vector(
      Reaction[S](on = Vector(value)) { (s, v) => (s.withLast(v.get(value)), Effects.none) },
      Reaction[S](on = Vector(t), effects = Vector(command, alive)) { (s, v) =>
        (s, Effects.when(v.elapsed < hangAt)(alive.started() ++ (command := s.last * 2)))
      }
    )

  final class Backup extends Reactor:
    type S <: Rec { val last: Int; def withLast(v: Int): S }
    def initial: S = Rec.of[S](last = 0)
    val value = Input[Int]
    val command = Output[Int]
    val t = Timer(Duration.Zero, 10.ms)
    override def inputs = Vector(value)
    override def outputs = Vector(command)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(value)) { (s, v) => (s.withLast(v.get(value)), Effects.none) },
      Reaction[S](on = Vector(t), effects = Vector(command)) { (s, _) =>
        (s, command := s.last)
      }
    )

  final class Controller extends Stateless:
    val value = Input[Int]
    val applied = Output[Int]
    val log = Output[String]
    val p = Child(Primary())
    val b = Child(Backup())
    val Normal = Mode[S](initial = true)
    val Degraded = Mode[S]()
    val sup = Supervisor(
      Strategy.oneForOne
        .watching(p.reactor.alive)
        .on(FaultKind.WatchdogExpired, Directive.Switch(Degraded.reset)),
      p
    )
    override def inputs = Vector(value)
    override def outputs = Vector(applied, log)
    override def children = Vector(p, b)
    override def modes = Vector(Normal, Degraded)
    override def supervisors = Vector(sup)
    override def connections = Vector(value ~> p(_.value), value ~> b(_.value))
    override def reactions = Vector(
      Reaction[S](on = Vector(sup.faults), effects = Vector(log)) { (s, v) =>
        (s, log := v.get(sup.faults).mkString("; "))
      },
      Reaction[S](on = Vector(p(_.command)), effects = Vector(applied), mode = Some(Normal)) {
        (s, v) => (s, applied := v.get(p(_.command)))
      },
      Reaction[S](on = Vector(b(_.command)), effects = Vector(applied), mode = Some(Degraded)) {
        (s, v) => (s, applied := v.get(b(_.command)))
      }
    )

  final class ResilientFederation extends Federation(Coordination.Decentralized):
    val src = Federate(Requests())
    val pool = Federate(Pool(), maxwait = Some(10.ms))
    val ctl = Federate(Controller()) // LF `@maxwait(forever)` = no maxwait
    override def children = Vector(src, pool, ctl)
    override def connections = Vector(
      Federation.link(src.out(_.out), pool.in(_.in)),
      Federation.link(pool.out(_.out), ctl.in(_.value))
    )
