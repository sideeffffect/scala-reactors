// (a) Self type narrows what `this` captures.
package probe
import language.experimental.captureChecking

final class R extends CapReactor:
  this: R^{local} =>
  val a: Port[Int]^ = input[Int]
  val x: Port[Int]^ = output[Int]
  def twice(v: Int): Int = v * 2
  reaction(a).effects(x)(x.set(twice(a.get)))
