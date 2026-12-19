// (d) Ports of a mutable message type (E44-E46), core-DSL style, separation checking.
package probe
import language.experimental.separationChecking

final class M extends MReactor:
  val in = mport[Array[Int]]  // D1a: inferred field type of a mutable message port
  val out = mport[Array[Int]]
  val got = mport[Int]
  mreaction(got.set(in.get(0)))  // D1b: pure body reads an element of a received array
  mreaction {                    // D1c: set of a local mutable array, then change it
    val a = Array(1, 2)
    out.set(a)
    a(0) = 9
  }
  mreaction(in.get(0) = 1)       // D1d: change of a received array: must fail
