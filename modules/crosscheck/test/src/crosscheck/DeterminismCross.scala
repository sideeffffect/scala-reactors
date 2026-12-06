package crosscheck

import cats.effect.unsafe.implicits.global
import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import io.cucumber.scala.{EN, ScalaDsl}
import org.scalacheck.Prop.propBoolean
import org.scalacheck.{Gen, Prop}
import reactors.*
import reactors.RandomNetworks.{*, given}
import reactors.features.Observer
import reactors.features.steps.DeterminismSteps
import _root_.zio.blocks.async.*

/** The `@cross` scenario of feature 029: both families run the same random networks in one JVM. */
class DeterminismCrossGlue extends ScalaDsl with EN:

  Then(
    """for any network of up to 30 nodes and 1 to 8 workers, Typelevel and ZIO give the same observation"""
  ) { () =>
    val p = Prop.forAll(DeterminismSteps.nets(30)) { spec =>
      Prop.forAllNoShrink(Gen.choose(1, 8)) { w =>
        val cfg = DeterminismSteps.fast.copy(workers = w)
        val tl = reactors.typelevel.Runtime.run(RNet(spec), cfg).unsafeRunSync()
        val zi = reactors.zio.Runtime.run(RNet(spec), cfg).block
        val (a, b) = (Observer.canonical(tl), Observer.canonical(zi))
        (a == b) :| s"$w workers: ${Observer.diff(a, b)}\n$spec"
      }
    }
    PropertyCheck.run("FamiliesAgree", p, 100).orThrow
  }
