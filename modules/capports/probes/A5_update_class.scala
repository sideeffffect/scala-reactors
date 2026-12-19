// (a) Helpers in a nested (non-update) class and in a nested object of the reactor.
package probe
import language.experimental.captureChecking

final class R extends CapReactor:
  val a: Port[Int]^ = input[Int]
  val x: Port[Int]^ = output[Int]
  class Helpers:
    def twice(v: Int): Int = v * 2
  val h: Helpers = Helpers()
  object helpers:
    def thrice(v: Int): Int = v * 3
  reaction(a).effects(x)(x.set(h.twice(a.get)))       // A5a: field of a nested class
  reaction(a).effects(x)(x.set(helpers.thrice(a.get))) // A5b: nested object
