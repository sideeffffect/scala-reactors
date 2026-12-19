package examples

import language.experimental.captureChecking

import reactors.cap.*

/** `ResilientFederation.lf` written with the Scala DSL and the library [[DynamicBank]]. Same
  * instance names and reaction order as the LF file, so the traces are equal.
  */
object ResilientDsl:

  final class Requests extends Reactor:
    val out: Output[Int]^ = output[Int]
    val t: Timer^ = timer(Duration.Zero, 5.ms)
    val i: State.Of[Int, this.type]^ = state(0)
    reaction(t).effects(out).writes(i) {
      val reqs = Vector(3, 13, 2, 1, 0, 4, 5, 6)
      if i.get < reqs.size then out.set(reqs(i.get))
      i.update(_ + 1)
    }

  final class Job(req: Int) extends Responder[Int]:
    val response: Output[Int]^ = output[Int]
    val done: Timer^ = timer(5.ms)
    reaction(startup) {
      if req == 13 then throw IllegalArgumentException(s"bad request $req")
    }
    reaction(done).effects(response)(response.set(2 * req))

  final class Pool extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    val log: Output[String]^ = output[String]
    val bank: DynamicBank[Int, Int]^ = child(DynamicBank[Int, Int](2, Job(_)))
    val sup: Supervisor^ = supervise(Strategy.oneForOne.intensity(5, 1.sec), bank)
    connect(in, bank.in)
    reaction(sup.faults).effects(log)(log.set(sup.faults.get.mkString("; ")))
    reaction(bank.out).effects(out)(out.set(bank.out.get.sum))

  final class Primary(hangAt: Duration = 40.ms) extends Reactor:
    val value: Input[Int]^ = input[Int]
    val command: Output[Int]^ = output[Int]
    val t: Timer^ = timer(Duration.Zero, 10.ms)
    val last: State.Of[Int, this.type]^ = state(0)
    val alive: Watchdog^ = watchdog(25.ms)(())
    reaction(value).writes(last)(last.set(value.get))
    reaction(t).effects(command, alive).reads(last) {
      if elapsed < hangAt then
        alive.start()
        command.set(last.get * 2)
    }

  final class Backup extends Reactor:
    val value: Input[Int]^ = input[Int]
    val command: Output[Int]^ = output[Int]
    val t: Timer^ = timer(Duration.Zero, 10.ms)
    val last: State.Of[Int, this.type]^ = state(0)
    reaction(value).writes(last)(last.set(value.get))
    reaction(t).effects(command).reads(last)(command.set(last.get))

  final class Controller extends Reactor:
    val value: Input[Int]^ = input[Int]
    val applied: Output[Int]^ = output[Int]
    val log: Output[String]^ = output[String]
    val p: Primary^ = child(Primary())
    val b: Backup^ = child(Backup())
    val Normal: Mode^ = initialMode
    val Degraded: Mode^ = mode
    val sup: Supervisor^ = supervise(
      Strategy.oneForOne
        .watch(p.alive)
        .on(FaultKind.WatchdogExpired, Directive.Switch(Degraded.reset)),
      p
    )
    connect(value, p.value)
    connect(value, b.value)
    reaction(sup.faults).effects(log)(log.set(sup.faults.get.mkString("; ")))
    inMode(Normal)
    reaction(p.command).effects(applied)(applied.set(p.command.get))
    inMode(Degraded)
    reaction(b.command).effects(applied)(applied.set(b.command.get))
    noMode()

  final class ResilientFederation extends Federation(Coordination.Decentralized):
    val src: Federate[Requests] = federate[Requests](Requests())
    val pool: Federate[Pool] = federate[Pool](Pool(), maxwait = Some(10.ms))
    val ctl: Federate[Controller] = federate[Controller](Controller()) // LF `@maxwait(forever)` = no maxwait
    link(src.out(_.out), pool.in(_.in))
    link(pool.out(_.out), ctl.in(_.value))

  /** The federation, as the engine model (for the runtimes and `Assembly.of`). */
  def program(): reactors.Federation =
    Program.root(ResilientFederation()).asInstanceOf[reactors.Federation]
