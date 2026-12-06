package examples

import reactors.*

/** `ResilientFederation.lf` written with the Scala DSL and the library [[DynamicBank]]. Same
  * instance names and reaction order as the LF file, so the traces are equal.
  */
object ResilientDsl:

  final class Requests extends Reactor:
    val out = output[Int]
    val t = timer(Duration.Zero, 5.ms)
    val i = state(0)
    reaction(t).effects(out) {
      val reqs = Vector(3, 13, 2, 1, 0, 4, 5, 6)
      if i.get < reqs.size then out.set(reqs(i.get))
      i.update(_ + 1)
    }

  final class Job(req: Int) extends Responder[Int]:
    val response = output[Int]
    val done = timer(5.ms)
    reaction(startup) {
      if req == 13 then throw IllegalArgumentException(s"bad request $req")
    }
    reaction(done).effects(response)(response.set(2 * req))

  final class Pool extends Reactor:
    val in = input[Int]
    val out = output[Int]
    val log = output[String]
    val bank = child(DynamicBank[Int, Int](2, Job(_)))
    val sup = supervise(Strategy.oneForOne.intensity(5, 1.sec), bank)
    connect(in, bank.in)
    reaction(sup.faults).effects(log)(log.set(sup.faults.get.mkString("; ")))
    reaction(bank.out).effects(out)(out.set(bank.out.get.sum))

  final class Primary(hangAt: Duration = 40.ms) extends Reactor:
    val value = input[Int]
    val command = output[Int]
    val t = timer(Duration.Zero, 10.ms)
    val last = state(0)
    val alive = watchdog(25.ms)(())
    reaction(value)(last.set(value.get))
    reaction(t).effects(command, alive) {
      if elapsed < hangAt then
        alive.start()
        command.set(last.get * 2)
    }

  final class Backup extends Reactor:
    val value = input[Int]
    val command = output[Int]
    val t = timer(Duration.Zero, 10.ms)
    val last = state(0)
    reaction(value)(last.set(value.get))
    reaction(t).effects(command)(command.set(last.get))

  final class Controller extends Reactor:
    val value = input[Int]
    val applied = output[Int]
    val log = output[String]
    val p = child(Primary())
    val b = child(Backup())
    val Normal = initialMode
    val Degraded = mode
    val sup = supervise(
      Strategy.oneForOne
        .watching(p.alive)
        .on(FaultKind.WatchdogExpired, Directive.Switch(Degraded.reset)),
      p
    )
    connect(value, p.value)
    connect(value, b.value)
    reaction(sup.faults).effects(log)(log.set(sup.faults.get.mkString("; ")))
    inMode(Normal) {
      reaction(p.command).effects(applied)(applied.set(p.command.get))
    }
    inMode(Degraded) {
      reaction(b.command).effects(applied)(applied.set(b.command.get))
    }

  final class ResilientFederation extends Federation(Coordination.Decentralized):
    val src = federate(Requests())
    val pool = federate(Pool(), maxwait = Some(10.ms))
    val ctl = federate(Controller()) // LF `@maxwait(forever)` = no maxwait
    link(src.out(_.out), pool.in(_.in))
    link(pool.out(_.out), ctl.in(_.value))
