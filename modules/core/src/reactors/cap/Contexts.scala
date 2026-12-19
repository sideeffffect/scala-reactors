package reactors.cap

import language.experimental.captureChecking

import scala.annotation.implicitNotFound

import reactors.{Duration, PhysicalTime, ReactionContext, ReactorError, Tag}

// Contexts are capabilities: a body gets one as a `?->` parameter, so it cannot escape the body
// (capture checking). Without one, no element can be read or written (not in a constructor, not
// on another thread). One run-time object implements all of them; the static types of the body's
// parameters decide what the body may call.
//
// Each context is its own parameter of the body, of a capability class with marker type
// arguments: `(Context[K], Uses[U], CanThrow[X]) ?->{C} Unit`. Not an intersection (the capture
// set of `A & B` is the meet of both, so `Ctx & Io` passes for pure and a closure over it escapes)
// and not a type parameter for the context type (instantiated with a capability class, it gets a
// root capability of the calling class, which then counts as captured by every body).

/** What every context has: the engine's context of the running reaction. */
@caps.assumeSafe
sealed trait Base extends caps.SharedCapability:
  private[cap] val rc: ReactionContext

/** Which clocks a body may read: markers for [[Context]]. `Physical <: Clock <: Logical`, so a
  * physical context is also a clock and a logical one.
  */
@caps.assumeSafe
sealed trait Logical

@caps.assumeSafe
sealed trait Clock extends Logical

@caps.assumeSafe
sealed trait Physical extends Clock

/** The context of a reaction body that may read the clocks `K`: logical time always. */
@caps.assumeSafe
@implicitNotFound(
  "this needs a reaction context: call it inside a reaction body that gives Context[${K}] (Physical: withPhysicalTime, a physical trigger or a deadline handler; Clock: also a watchdog handler)"
)
sealed trait Context[+K] extends Base:
  def tag: Tag = rc.tag

  /** The program's start time (ns since the epoch). */
  def startTime: Long = rc.startTime

  /** Logical time since start. */
  def elapsed: Duration = rc.elapsed

  /** The current tag relative to the start time. */
  def elapsedTag: Tag = rc.tag.relativeTo(rc.startTime)

  /** Stops the program at the next microstep (LF `lf_request_stop`). */
  def requestStop(): Unit = rc.requestStop()

/** The logical context of a reaction body. */
type Ctx = Context[Logical]

/** A context that may also read the physical clock: watchdog handlers. No deadline operations. */
type ClockCtx = Context[Clock]

/** A context that may read physical time and check deadlines: `withPhysicalTime`,
  * `physicalReaction`, deadline and tardy handlers.
  */
type PhysicalCtx = Context[Physical]

object Context:
  extension (c: ClockCtx)
    /** Physical time when the body started. */
    @caps.assumeSafe
    def physicalTime: PhysicalTime = PhysicalTime.fromNanos(c.rc.physicalTime)

    /** LF `lf_time_physical()`. */
    @caps.assumeSafe
    def physicalNow: PhysicalTime = PhysicalTime.fromNanos(c.rc.physicalNow())

    /** LF `lf_time_physical_elapsed()`. */
    @caps.assumeSafe
    def physicalElapsed: Duration = Duration.nanos(c.rc.physicalNow() - c.rc.startTime)

    /** LF `lf_sleep(d)`. */
    @caps.assumeSafe
    def sleep(d: Duration): Unit = c.rc.sleep(d)

  extension (c: PhysicalCtx)
    /** LF `lf_check_deadline(self, invoke)`. */
    @caps.assumeSafe
    def checkDeadline(invokeHandler: Boolean): Boolean = c.rc.checkDeadline(invokeHandler)

    /** LF `lf_update_deadline(self, d)`. */
    @caps.assumeSafe
    def updateDeadline(d: Duration): Unit = c.rc.updateDeadline(d)

/** The effect capabilities a body declares (feature 034): `Uses[Io & Rng]` after `uses[Io]` and
  * `uses[Rng]`. Covariant, so it grants each of them; the operations of [[Io]] and [[Rng]] need it.
  */
@caps.assumeSafe
sealed trait Uses[+V] extends Base

// `Io` and `Rng` name the capabilities in `uses[...]` and hold their operations. They are plain
// markers, not capabilities: a capability type as a type argument gets a root capability of the
// calling class, and the given for it no longer matches.

/** External I/O: console, files, network. Declare with `uses[Io]`. Such a reaction is not pure. */
@caps.assumeSafe
sealed abstract class Io

/** Deterministic random numbers: they depend only on the seed, the tag and the reaction's name.
  * Declare with `uses[Rng]`.
  */
@caps.assumeSafe
sealed abstract class Rng

/** The context of a mutation body: it may change the program's structure (see [[Mut$]]). */
@caps.assumeSafe
@implicitNotFound("this needs a mutation context: call it inside a `mutation` body")
sealed trait Mut extends Base

/** Structural changes, for a mutation body. The engine applies them in call order after the
  * mutation's level.
  */
