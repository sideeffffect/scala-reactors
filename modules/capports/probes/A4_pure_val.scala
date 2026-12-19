// (a) A pure function value field instead of a method.
package probe
import language.experimental.captureChecking

final class R extends CapReactor:
  val a: Port[Int]^ = input[Int]
  val x: Port[Int]^ = output[Int]
  val twice: Int -> Int = v => v * 2
  reaction(a).effects(x)(x.set(twice(a.get)))
