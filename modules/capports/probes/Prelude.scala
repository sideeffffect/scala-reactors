// Minimal copy of the capports design (CapPorts.scala) for compiler probes. Not part of the build.
package probe

import language.experimental.captureChecking

final class Ctx extends caps.SharedCapability

final class Local extends caps.Mutable

sealed trait Element extends caps.Mutable

final class Port[T] extends Element:
  def get(using Ctx): T = ???
  update def set(v: T)(using Ctx): Unit = ()

final class State[T](val scope: Local^):
  def get(using Ctx): T = ???
  def set(v: T)(using Ctx): Unit = ()

final class Builder[C^](effects: Vector[String]):
  def effects(e1: Port[?]^): Builder[{C, e1}] = Builder(effects :+ "e")
  def apply(body: Ctx ?->{C} Unit): Unit = ()

abstract class CapReactor extends caps.Mutable:
  val local: Local^ = Local()
  protected def input[T]: Port[T]^ = Port()
  protected def output[T]: Port[T]^ = Port()
  protected update def state[T](init: T): State[T]^{local} = State(local)
  protected update def reaction(t1: Element^): Builder[{t1.rd, local}] = Builder(Vector.empty)

// Core-DSL-like message ports for probe (d): the body must be pure (`?->`), as in safe mode.
final class MCtx
final class MPort[T]:
  def get(using MCtx): T = ???
  def set(v: T)(using MCtx): Unit = ()
  def give(consume v: T^)(using MCtx): Unit = ()
class MReactor:
  def mport[T]: MPort[T] = MPort()
  def mreaction(body: MCtx ?-> Unit): Unit = ()
