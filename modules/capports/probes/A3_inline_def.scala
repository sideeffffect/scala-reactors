// (a) An inline method: the body sees the inlined code, not `this`.
package probe
import language.experimental.captureChecking

final class R extends CapReactor:
  val a: Port[Int]^ = input[Int]
  val x: Port[Int]^ = output[Int]
  inline def twice(v: Int): Int = v * 2
  reaction(a).effects(x)(x.set(twice(a.get)))
