package reactors.cap

import language.experimental.safe

import scala.annotation.implicitNotFound

import reactors.{Duration, PhysicalTime, Tag}

// Top-level helpers for bodies. This file is compiled in safe mode, so safe code may call them
// (a top-level definition cannot be marked `@caps.assumeSafe`).

def tag(using c: Ctx): Tag = c.tag
def elapsed(using c: Ctx): Duration = c.elapsed
def startTime(using c: Ctx): Long = c.startTime
def elapsedTag(using c: Ctx): Tag = c.elapsedTag

/** The tag at which the value on `p` was intended (federated: the sender's tag). */
def intendedTag[T](p: Port[T])(using c: Ctx): Option[Tag] = p.intendedTag
extension (s: Strategy)
  /** Expiry of `w` (a watchdog of a supervised child) is a fault (see [[reactors.Strategy]]). */
  def watch(w: Watchdog): Strategy = Strategy.watching(s, w)

/** LF `interleaved(b.out)`: the channels of bank ports, member-minor. */
def interleaved[T](m: Multiport[T]^): Multiport[T]^{m} = Multiport.interleaved(m)
def physicalTime(using @implicitNotFound(clock) c: ClockCtx): PhysicalTime = c.physicalTime
def requestStop()(using c: Ctx): Unit = c.requestStop()
def physicalNow(using @implicitNotFound(clock) c: ClockCtx): PhysicalTime = c.physicalNow
def physicalElapsed(using @implicitNotFound(clock) c: ClockCtx): Duration = c.physicalElapsed
def sleep(d: Duration)(using @implicitNotFound(clock) c: ClockCtx): Unit = c.sleep(d)
def checkDeadline(invokeHandler: Boolean = true)(using
    @implicitNotFound(deadline) c: PhysicalCtx
): Boolean =
  c.checkDeadline(invokeHandler)
def updateDeadline(d: Duration)(using @implicitNotFound(deadline) c: PhysicalCtx): Unit =
  c.updateDeadline(d)

private final val clock =
  "physical time needs `withPhysicalTime` (or `physicalReaction`) on the reaction builder"
private final val deadline =
  "deadline operations need `withPhysicalTime` (or `physicalReaction`); a watchdog handler has none"

// What a reactor program needs from the engine package: `import reactors.cap.*` is enough.
export reactors.{
  Codec,
  Coordination,
  Copy,
  Fault,
  FaultKind,
  Host,
  IoDriver,
  LfOptions,
  OnUnhandledFault,
  PhysicalHandle,
  Policy,
  ReactorError,
  RestartScope,
  RunConfig,
  RunResult,
  Tag,
  Warning
}
export reactors.{ns, us, ms, sec, minutes, hours, days, weeks}

// The opaque time types by alias, not by `export`: an exported opaque companion forwards its
// extension methods with the underlying type (`physicalNow - 5L` compiled), and hides some of
// them (compiler findings P3-F14, P3-F16).
type Duration = reactors.Duration
val Duration: reactors.Duration.type = reactors.Duration
type PhysicalTime = reactors.PhysicalTime
val PhysicalTime: reactors.PhysicalTime.type = reactors.PhysicalTime
