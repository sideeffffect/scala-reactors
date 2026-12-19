package reactors

import language.experimental.captureChecking

import scala.annotation.implicitNotFound

/** An effect capability that a reaction declares on its builder with `uses[C]` (feature 034).
  * Declaring `C` adds `C` to the effect set `E` of the body's `Ctx[E]`, so the operations of `C`'s
  * companion ([[Io]], [[Rng]]) find their `Ctx[C]`. The engine records the declaration and checks
  * it at run time too.
  */
@caps.assumeSafe
sealed trait Capability

@caps.assumeSafe
object Capability:

  /** The capabilities, at run time. */
  enum Kind:
    case Io, Rng

  /** The run-time kind of capability `C` (`uses[C]` needs one). */
  @implicitNotFound("${C} is not an effect capability: use uses[Io] or uses[Rng]")
  sealed trait Of[C <: Capability]:
    def kind: Kind

  given io: Of[reactors.Io] with
    def kind: Kind = Kind.Io

  given rng: Of[reactors.Rng] with
    def kind: Kind = Kind.Rng

/** External I/O: console, files, network. A body may do I/O only through this object, and only if
  * its builder declares `uses[Io]`. Such a reaction is not pure: its effects are outside the
  * program, so the engine never runs it twice (see [[RunConfig.verifyDeterminism]]). `BodyCheck`
  * rejects direct I/O (`println`, `Console`, `java.io`, `java.nio`, `java.net`, ...) in every body.
  */
@caps.assumeSafe
sealed trait Io extends Capability

@caps.assumeSafe
object Io:
  private final val missing =
    "I/O needs `uses[Io]` on the reaction builder (then call Io.println, Io.readFile, ...)"

  def print(x: Any)(using @implicitNotFound(missing) c: Ctx[Io]): Unit =
    c.rc.io.print(String.valueOf(x))
  def println(x: Any)(using @implicitNotFound(missing) c: Ctx[Io]): Unit =
    c.rc.io.print(s"$x\n")

  /** To standard error. */
  def eprintln(x: Any)(using @implicitNotFound(missing) c: Ctx[Io]): Unit =
    c.rc.io.eprint(s"$x\n")

  /** One line of standard input, None at its end. */
  def readLine()(using @implicitNotFound(missing) c: Ctx[Io]): Option[String] =
    c.rc.io.readLine()

  def readFile(path: String)(using @implicitNotFound(missing) c: Ctx[Io]): String =
    c.rc.io.readFile(path)
  def writeFile(path: String, text: String)(using @implicitNotFound(missing) c: Ctx[Io]): Unit =
    c.rc.io.writeFile(path, text, append = false)
  def appendFile(path: String, text: String)(using @implicitNotFound(missing) c: Ctx[Io]): Unit =
    c.rc.io.writeFile(path, text, append = true)
  def fileExists(path: String)(using @implicitNotFound(missing) c: Ctx[Io]): Boolean =
    c.rc.io.fileExists(path)

  /** The body of an HTTP(S) GET of `url`. */
  def httpGet(url: String)(using @implicitNotFound(missing) c: Ctx[Io]): String =
    c.rc.io.httpGet(url)

/** Deterministic random numbers. A body gets them only if its builder declares `uses[Rng]`. The
  * numbers of one reaction run depend only on the program seed ([[RunConfig.seed]], LF target
  * property `seed`), the tag (relative to the start) and the reaction's full name: the same seed
  * gives the same run on every family and every worker count. A reaction that uses `Rng` is still
  * pure.
  */
@caps.assumeSafe
sealed trait Rng extends Capability

@caps.assumeSafe
object Rng:
  private final val missing =
    "random numbers need `uses[Rng]` on the reaction builder (then call Rng.nextInt, ...)"

  def nextLong()(using @implicitNotFound(missing) c: Ctx[Rng]): Long = c.rc.random.nextLong()
  def nextInt()(using @implicitNotFound(missing) c: Ctx[Rng]): Int = c.rc.random.nextInt()

  /** Uniform in `[0, bound)`; `bound` must be positive. */
  def nextInt(bound: Int)(using @implicitNotFound(missing) c: Ctx[Rng]): Int =
    c.rc.random.nextInt(bound)

  /** Uniform in `[lo, hi)`. */
  def between(lo: Int, hi: Int)(using @implicitNotFound(missing) c: Ctx[Rng]): Int =
    if hi <= lo then throw IllegalArgumentException(s"empty range [$lo, $hi)")
    lo + c.rc.random.nextInt(hi - lo)

  /** Uniform in `[0, 1)`. */
  def nextDouble()(using @implicitNotFound(missing) c: Ctx[Rng]): Double = c.rc.random.nextDouble()
  def nextBoolean()(using @implicitNotFound(missing) c: Ctx[Rng]): Boolean =
    c.rc.random.nextLong() < 0

  /** `xs` in a random order (Fisher–Yates). */
  def shuffle[T](xs: List[T])(using @implicitNotFound(missing) c: Ctx[Rng]): List[T] =
    xs.indices.reverse
      .foldLeft(xs.toVector) { (v, i) =>
        val j = c.rc.random.nextInt(i + 1)
        v.updated(i, v(j)).updated(j, v(i))
      }
      .toList
