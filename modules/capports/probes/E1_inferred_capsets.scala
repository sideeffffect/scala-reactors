// (e) Capture-set parameters inferred from arguments (E87/E88): do they widen to the body?
package probe
import language.experimental.captureChecking

object Infer:
  def r2[T^, E^](t: Port[?]^{T}, e: Port[?]^{E})(body: Ctx ?->{T, E} Unit): Unit = ()
  def rL[T^ <: {caps.any.only[caps.Unscoped]}, E^ <: {caps.any.only[caps.Unscoped]}](
      ts: List[Port[?]^{T}], es: List[Port[?]^{E}])(body: Ctx ?->{T, E} Unit): Unit = ()
  final class B[T^, E^](ts: List[Port[?]^{T}], es: List[Port[?]^{E}]):
    def apply(body: Ctx ?->{T, E} Unit): Unit = ()

final class R extends CapReactor:
  val a: Port[Int]^ = input[Int]
  val x: Port[Int]^ = output[Int]
  val y: Port[Int]^ = output[Int]
  Infer.r2(a, x)(y.set(a.get))                 // E1a: y undeclared: should fail
  Infer.rL(List(a), List(x))(y.set(a.get))     // E1b: same with lists
  Infer.r2[{a.rd}, {x}](a, x)(y.set(a.get))    // E1c: explicit arguments: must fail
