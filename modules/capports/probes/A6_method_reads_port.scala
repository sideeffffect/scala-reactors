// (a) A method that reads a declared port: is a call charged with what the method uses, or `this`?
package probe
import language.experimental.captureChecking

final class R extends CapReactor:
  val a: Port[Int]^ = input[Int]
  val x: Port[Int]^ = output[Int]
  def doubled(using Ctx): Int = a.get * 2
  reaction(a).effects(x)(x.set(doubled))
