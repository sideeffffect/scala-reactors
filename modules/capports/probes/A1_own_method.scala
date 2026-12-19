// (a) A body calls a pure method of its own reactor. 3.10.1: "Reference `R.this.rd` is not included".
package probe
import language.experimental.captureChecking

final class R extends CapReactor:
  val a: Port[Int]^ = input[Int]
  val x: Port[Int]^ = output[Int]
  def twice(v: Int): Int = v * 2
  reaction(a).effects(x)(x.set(twice(a.get))) // A1: plain method
