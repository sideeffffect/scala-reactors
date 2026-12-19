package reactors.cap

import language.experimental.safe

import scala.annotation.implicitNotFound

import reactors.{Duration, PhysicalTime, Tag}

// Top-level helpers for bodies. This file is compiled in safe mode, so safe code may call them
// (a top-level definition cannot be marked `@caps.assumeSafe`).

def tag(using c: Ctx): Tag = c.tag
def elapsed(using c: Ctx): Duration = c.elapsed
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
