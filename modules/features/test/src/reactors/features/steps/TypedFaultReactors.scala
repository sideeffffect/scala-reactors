package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe
import language.experimental.saferExceptions

import reactors.*
import reactors.SupervisionReactors.Worker

/** A checked exception of a device (safe code cannot make `java.io` exceptions: not safe). */
class DeviceError(message: String) extends Exception(message)

/** A [[DeviceError]] that is a timeout. */
final class DeviceTimeout(message: String) extends DeviceError(message)

/** Reactors of `features/013-supervision` for typed faults (E6): bodies that declare checked
  * exceptions with `.throws[X]`, strategies with `onCrash[X]` (capture-checked, safe mode,
  * `saferExceptions`).
  */
object TypedFaultReactors:

  /** A `Worker` whose body declares `DeviceError` and throws `error` (a class name) at the logical
    * times in `failAt`, at microstep 0: `DeviceError`, `DeviceTimeout` (checked, declared) or else
    * an `IllegalStateException` (unchecked).
    */
  final class TypedWorker(failAt: Set[Duration], error: String) extends Reactor:
    type S <: Shapes.N[S]
    def initial: S = Rec.of[S](n = 0)
    val t: Timer = Timer(Duration.Zero, 10.ms)
    val out: Output[Int] = Output[Int]
    override def timers = Vector(t)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out).throws[DeviceError] { (s, v) =>
        if failAt(v.elapsed) && v.tag.microstep == 0 then
          error match
            case "reactors.features.steps.DeviceError"   => throw DeviceError("device")
            case "reactors.features.steps.DeviceTimeout" => throw DeviceTimeout("timeout")
            case _                                       => throw IllegalStateException("boom")
        (s.withN(s.n + 1), out := s.n + 1)
      }
    )

  private def logFaults[S](sup: Supervisor, log: Output[Vector[Fault]]): Reaction[S] =
    Reaction[S].on(sup.faults).effects(log)((s, v) => (s, log := v.get(sup.faults)))

  /** A strategy built in safe code: stop by default, resume a `DeviceError` (and its subclasses).
    */
  val deviceStrategy: Strategy =
    Strategy.oneForOne.otherwise(Directive.Stop).onCrash[DeviceError](Directive.Resume)

  /** Three workers under one supervisor; worker `a` throws `errorA` at `failA`; `log` outputs the
    * faults.
    */
  final class TypedTeam(strategy: Strategy, failA: Set[Duration], errorA: String) extends Stateless:
    val a: Child.One[TypedWorker] = Child(TypedWorker(failA, errorA))
    val b: Child.One[Worker] = Child(new Worker(Set.empty))
    val c: Child.One[Worker] = Child(new Worker(Set.empty))
    val sup: Supervisor = Supervisor(strategy, a, b, c)
    val log: Output[Vector[Fault]] = Output[Vector[Fault]]
    override def children = Vector(a, b, c)
    override def supervisors = Vector(sup)
    override def outputs = Vector(log)
    override def reactions = Vector(logFaults(sup, log))
