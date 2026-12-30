package examples

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

/** `ResilientFederation.lf` written with the Scala DSL and the library [[DynamicBank]]. Same
  * instance names and reaction order as the LF file, so the traces are equal. Capture-checked, in
  * safe mode.
  */
object ResilientDsl:

  final class Requests extends Reactor:
    type S <: Rec { val i: Int; def withI(v: Int): S }
    def initial: S = Rec.of[S](i = 0)
    val out: Output[Int] = Output[Int]
    val t: Timer = Timer(Duration.Zero, 5.ms)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out) { (s, _) =>
        val reqs = Vector(3, 13, 2, 1, 0, 4, 5, 6)
        (s.withI(s.i + 1), Effects.when(s.i < reqs.size)(out := reqs(s.i)))
      }
    )

  final class Job(req: Int) extends Responder[Int], Stateless:
    val response: Output[Int] = Output[Int]
    val done: Timer = Timer(5.ms)
    override def outputs = Vector(response)
    override def timers = Vector(done)
    override def reactions = Vector(
      Reaction[S].on(startup) { (s, _) =>
        if req == 13 then throw IllegalArgumentException(s"bad request $req")
        (s, Effects.none)
      },
      Reaction[S].on(done).effects(response)((s, _) => (s, response := 2 * req))
    )

  final class Pool extends Stateless:
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    val log: Output[String] = Output[String]
    val bankR: DynamicBank[Int, Int] = DynamicBank[Int, Int](2, Job(_))
    val bank: Child.One[DynamicBank[Int, Int]] = Child(bankR)
    val sup: Supervisor = Supervisor(Strategy.oneForOne.intensity(5, 1.sec), bank)
    override def inputs = Vector(in)
    override def outputs = Vector(out, log)
    override def children = Vector(bank)
    override def supervisors = Vector(sup)
    override def connections = Vector(in ~> bankR.in)
    override def reactions = Vector(
      Reaction[S].on(sup.faults).effects(log) { (s, v) =>
        (s, log := v.get(sup.faults).mkString("; "))
      },
      Reaction[S].on(bankR.out).effects(out)((s, v) => (s, out := v.get(bankR.out).sum))
    )

  final class Primary(hangAt: Duration = 40.ms) extends Reactor:
    type S <: Rec { val last: Int; def withLast(v: Int): S }
    def initial: S = Rec.of[S](last = 0)
    val value: Input[Int] = Input[Int]
    val command: Output[Int] = Output[Int]
    val t: Timer = Timer(Duration.Zero, 10.ms)
    val alive: Watchdog = Watchdog(25.ms)
    override def inputs = Vector(value)
    override def outputs = Vector(command)
    override def timers = Vector(t)
    override def watchdogs = Vector(alive)
    override def reactions = Vector(
      Reaction[S].on(value)((s, v) => (s.withLast(v.get(value)), Effects.none)),
      Reaction[S].on(t).effects(command, alive) { (s, v) =>
        (s, Effects.when(v.elapsed < hangAt)(alive.started() ++ (command := s.last * 2)))
      }
    )

  final class Backup extends Reactor:
    type S <: Rec { val last: Int; def withLast(v: Int): S }
    def initial: S = Rec.of[S](last = 0)
    val value: Input[Int] = Input[Int]
    val command: Output[Int] = Output[Int]
    val t: Timer = Timer(Duration.Zero, 10.ms)
    override def inputs = Vector(value)
    override def outputs = Vector(command)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(value)((s, v) => (s.withLast(v.get(value)), Effects.none)),
      Reaction[S].on(t).effects(command)((s, _) => (s, command := s.last))
    )

  final class Controller extends Stateless:
    val value: Input[Int] = Input[Int]
    val applied: Output[Int] = Output[Int]
    val log: Output[String] = Output[String]
    val pR: Primary = Primary()
    val p: Child.One[Primary] = Child(pR)
    val bR: Backup = Backup()
    val b: Child.One[Backup] = Child(bR)
    val Normal: Mode[S] = Mode[S](initial = true)
    val Degraded: Mode[S] = Mode[S]()
    val sup: Supervisor = Supervisor(
      Strategy.oneForOne
        .watching(pR.alive)
        .on(FaultKind.WatchdogExpired, Directive.switch(Degraded.reset)),
      p
    )
    override def inputs = Vector(value)
    override def outputs = Vector(applied, log)
    override def children = Vector(p, b)
    override def modes = Vector(Normal, Degraded)
    override def supervisors = Vector(sup)
    override def connections = Vector(value ~> pR.value, value ~> bR.value)
    override def reactions = Vector(
      Reaction[S].on(sup.faults).effects(log) { (s, v) =>
        (s, log := v.get(sup.faults).mkString("; "))
      },
      Reaction[S].on(pR.command).effects(applied).inMode(Normal) { (s, v) =>
        (s, applied := v.get(pR.command))
      },
      Reaction[S].on(bR.command).effects(applied).inMode(Degraded) { (s, v) =>
        (s, applied := v.get(bR.command))
      }
    )

  final class ResilientFederation extends Federation(Coordination.Decentralized):
    val srcR: Requests = Requests()
    val src: Federate[Requests] = Federate(srcR)
    val poolR: Pool = Pool()
    val pool: Federate[Pool] = Federate(poolR, maxwait = Some(10.ms))
    val ctlR: Controller = Controller()
    val ctl: Federate[Controller] = Federate(ctlR) // LF `@maxwait(forever)` = no maxwait
    override def children = Vector(src, pool, ctl)
    override def connections = Vector(
      Federation.link(src.port(srcR.out), pool.port(poolR.in)),
      Federation.link(pool.port(poolR.out), ctl.port(ctlR.value))
    )
