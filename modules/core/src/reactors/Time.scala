package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking
import language.experimental.safe // safe code may use its top-level definitions

/** A span of logical or physical time, in nanoseconds. */
opaque type Duration = Long

object Duration:
  given CanEqual[Duration, Duration] = CanEqual.derived

  val Zero: Duration = 0L

  /** LF `forever`. */
  val Forever: Duration = Long.MaxValue

  /** LF `never`. */
  val Never: Duration = Long.MinValue

  def nanos(n: Long): Duration = n

  def fromJava(d: java.time.Duration): Duration = d.toNanos

  /** Unit names accepted by LF, in nanoseconds per unit. */
  val units: Map[String, Long] = Map(
    "ns" -> 1L,
    "nsec" -> 1L,
    "nsecs" -> 1L,
    "us" -> 1000L,
    "usec" -> 1000L,
    "usecs" -> 1000L,
    "ms" -> 1000000L,
    "msec" -> 1000000L,
    "msecs" -> 1000000L,
    "s" -> 1000000000L,
    "sec" -> 1000000000L,
    "secs" -> 1000000000L,
    "second" -> 1000000000L,
    "seconds" -> 1000000000L,
    "min" -> 60000000000L,
    "mins" -> 60000000000L,
    "minute" -> 60000000000L,
    "minutes" -> 60000000000L,
    "h" -> 3600000000000L,
    "hour" -> 3600000000000L,
    "hours" -> 3600000000000L,
    "d" -> 86400000000000L,
    "day" -> 86400000000000L,
    "days" -> 86400000000000L,
    "week" -> 604800000000000L,
    "wk" -> 604800000000000L,
    "weeks" -> 604800000000000L
  )

  def of(value: Long, unit: String): Option[Duration] =
    units.get(unit).map(value * _)

  extension (d: Duration)
    def toNanos: Long = d

    /** reactor-c `lf_time_add`: saturates; `never` wins over `forever`. */
    def +(o: Duration): Duration =
      if d == Never || o == Never then Never
      else if d == Forever || o == Forever then Forever
      else
        val r = d + o
        if o > 0 && r < d then Forever
        else if o < 0 && r > d then Never
        else r

    /** reactor-c `lf_time_subtract`: saturates. */
    def -(o: Duration): Duration =
      if d == Never || o == Forever then Never
      else if d == Forever || o == Never then Forever
      else
        val r = d - o
        if o < 0 && r < d then Forever
        else if o > 0 && r > d then Never
        else r
    def *(k: Long): Duration = d * k
    def isZero: Boolean = d == 0L
    def isPositive: Boolean = d > 0L
    def max(o: Duration): Duration = math.max(d, o)
    def min(o: Duration): Duration = math.min(d, o)
    def compare(o: Duration): Int = java.lang.Long.compare(d, o)
    def <(o: Duration): Boolean = d < o
    def <=(o: Duration): Boolean = d <= o
    def toJava: java.time.Duration = java.time.Duration.ofNanos(d)

    /** LF source form, for example `10 ms`, `0`, `forever`. */
    def show: String =
      if d == Forever then "forever"
      else if d == Never then "never"
      else if d == 0L then "0"
      else
        val units = List(
          "week" -> 604800000000000L,
          "d" -> 86400000000000L,
          "h" -> 3600000000000L,
          "min" -> 60000000000L,
          "s" -> 1000000000L,
          "ms" -> 1000000L,
          "us" -> 1000L,
          "ns" -> 1L
        )
        val (u, k) = units.find((_, k) => d % k == 0).getOrElse("ns" -> 1L)
        s"${d / k} $u"

  given Ordering[Duration] = Ordering.Long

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

/** A superdense tag: absolute time in ns plus microstep. Ordered lexicographically. */
final case class Tag(time: Long, microstep: Long) derives CanEqual:

  /** reactor-c `lf_delay_tag`: delay 0 gives the next microstep; d > 0 gives (t + d, 0). Saturates:
    * `never` stays `never`; `forever` or an overflow gives `forever`.
    */
  def delay(d: Duration): Tag =
    if time == Long.MinValue then this
    else if time == Long.MaxValue then Tag.Forever
    else if d.toNanos <= 0L then
      if microstep == Long.MaxValue then Tag.Forever else Tag(time, microstep + 1)
    else if d == Duration.Forever || time >= Long.MaxValue - d.toNanos then Tag.Forever
    else Tag(time + d.toNanos, 0L)

  /** The next tag: one microstep later; after the largest microstep, (t + 1 ns, 0). */
  def nextMicrostep: Tag =
    if microstep != Long.MaxValue then Tag(time, microstep + 1)
    else if time == Long.MaxValue then Tag.Forever
    else Tag(time + 1, 0L)

  /** reactor-c `lf_tag_latest_earlier`: the latest tag before this one. */
  def latestEarlier: Tag =
    if this == Tag.Forever || this == Tag.Never then this
    else if microstep == 0L then Tag(time - 1, Long.MaxValue)
    else Tag(time, microstep - 1)

  /** reactor-c `lf_delay_strict`: the latest tag before this one delayed by `d` (`None`: no delay,
    * the tag itself; 0: the next microstep).
    */
  def delayStrict(d: Option[Duration]): Tag = d match
    case None                             => this
    case Some(x) if !x.isPositive         => delay(x)
    case Some(x) if x == Duration.Forever => Tag.Forever
    case Some(x)                          =>
      val r = delay(x)
      if r.time == Long.MaxValue || r.time == Long.MinValue then r
      else Tag(r.time - 1, Long.MaxValue)

  def relativeTo(start: Long): Tag = Tag(time - start, microstep)

  override def toString: String = s"($time, $microstep)"

object Tag:
  val Forever: Tag = Tag(Long.MaxValue, Long.MaxValue)

  /** reactor-c `NEVER_TAG`: earlier than every tag. */
  val Never: Tag = Tag(Long.MinValue, 0L)

  given Ordering[Tag] with
    def compare(a: Tag, b: Tag): Int =
      val c = java.lang.Long.compare(a.time, b.time)
      if c != 0 then c else java.lang.Long.compare(a.microstep, b.microstep)
