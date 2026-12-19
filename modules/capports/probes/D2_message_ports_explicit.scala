// (d) As D1 with explicit field types (the 3.10.1 workaround), to isolate D1b and D1c.
package probe
import language.experimental.separationChecking

final class M2 extends MReactor:
  val in: MPort[Array[Int]] = mport[Array[Int]]
  val out: MPort[Array[Int]] = mport[Array[Int]]
  val got: MPort[Int] = mport[Int]
  mreaction(got.set(in.get(0)))  // D2b: pure body reads an element of a received array
  mreaction {                    // D2c: set of a local mutable array, then change it
    val a = Array(1, 2)
    out.set(a)
    a(0) = 9
  }
  mreaction {                    // D2e: give, then change: must fail
    val a = Array(1, 2)
    out.give(a)
    a(0) = 9
  }
