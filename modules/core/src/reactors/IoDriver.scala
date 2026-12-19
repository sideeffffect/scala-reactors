package reactors

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, StandardOpenOption}

/** The engine side of [[Io]]: where the I/O of `uses[Io]` reactions goes. [[RunConfig.io]] chooses
  * it; tests capture output with [[IoDriver.Recording]].
  */
@caps.assumeSafe
trait IoDriver:
  def print(s: String): Unit
  def eprint(s: String): Unit
  def readLine(): Option[String]
  def readFile(path: String): String
  def writeFile(path: String, text: String, append: Boolean): Unit
  def fileExists(path: String): Boolean
  def httpGet(url: String): String

@caps.assumeSafe
object IoDriver:

  /** The process's console, file system and network. */
  object Default extends IoDriver:
    def print(s: String): Unit = scala.Console.out.print(s)
    def eprint(s: String): Unit = scala.Console.err.print(s)
    def readLine(): Option[String] = Option(scala.io.StdIn.readLine())
    def readFile(path: String): String = Files.readString(Path.of(path), UTF_8)
    def writeFile(path: String, text: String, append: Boolean): Unit =
      val opts =
        if append then Seq(StandardOpenOption.CREATE, StandardOpenOption.APPEND)
        else Seq(StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)
      val _ = Files.writeString(Path.of(path), text, UTF_8, opts*)
    def fileExists(path: String): Boolean = Files.exists(Path.of(path))
    def httpGet(url: String): String =
      val in = java.net.URI(url).toURL.openStream()
      try String(in.readAllBytes(), UTF_8)
      finally in.close()

  /** Keeps console output in memory and serves files from a map; no network. Thread-safe. */
  final class Recording(files0: Map[String, String] = Map.empty, input: List[String] = Nil)
      extends IoDriver:
    private val out = StringBuilder()
    private val err = StringBuilder()
    private var files = files0
    private var lines = input
    def output: String = synchronized(out.toString)
    def errors: String = synchronized(err.toString)
    def file(path: String): Option[String] = synchronized(files.get(path))
    def print(s: String): Unit = synchronized { val _ = out ++= s }
    def eprint(s: String): Unit = synchronized { val _ = err ++= s }
    def readLine(): Option[String] = synchronized {
      val l = lines.headOption
      lines = lines.drop(1)
      l
    }
    def readFile(path: String): String =
      synchronized(files.getOrElse(path, throw java.io.FileNotFoundException(path)))
    def writeFile(path: String, text: String, append: Boolean): Unit = synchronized {
      files = files.updated(path, (if append then files.getOrElse(path, "") else "") + text)
    }
    def fileExists(path: String): Boolean = synchronized(files.contains(path))
    def httpGet(url: String): String = throw java.io.IOException(s"no network in a recording: $url")

/** SplitMix64 (Steele, Lea, Flood 2014): the generator behind [[Rng]]. Small, fast, the same on
  * every JVM, and one instance per reaction run, so no thread shares it.
  */
final class SplitMix(seed: Long):
  private var s = seed

  def nextLong(): Long =
    s += SplitMix.Gamma
    SplitMix.mix(s)

  def nextInt(): Int = (nextLong() >>> 32).toInt

  /** Uniform in `[0, bound)` (Lemire's method with rejection). */
  def nextInt(bound: Int): Int =
    if bound <= 0 then throw IllegalArgumentException(s"bound must be positive: $bound")
    var m = (nextInt().toLong & 0xffffffffL) * bound
    var low = m & 0xffffffffL
    if low < bound then
      val t = (-bound.toLong & 0xffffffffL) % bound
      while low < t do
        m = (nextInt().toLong & 0xffffffffL) * bound
        low = m & 0xffffffffL
    (m >>> 32).toInt

  def nextDouble(): Double = (nextLong() >>> 11).toDouble / (1L << 53).toDouble

object SplitMix:
  private final val Gamma = 0x9e3779b97f4a7c15L

  def mix(z0: Long): Long =
    var z = z0
    z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L
    z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL
    z ^ (z >>> 31)

  /** FNV-1a over the UTF-16 units of `s`: a stable 64-bit hash (`String.hashCode` has 32 bits). */
  def hash(s: String): Long =
    s.foldLeft(0xcbf29ce484222325L)((h, c) => (h ^ c) * 0x100000001b3L)

  /** The generator of one run of reaction `fqn` at `tag` (relative to the start). */
  def forReaction(seed: Long, tag: Tag, fqn: String): SplitMix =
    val h = Seq(tag.time, tag.microstep, hash(fqn)).foldLeft(mix(seed))((h, x) => mix(h ^ x))
    SplitMix(h)
