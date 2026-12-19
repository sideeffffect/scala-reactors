// Baseline: the design itself compiles; an undeclared write is rejected.
package probe
import language.experimental.captureChecking

final class R extends CapReactor:
  val a: Port[Int]^ = input[Int]
  val x: Port[Int]^ = output[Int]
  val y: Port[Int]^ = output[Int]
  reaction(a).effects(x)(x.set(a.get))
  reaction(a).effects(x)(y.set(a.get)) // error expected: y not declared
