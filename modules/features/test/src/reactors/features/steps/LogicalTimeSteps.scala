package reactors.features.steps

import com.chilipiper.allium.model.syntax.*
import com.chilipiper.allium.scalacheck.PropertyCheck
import io.cucumber.datatable.DataTable
import org.scalacheck.{Gen, Prop}
import reactors.*
import reactors.features.{Steps, World}

import scala.jdk.CollectionConverters.*

object LogicalTimeSteps:
  val ord: Ordering[Tag] = Ordering[Tag]

  /** Tags far from overflow, with small microsteps to make ties likely. */
  val genTag: Gen[Tag] =
    for
      t <- Gen.oneOf(Gen.choose(0L, 5L), Gen.choose(0L, 1L << 50))
      m <- Gen.choose(0L, 3L)
    yield Tag(t, m)

  val genDelay: Gen[Duration] =
    Gen.oneOf(Gen.const(0L), Gen.choose(1L, 10L), Gen.choose(1L, 1L << 40)).map(Duration.nanos)

  /** Finite, non-zero durations that `show` prints with each unit. */
  val genShowable: Gen[Duration] =
    for
      k <- Gen.oneOf(Duration.units.values.toSeq.distinct)
      n <- Gen.choose(-1000000L, 1000000L)
    yield Duration.nanos(n * k)

  /** `"30 ms"` read as LF reads a time literal; None for an unknown unit. */
  def read(lit: String): Option[Duration] =
    lit.trim.split(' ') match
      case Array("0")     => Some(Duration.Zero)
      case Array(n, unit) => Duration.of(n.toLong, unit)
      case _              => None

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
    Steps.equal(read(lit).map(_.toNanos), Some(n), lit)
  }

  Then("""the time literal {string} is not a time value""") { (lit: String) =>
    Steps.equal(read(lit), None, lit)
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

  Then(
    """for any tag and delay, delay 0 is the next microstep and a positive delay resets the microstep"""
  ) { () =>
    check(
      "DelayRules",
      Prop.forAll(genTag, genDelay) { (t, d) =>
        if d.isZero then t.delay(d) == t.nextMicrostep
        else t.delay(d) == Tag(t.time + d.toNanos, 0)
      }
    )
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
    check("DelayIncreasesTag", Prop.forAll(genTag, genDelay)((t, d) => ord.lt(t, t.delay(d))))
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
    check("ShowThenReadIsIdentity", Prop.forAll(genShowable)(d => read(d.show).contains(d)))
  }

  Then("""for any time value, adding forever on either side gives forever""") { () =>
    check(
      "ForeverAbsorbsAddition",
      Prop.forAll(genDelay) { d =>
        d + Duration.Forever == Duration.Forever && Duration.Forever + d == Duration.Forever
      }
    )
  }

  Then("""for any three time values, addition is commutative and associative""") { () =>
    check(
      "AdditionIsCommutativeAndAssociative",
      Prop.forAll(genDelay, genDelay, genDelay) { (a, b, c) =>
        a + b == b + a && (a + b) + c == a + (b + c)
      }
    )
  }
