package reactors

import language.experimental.safe

// The top-level functions of the DSL. This file is compiled in safe mode, so safe code (generated
// LF code) may call them: a top-level definition cannot be marked `@caps.assumeSafe`.

/** Time literals: `10.ms`, `1.sec`. */
extension (n: Long)
  def ns: Duration = Duration.nanos(n)
  def us: Duration = Duration.nanos(n * 1000L)
  def ms: Duration = Duration.nanos(n * 1000000L)
  def sec: Duration = Duration.nanos(n * 1000000000L)
  def minutes: Duration = Duration.nanos(n * 60000000000L)
  def hours: Duration = Duration.nanos(n * 3600000000000L)
  def days: Duration = Duration.nanos(n * 86400000000000L)
  def weeks: Duration = Duration.nanos(n * 604800000000000L)

extension (n: Int)
  def ns: Duration = Duration.nanos(n.toLong)
  def us: Duration = Duration.nanos(n * 1000L)
  def ms: Duration = Duration.nanos(n * 1000000L)
  def sec: Duration = Duration.nanos(n * 1000000000L)
  def minutes: Duration = Duration.nanos(n * 60000000000L)
  def hours: Duration = Duration.nanos(n * 3600000000000L)
  def days: Duration = Duration.nanos(n * 86400000000000L)
  def weeks: Duration = Duration.nanos(n * 604800000000000L)

/** Interleaves the ports of a bank: channel `p` of each member in turn (LF `interleaved(...)`). */
def interleaved[T](ps: BankPorts[T]): Interleaved[T] {
  type Dir = ps.Dir; type Owner = ps.Owner; type Up = ps.Up
} =
  ps.interleaved

extension (a: Action[Unit])
  def schedule()(using c: Ctx[a.type]): Unit = c.rc.schedule(a, (), Duration.Zero)

// Helpers usable inside imperative reaction bodies.

def tag(using c: Ctx[Nothing]): Tag = c.tag
def elapsed(using c: Ctx[Nothing]): Duration = c.elapsed
def startTime(using c: Ctx[Nothing]): Long = c.startTime

/** Switches to mode `m` at the end of the tag: the reaction must declare `m.reset` or `m.history`
  * (LF `lf_set_mode`).
  */
def setMode(m: Mode)(using c: Ctx[m.reset.type & m.history.type]): Unit = c.rc.setMode(m)
def requestStop()(using c: Ctx[Nothing]): Unit = c.rc.requestStop()

/** Physical time when the reaction started. */
def physicalTime(using c: PhysicalCtx[Nothing]): PhysicalTime =
  PhysicalTime.fromNanos(c.physicalTime)

/** LF `lf_time_physical()`. See [[PhysicalCtx.physicalNow]]. */
def physicalNow(using c: PhysicalCtx[Nothing]): PhysicalTime =
  PhysicalTime.fromNanos(c.physicalNow())

/** LF `lf_time_physical_elapsed()`: physical time now since the start of the run. */
def physicalElapsed(using c: PhysicalCtx[Nothing]): Duration =
  Duration.nanos(c.physicalNow() - c.startTime)

/** LF `lf_sleep(d)`. See [[PhysicalCtx.sleep]]. */
def sleep(d: Duration)(using c: PhysicalCtx[Nothing]): Unit = c.sleep(d)

/** LF `lf_check_deadline(self, invoke)`. See [[PhysicalCtx.checkDeadline]]. */
def checkDeadline(invokeHandler: Boolean = true)(using c: PhysicalCtx[Nothing]): Boolean =
  c.checkDeadline(invokeHandler)

/** LF `lf_update_deadline(self, d)`. See [[PhysicalCtx.updateDeadline]]. */
def updateDeadline(d: Duration)(using c: PhysicalCtx[Nothing]): Unit = c.updateDeadline(d)

/** LF `in->intended_tag`, absolute. See [[ReactionContext.intendedTag]]. */
def intendedTag[T](p: Port[T])(using c: Ctx[Nothing]): Option[Tag] = c.rc.intendedTag(p)

/** Current tag relative to the start time. */
def elapsedTag(using c: Ctx[Nothing]): Tag = c.tag.relativeTo(c.startTime)
