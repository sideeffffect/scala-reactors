package reactors.features.steps

import scala.annotation.experimental

import reactors.*
import reactors.features.World

/** A body that throws a checked exception it does not declare (`saferExceptions`, safe mode). */
object TypedFaultSteps:
  val undeclared: String =
    """import language.experimental.captureChecking
      |import language.experimental.safe
      |import language.experimental.saferExceptions
      |import reactors.*
      |
      |class DeviceError(m: String) extends Exception(m)
      |final class Overheated(m: String) extends Exception(m)
      |
      |final class Sensor extends Stateless:
      |  val in: Input[Int] = Input[Int]
      |  override def inputs = Vector(in)
      |  override def reactions = Vector(
      |    Reaction[S].on(in).throws[DeviceError] { (s, v) =>
      |      if v.get(in) > 100 then throw Overheated("hot")
      |      (s, Effects.none)
      |    }
      |  )
      |""".stripMargin

/** Steps of `features/013-supervision` for typed faults (E6). Experimental: the reactors use
  * `.throws`, whose `CanThrow` is experimental (register S8-1).
  */
@experimental
trait TypedFaultSteps extends World:

  Given(
    """a team of counting workers "a", "b", "c" whose supervisor stops by default and resumes on a DeviceError, where worker "a" throws a(n) {string} at {duration}"""
  ) { (e: String, d: Duration) =>
    program = Some(() => TypedFaultReactors.TypedTeam(TypedFaultReactors.deviceStrategy, Set(d), e))
  }

  Given(
    """a team of counting workers "a", "b", "c" under a supervisor with strategy {string}, where worker "a" throws a(n) {string} at {duration}"""
  ) { (st: String, e: String, d: Duration) =>
    program = Some(() => TypedFaultReactors.TypedTeam(SupervisionSteps.strategy(st), Set(d), e))
  }

  Given("""a reaction that throws a checked exception it does not declare with throws""") { () =>
    snippet = Some(TypedFaultSteps.undeclared)
  }
