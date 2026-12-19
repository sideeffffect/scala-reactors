// (d) `set` vs `give` of a local mutable array, without other errors in the file.
package probe
import language.experimental.separationChecking

final class M3 extends MReactor:
  val out: MPort[Array[Int]] = mport[Array[Int]]
  mreaction {                    // D3c: set, then change: accepted on 3.10.1 (not checked)
    val a = Array(1, 2)
    out.set(a)
    a(0) = 9
  }
  mreaction {                    // D3e: give, then change: must fail
    val a = Array(1, 2)
    out.give(a)
    a(0) = 9
  }