@caps.assumeSafe
object Mut:

  /** Adds `r` as a child named `name`; its startup reactions run at the current tag. */
  def create[R <: Reactor](name: String, r: R^)(using m: Mut): R^{r} =
    m.rc.change(reactors.Change.Create(name, r.core))
    r

  /** Deletes a child: its shutdown reactions run at the current tag. `consume`: the body cannot
    * use `r` afterwards.
    */
  def delete(consume r: Reactor^)(using m: Mut): Unit = m.rc.change(reactors.Change.Delete(r.core))

  /** Deletes a declared child (a field). A field cannot be passed to a `consume` parameter from a
    * body (nightly 2026-12-18: "refers to enclosing instance"), so here the compiler does not
    * reject a later use; the engine does (the child is gone).
    */
  def deleteChild(r: Reactor)(using m: Mut): Unit = m.rc.change(reactors.Change.Delete(r.core))

  def connect[T](from: Ports[? <: T], to: Ports[T])(using m: Mut): Unit =
    m.rc.change(reactors.Change.Connect(from.portSet, to.portSet, None, physical = false))

  /** A connection with a logical delay (LF `from -> to after d`). */
  def connect[T](from: Ports[? <: T], to: Ports[T], after: Duration)(using m: Mut): Unit =
    m.rc.change(reactors.Change.Connect(from.portSet, to.portSet, Some(after), physical = false))

  def disconnect[T](from: Ports[? <: T], to: Ports[T])(using m: Mut): Unit =
    m.rc.change(reactors.Change.Disconnect(from.portSet, to.portSet))

  /** Puts `child` (a child of the supervisor's reactor) under `s`. */
  def supervise(s: Supervisor^, child: Reactor^)(using m: Mut): Unit =
    m.rc.change(reactors.Change.Supervise(s.core, child.core))

/** The one run-time context; the body sees it through the types its builder declares. */
@caps.assumeSafe
private[cap] final class Live(private[cap] val rc: ReactionContext)
    extends Context[Physical],
      Uses[Nothing],
      Mut

@caps.assumeSafe
object Io:
  private final val missing =
    "I/O needs `uses[Io]` on the reaction builder (then call Io.println, ...)"

  def print(x: Any)(using @implicitNotFound(missing) io: Uses[Io]): Unit =
    io.rc.io.print(String.valueOf(x))
  def println(x: Any)(using @implicitNotFound(missing) io: Uses[Io]): Unit = io.rc.io.print(s"$x\n")

  /** To standard error. */
  def eprintln(x: Any)(using @implicitNotFound(missing) io: Uses[Io]): Unit =
    io.rc.io.eprint(s"$x\n")

  /** One line of standard input, None at its end. */
  def readLine()(using @implicitNotFound(missing) io: Uses[Io]): Option[String] =
    io.rc.io.readLine()
  def readFile(path: String)(using @implicitNotFound(missing) io: Uses[Io]): String =
    io.rc.io.readFile(path)
  def writeFile(path: String, text: String)(using @implicitNotFound(missing) io: Uses[Io]): Unit =
    io.rc.io.writeFile(path, text, append = false)
  def appendFile(path: String, text: String)(using @implicitNotFound(missing) io: Uses[Io]): Unit =
    io.rc.io.writeFile(path, text, append = true)
  def fileExists(path: String)(using @implicitNotFound(missing) io: Uses[Io]): Boolean =
    io.rc.io.fileExists(path)

  /** The body of an HTTP(S) GET of `url`. */
  def httpGet(url: String)(using @implicitNotFound(missing) io: Uses[Io]): String =
    io.rc.io.httpGet(url)

@caps.assumeSafe
object Rng:
  private final val missing =
    "random numbers need `uses[Rng]` on the reaction builder (then call Rng.nextInt, ...)"

  def nextLong()(using @implicitNotFound(missing) r: Uses[Rng]): Long = r.rc.random.nextLong()
  def nextInt()(using @implicitNotFound(missing) r: Uses[Rng]): Int = r.rc.random.nextInt()

  /** Uniform in `[0, bound)`; `bound` must be positive. */
  def nextInt(bound: Int)(using @implicitNotFound(missing) r: Uses[Rng]): Int =
    r.rc.random.nextInt(bound)

  /** Uniform in `[lo, hi)`. */
  def between(lo: Int, hi: Int)(using @implicitNotFound(missing) r: Uses[Rng]): Int =
    if hi <= lo then throw IllegalArgumentException(s"empty range [$lo, $hi)")
    lo + r.rc.random.nextInt(hi - lo)

  /** Uniform in `[0, 1)`. */
  def nextDouble()(using @implicitNotFound(missing) r: Uses[Rng]): Double = r.rc.random.nextDouble()
  def nextBoolean()(using @implicitNotFound(missing) r: Uses[Rng]): Boolean =
    r.rc.random.nextLong() < 0

  /** `xs` in a random order (Fisher–Yates). */
  def shuffle[T](xs: List[T])(using @implicitNotFound(missing) r: Uses[Rng]): List[T] =
    xs.indices.reverse
      .foldLeft(xs.toVector) { (v, i) =>
        val j = r.rc.random.nextInt(i + 1)
        v.updated(i, v(j)).updated(j, v(i))
      }
      .toList

/** The effect capabilities a builder can declare with `uses[C]`. */
@caps.assumeSafe
object Uses:
  @implicitNotFound("${C} is not an effect capability: use uses[Io] or uses[Rng]")
  sealed trait Kind[C]:
    private[cap] def kind: reactors.Capability.Kind

  given io: Kind[Io] with
    private[cap] def kind = reactors.Capability.Kind.Io
  given rng: Kind[Rng] with
    private[cap] def kind = reactors.Capability.Kind.Rng

private[cap] def absent(what: String)(using c: Ctx): Nothing =
  throw ReactorError(s"$what is absent at ${c.elapsedTag}")
