package reactors

import reactors.typelevel.Runtime

import cats.syntax.all.*
import munit.{CatsEffectSuite, ScalaCheckEffectSuite}
import org.scalacheck.effect.PropF
import org.scalacheck.Gen
import reactors.RandomNetworks.{*, given}

/** Properties of random reactor networks: model-based (runtime vs. reference simulator),
  */
class NetworkPropertySuite extends CatsEffectSuite with ScalaCheckEffectSuite:

  override def scalaCheckTestParameters =
    super.scalaCheckTestParameters.withMinSuccessfulTests(150).withMaxSize(8)

  private val timeout = 40.ms
  private val fast = RunConfig(fast = true, timeout = Some(timeout))

  /** A value without `Shrink`: shrinking a plain `Int` leaves its generator's range. */
  private final case class Fixed[A](value: A)
  private def fixed[A](g: Gen[A]): Gen[Fixed[A]] = g.map(Fixed(_))

  private def assertNodes(got: Map[Int, String], exp: Map[Int, String], spec: NetSpec): Unit =
    exp.keys.toVector.sorted.foreach(j => assertEquals(got(j), exp(j), s"n$j in $spec"))

    }

