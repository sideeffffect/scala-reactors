package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking

import caps.unsafe.unsafeAssumePure

// Mutable messages. Under separation checking a received value is read-only (`get`), so a
// message stays immutable by default. Two ways to send or change a mutable one:

extension [T](p: Port[T])

  /** A fresh copy of the value that the reader may change (LF `mutable input`). Other readers do
    * not see the change. A read: the port must be declared, as for `get`. In safe mode it is also
    * the way to read a mutable message: `in.get(0)` on an array makes the body capture the read
    * capability of the message, and a body is pure.
    */
  @caps.assumeSafe
  def take(using c: Ctx[Nothing], cp: Copy[? <: T]): T^ =
    // `T` may carry a read-only capture set; the given is for the pure type.
    cp.asInstanceOf[Copy[T]].copy(p.get)

  /** Sends a mutable value without a copy, as `set`. `consume`: the caller cannot use `v` after
    * it, so no reader sees a later change.
    */
  @caps.assumeSafe
  def give(consume v: T^)(using c: Ctx[p.type & p.Group]): Unit = c.rc.write(p, v.unsafeAssumePure)
