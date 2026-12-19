// (b) Bank member ports as capabilities. 3.10.1: vague "Reference `any` ..." (E92).
package probe
import language.experimental.captureChecking

final class Worker extends CapReactor:
  val in: Port[Int]^ = input[Int]
  val out: Port[Int]^ = output[Int]

final class Top extends CapReactor:
  val go: Port[Int]^ = input[Int]
  val ws: Vector[Worker^] = Vector(Worker(), Worker())
  reaction(go).effects(ws(0).in)(ws(0).in.set(go.get)) // B1a: declared member port
  val w0: Worker^ = ws(0)
  reaction(go).effects(w0.in)(w0.in.set(go.get))       // B1b: member through a val
  reaction(go).effects(w0.in)(ws(1).in.set(go.get))    // B1c: undeclared member: must fail
