package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import io.cucumber.datatable.DataTable
import org.scalacheck.{Gen, Prop}
import reactors.*
import reactors.features.{Steps, World}
import reactors.lf.LfParser
import reactors.tools.{Elaborator, LfProgram, Validator}

import scala.jdk.CollectionConverters.*

object LogicalTimeSteps:
  val ord: Ordering[Tag] = Ordering[Tag]

  private val Max = Long.MaxValue
  private val Min = Long.MinValue

  /** Tags with small microsteps to make ties likely; some near the largest time, forever, never. */
  val genTag: Gen[Tag] =
    val finite =
      for
        t <- Gen.oneOf(
          Gen.choose(0L, 5L),
          Gen.choose(0L, 1L << 50),
          Gen.choose(Max - (1L << 20), Max - 1),
          Gen.choose(Min + 1, Min + (1L << 20))
        )
        m <- Gen.choose(0L, 3L)
      yield Tag(t, m)
    Gen.frequency(8 -> finite, 1 -> Gen.const(Tag.Forever), 1 -> Gen.const(Tag.Never))

  /** Delays: 0, small, large (overflow near the largest time), and forever. */
  val genDelay: Gen[Duration] =
    Gen
      .frequency(
        2 -> Gen.const(0L),
        3 -> Gen.choose(1L, 10L),
        3 -> Gen.choose(1L, 1L << 40),
        2 -> Gen.choose(1L << 40, Max - 1),
        1 -> Gen.const(Max)
      )
      .map(Duration.nanos)

  /** Time values of both signs, near both limits, forever and never. */
  val genTime: Gen[Duration] =
    Gen
      .frequency(
        3 -> Gen.choose(-10L, 10L),
        2 -> Gen.choose(0L, 1L << 40),
        2 -> Gen.choose(Max - (1L << 20), Max - 1),
        2 -> Gen.choose(Min + 1, Min + (1L << 20)),
        2 -> Gen.choose(Min + 1, Max - 1),
        1 -> Gen.const(Max),
        1 -> Gen.const(Min)
      )
      .map(Duration.nanos)

  def isFinite(d: Duration): Boolean = d != Duration.Forever && d != Duration.Never

  /** The saturated value of an exact sum: forever above, never below the 64-bit range. */
  def saturate(exact: BigInt): Duration =
    if exact >= Max then Duration.Forever
    else if exact <= Min then Duration.Never
    else Duration.nanos(exact.toLong)

  /** The delay rules of the spec, as a reference for the properties. */
  def expectedDelay(t: Tag, d: Duration): Tag =
    if t == Tag.Never then t
    else if t.time == Max then Tag.Forever
    else if d.isZero then t.nextMicrostep
    else if d == Duration.Forever || BigInt(t.time) + d.toNanos >= Max then Tag.Forever
    else Tag(t.time + d.toNanos, 0)

  /** Finite, non-zero durations that `show` prints with each unit. */
  val genShowable: Gen[Duration] =
    for
      k <- Gen.oneOf(Duration.units.values.toSeq.distinct)
      n <- Gen.choose(-1000000L, 1000000L)
    yield Duration.nanos(n * k)

  /** `lit` read by the product LF tools: the family's parser, the validator and the elaborator read
    * it as the offset of a timer. None for a parse or validation error.
    */
  def read(lit: String)(using LfParser): Option[Duration] =
    val text = s"target Scala\n\nmain reactor {\n  timer t($lit)\n}\n"
    LfProgram.fromString(text).toOption.flatMap { p =>
      if Validator.validate(p).exists(_.isError) then None
      else Elaborator.assemble(p).toOption.flatMap(_.timers.headOption).map(_.offset)
    }

  def check(name: String, p: Prop): Unit = PropertyCheck.run(name, p).orThrow

/** Steps of `features/001-logical-time`. */
trait LogicalTimeSteps extends World:
  import LogicalTimeSteps.*

  private var origin = Option.empty[Tag]
  private var delayed = Option.empty[Tag]

  private def theTag = origin.getOrElse(sys.error("no tag: a Given step must set one"))
  private def theDelayed = delayed.getOrElse(sys.error("no delayed tag: a When step must set one"))

  Given("""a tag at time {duration} and microstep {int}""") { (t: Duration, m: Int) =>
    origin = Some(Tag(t.toNanos, m.toLong))
  }

  Given("""the tag forever""") { () => origin = Some(Tag.Forever) }

  Given("""the tag never""") { () => origin = Some(Tag.Never) }

  Given("""a tag {duration} before forever""") { (d: Duration) =>
    origin = Some(Tag(Long.MaxValue - d.toNanos, 0L))
  }

  Given("""a tag {duration} after never""") { (d: Duration) =>
    origin = Some(Tag(Long.MinValue + d.toNanos, 0L))
  }

  When("""that tag is delayed by {duration}""") { (d: Duration) =>
    delayed = Some(theTag.delay(d))
  }

  When("""that tag is delayed by forever""") { () =>
    delayed = Some(theTag.delay(Duration.Forever))
  }

  Then("""the delayed tag is at time {duration} and microstep {int}""") { (t: Duration, m: Int) =>
    Steps.equal(theDelayed, Tag(t.toNanos, m.toLong), "delayed tag")
  }

  Then("""the delayed tag is the tag forever""") { () =>
    Steps.equal(theDelayed, Tag.Forever, "delayed tag")
  }

  Then("""the delayed tag is the tag never""") { () =>
    Steps.equal(theDelayed, Tag.Never, "delayed tag")
  }

  Then("""the delayed tag is {duration} before forever at microstep {int}""") {
    (d: Duration, m: Int) =>
      Steps.equal(theDelayed, Tag(Long.MaxValue - d.toNanos, m.toLong), "delayed tag")
  }

  Then("""the delayed tag is {duration} after never at microstep {int}""") {
    (d: Duration, m: Int) =>
      Steps.equal(theDelayed, Tag(Long.MinValue + d.toNanos, m.toLong), "delayed tag")
  }

  Then("""a tag {duration} before forever delayed by {duration} is the tag forever""") {
    (b: Duration, d: Duration) =>
      Steps.equal(Tag(Long.MaxValue - b.toNanos, 0L).delay(d), Tag.Forever, "delayed tag")
  }

  Then("""a tag at time {duration} delayed by forever is the tag forever""") { (t: Duration) =>
    Steps.equal(Tag(t.toNanos, 0L).delay(Duration.Forever), Tag.Forever, "delayed tag")
  }

  Then("""for any delay, a delay of the tag forever is the tag forever""") { () =>
    check("DelayOfForever", Prop.forAll(genDelay)(d => Tag.Forever.delay(d) == Tag.Forever))
  }

  Then("""for any delay, a delay of the tag never is the tag never""") { () =>
    check("DelayOfNever", Prop.forAll(genDelay)(d => Tag.Never.delay(d) == Tag.Never))
  }

  Then("""the tag forever is at the largest time""") { () =>
    Steps.equal(Tag.Forever.time, Long.MaxValue, "time of forever")
  }

  Then("""the tag never is at the smallest time""") { () =>
    Steps.equal(Tag.Never.time, Long.MinValue, "time of never")
  }

  Then("""for any finite tag, never is before it and forever is after it""") { () =>
    check(
      "ForeverAndNeverBound",
      Prop.forAll(genTag.suchThat(t => t != Tag.Forever && t != Tag.Never)) { t =>
        ord.lt(Tag.Never, t) && ord.lt(t, Tag.Forever)
      }
    )
  }

  Then("""the time value forever is {long} nanoseconds""") { (n: Long) =>
    Steps.equal(Duration.Forever.toNanos, n, "forever")
  }

  Then("""the time value never is {long} nanoseconds""") { (n: Long) =>
    Steps.equal(Duration.Never.toNanos, n, "never")
  }

  Then("""the time value never is not zero""") { () =>
    Steps.check(!Duration.Never.isZero, "never is zero")
  }

  Then("""the time value never is shown as {string}""") { (s: String) =>
    Steps.equal(Duration.Never.show, s, "show of never")
  }

  Then("""the time value never plus forever is never""") { () =>
    Steps.equal(Duration.Never + Duration.Forever, Duration.Never, "never + forever")
    Steps.equal(Duration.Forever + Duration.Never, Duration.Never, "forever + never")
  }

  Then("""{duration} before forever plus {duration} is forever""") { (b: Duration, d: Duration) =>
    Steps.equal(Duration.nanos(Long.MaxValue - b.toNanos) + d, Duration.Forever, "sum")
  }

  Then("""{duration} after never minus {duration} is never""") { (b: Duration, d: Duration) =>
    Steps.equal(Duration.nanos(Long.MinValue + b.toNanos) - d, Duration.Never, "difference")
  }

  Then("""for any time value, adding never on either side gives never""") { () =>
    check(
      "NeverAbsorbsAddition",
      Prop.forAll(genTime) { d =>
        d + Duration.Never == Duration.Never && Duration.Never + d == Duration.Never
      }
    )
  }

  Then("""for any two finite time values, addition and subtraction saturate""") { () =>
    check(
      "AdditionSaturates",
      Prop.forAll(genTime.suchThat(isFinite), genTime.suchThat(isFinite)) { (a, b) =>
        a + b == saturate(BigInt(a.toNanos) + b.toNanos) &&
        a - b == saturate(BigInt(a.toNanos) - b.toNanos)
      }
    )
  }

  Then("""that tag is before the tag at time {duration} and microstep {int}""") {
    (t: Duration, m: Int) =>
      Steps.check(ord.lt(theTag, Tag(t.toNanos, m.toLong)), s"$theTag is not before ($t, $m)")
  }

  Then("""that tag is after the tag at time {duration} and microstep {int}""") {
    (t: Duration, m: Int) =>
      Steps.check(ord.gt(theTag, Tag(t.toNanos, m.toLong)), s"$theTag is not after ($t, $m)")
  }

  Then("""the time value {duration} is zero""") { (d: Duration) =>
    Steps.check(d.isZero, s"${d.show} is not zero")
  }

  Then("""the time value {duration} is not zero""") { (d: Duration) =>
    Steps.check(!d.isZero, s"${d.show} is zero")
  }

  Then("""the time value forever is not zero""") { () =>
    Steps.check(!Duration.Forever.isZero, "forever is zero")
  }

  Then("""the time literal {string} is {long} nanoseconds""") { (lit: String, n: Long) =>
    Steps.equal(read(lit)(using family.parser).map(_.toNanos), Some(n), lit)
  }

  Then("""the time literal {string} is not a time value""") { (lit: String) =>
    Steps.equal(read(lit)(using family.parser), None, lit)
  }

  Then("""the time units are exactly these, with their aliases:""") { (table: DataTable) =>
    val rows = table.asMaps().asScala.map(_.asScala.toMap).toVector
    val names = rows.flatMap(r => r("unit") +: r("aliases").split(", ").toVector).toSet
    Steps.equal(Duration.units.keySet, names, "unit names")
    rows.foreach { r =>
      r("aliases").split(", ").foreach { a =>
        Steps.equal(Duration.units(a), Duration.units(r("unit")), a)
      }
    }
  }

  Then("""every alias has the nanoseconds of its canonical unit""") { () =>
    val canonical = Map(
      "ns" -> 1L,
      "us" -> 1000L,
      "ms" -> 1000000L,
      "s" -> 1000000000L,
      "min" -> 60000000000L,
      "h" -> 3600000000000L,
      "d" -> 86400000000000L,
      "week" -> 604800000000000L
    )
    canonical.foreach((u, n) => Steps.equal(Duration.units(u), n, u))
    Steps.equal(Duration.units.values.toSet, canonical.values.toSet, "unit values")
  }

  Then("""the time value {duration} is shown as {string}""") { (d: Duration, s: String) =>
    Steps.equal(d.show, s, s"show of ${d.toNanos} ns")
  }

  Then("""the time value forever is shown as {string}""") { (s: String) =>
    Steps.equal(Duration.Forever.show, s, "show of forever")
  }

  Then("""for any tag, a delay of forever gives the tag forever""") { () =>
    check("DelayForever", Prop.forAll(genTag)(t => t.delay(Duration.Forever) == Tag.Forever))
  }

  Then("""for any tag and delay, the delayed tag follows the delay rules""") { () =>
    check("DelayRules", Prop.forAll(genTag, genDelay)((t, d) => t.delay(d) == expectedDelay(t, d)))
  }

  Then("""for any tag and delay, the delayed tag has a microstep of at least 0""") { () =>
    check(
      "MicrostepNotNegative",
      Prop.forAll(genTag, genDelay)((t, d) => t.delay(d).microstep >= 0)
    )
  }

  Then("""for any two tags, the order is the lexicographic order on time and microstep""") { () =>
    check(
      "TagOrderLexicographic",
      Prop.forAll(genTag, genTag) { (a, b) =>
        ord.compare(a, b).sign == Ordering[(Long, Long)]
          .compare((a.time, a.microstep), (b.time, b.microstep))
          .sign
      }
    )
  }

  Then("""for any two tags, the order is total and agrees with equality""") { () =>
    check(
      "TagOrderIsTotal",
      Prop.forAll(genTag, genTag) { (a, b) =>
        (ord.compare(a, b) == 0) == (a == b) && ord.compare(a, b) == -ord.compare(b, a)
      }
    )
  }

  Then("""for any three tags, the tag order is transitive""") { () =>
    check(
      "TagOrderIsTransitive",
      Prop.forAll(genTag, genTag, genTag) { (a, b, c) =>
        !(ord.lteq(a, b) && ord.lteq(b, c)) || ord.lteq(a, c)
      }
    )
  }

  Then("""for any tag and delay, the delayed tag is strictly later""") { () =>
    check(
      "DelayIncreasesTag",
      Prop.forAll(genTag, genDelay) { (t, d) =>
        val r = t.delay(d)
        r == Tag.Forever || r == Tag.Never || ord.lt(t, r)
      }
    )
  }

  Then("""for any two tags and one delay, the delayed tags keep their order""") { () =>
    check(
      "DelayIsMonotone",
      Prop.forAll(genTag, genTag, genDelay) { (a, b, d) =>
        !ord.lteq(a, b) || ord.lteq(a.delay(d), b.delay(d))
      }
    )
  }

  Then("""for any tag and two delays, the longer delay gives a tag that is not earlier""") { () =>
    check(
      "DelayGrowsWithDuration",
      Prop.forAll(genTag, genDelay, genDelay) { (t, d1, d2) =>
        !(d1 <= d2) || ord.lteq(t.delay(d1), t.delay(d2))
      }
    )
  }

  Then("""for any number, the Scala literal of each unit equals the LF literal""") { () =>
    check(
      "ScalaLiteralsEqualLfLiterals",
      Prop.forAll(Gen.choose(-100000L, 100000L)) { n =>
        List(
          n.ns -> "ns",
          n.us -> "us",
          n.ms -> "ms",
          n.sec -> "s",
          n.minutes -> "min",
          n.hours -> "h",
          n.days -> "d",
          n.weeks -> "week"
        ).forall((d, u) => Duration.of(n, u).contains(d))
      }
    )
  }

  Then("""for any non-zero time value, show uses the largest unit that divides it""") { () =>
    check(
      "TimeValueShown",
      Prop.forAll(genShowable.suchThat(!_.isZero)) { d =>
        val Array(n, unit) = d.show.split(' '): @unchecked
        val k = Duration.units(unit)
        val bigger = Duration.units.values.filter(u => u > k && d.toNanos % u == 0)
        n.toLong * k == d.toNanos && bigger.isEmpty
      }
    )
  }

  Then("""for any time value, reading its shown form gives the same time value""") { () =>
    check(
      "ShowThenReadIsIdentity",
      Prop.forAll(genShowable.map(d => Duration.nanos(math.abs(d.toNanos)))) { d =>
        read(d.show)(using family.parser).contains(d)
      }
    )
  }

  Then("""for any time value, adding forever on either side gives forever""") { () =>
    check(
      "ForeverAbsorbsAddition",
      Prop.forAll(genTime.suchThat(_ != Duration.Never)) { d =>
        d + Duration.Forever == Duration.Forever && Duration.Forever + d == Duration.Forever
      }
    )
  }

  Then(
    """for any three time values, addition is commutative, and associative when none is negative"""
  ) { () =>
    def nonNegative(d: Duration) = d.toNanos >= 0 || d == Duration.Never
    check(
      "AdditionIsCommutative",
      Prop.forAll(genTime, genTime)((a, b) => a + b == b + a)
    )
    check(
      "AdditionIsAssociative",
      Prop.forAll(
        genTime.suchThat(nonNegative),
        genTime.suchThat(nonNegative),
        genTime.suchThat(nonNegative)
      )((a, b, c) => (a + b) + c == a + (b + c))
    )
  }
