package reactors

import munit.ScalaCheckSuite
import org.scalacheck.Prop.*
import org.scalacheck.{Arbitrary, Gen}

/** Algebraic laws of [[Duration]] and [[Tag]]. */
class TimePropertySuite extends ScalaCheckSuite:

  private val ord = Ordering[Tag]

  /** Tags far from overflow, with small microsteps to make ties likely. */
  private val genTag: Gen[Tag] =
    for
      t <- Gen.oneOf(Gen.choose(0L, 5L), Gen.choose(0L, 1L << 50))
      m <- Gen.choose(0L, 3L)
    yield Tag(t, m)
  private given Arbitrary[Tag] = Arbitrary(genTag)

  private val genDelay: Gen[Duration] =
    Gen.oneOf(Gen.const(0L), Gen.choose(1L, 10L), Gen.choose(1L, 1L << 40)).map(Duration.nanos)
  private given Arbitrary[Duration] = Arbitrary(genDelay)

  /** Finite, non-zero durations that `show` prints with each unit. */
  private val genShowable: Gen[Duration] =
    for
      k <- Gen.oneOf(Duration.units.values.toSeq.distinct)
      n <- Gen.choose(-1000000L, 1000000L)
    yield Duration.nanos(n * k)

  property("tag order is the lexicographic order on (time, microstep)"):
    forAll((a: Tag, b: Tag) =>
      ord.compare(a, b).sign == Ordering[(Long, Long)]
        .compare((a.time, a.microstep), (b.time, b.microstep))
        .sign
    )

  property("tag order is total and agrees with equality"):
    forAll((a: Tag, b: Tag) =>
      (ord.compare(a, b) == 0) == (a == b) && ord.compare(a, b) == -ord.compare(b, a)
    )

  property("tag order is transitive"):
    forAll((a: Tag, b: Tag, c: Tag) => !(ord.lteq(a, b) && ord.lteq(b, c)) || ord.lteq(a, c))

  property("delay strictly increases the tag"):
    forAll((t: Tag, d: Duration) => ord.lt(t, t.delay(d)))

  property("delay 0 is the next microstep; positive delay resets the microstep"):
    forAll { (t: Tag, d: Duration) =>
      if d.isZero then t.delay(d) == t.nextMicrostep
      else t.delay(d) == Tag(t.time + d.toNanos, 0)
    }

  property("delay is monotone in the tag (it keeps event order)"):
    forAll((a: Tag, b: Tag, d: Duration) => !ord.lteq(a, b) || ord.lteq(a.delay(d), b.delay(d)))

  property("delay is monotone in the duration"):
    forAll((t: Tag, d1: Duration, d2: Duration) =>
      !(d1 <= d2) || ord.lteq(t.delay(d1), t.delay(d2))
    )

  property("delay forever gives Tag.Forever"):
    forAll((t: Tag) => t.delay(Duration.Forever) == Tag.Forever)

  property("show then parse gives the same duration"):
    forAll(genShowable) { d =>
      val parsed = d.show.split(' ') match
        case Array("0")     => Some(Duration.Zero)
        case Array(n, unit) => Duration.of(n.toLong, unit)
        case _              => None
      assertEquals(parsed, Some(d), d.show)
    }

  property("show picks the largest unit that divides the value"):
    forAll(genShowable.suchThat(!_.isZero)) { d =>
      val Array(n, unit) = d.show.split(' '): @unchecked
      val k = Duration.units(unit)
      val bigger = Duration.units.values.filter(u => u > k && d.toNanos % u == 0)
      assertEquals(n.toLong * k, d.toNanos)
      assert(bigger.isEmpty, s"${d.show}: a larger unit divides it")
    }

  property("time literals agree with Duration.of"):
    forAll(Gen.choose(-100000L, 100000L)) { n =>
      List(
        n.ns -> "ns",
        n.us -> "us",
        n.ms -> "ms",
        n.sec -> "s",
        n.minutes -> "min",
        n.hours -> "h",
        n.days -> "d",
        n.weeks -> "week"
      ).foreach((d, u) => assertEquals(Some(d), Duration.of(n, u), u))
    }

  test("unit aliases have the value of their canonical unit"):
    val groups = Map(
      "ns" -> List("nsec", "nsecs"),
      "us" -> List("usec", "usecs"),
      "ms" -> List("msec", "msecs"),
      "s" -> List("sec", "secs", "second", "seconds"),
      "min" -> List("mins", "minute", "minutes"),
      "h" -> List("hour", "hours"),
      "d" -> List("day", "days"),
      "week" -> List("weeks")
    )
    assertEquals(groups.toList.flatMap((c, as) => c :: as).toSet, Duration.units.keySet)
    groups.foreach((c, as) =>
      as.foreach(a => assertEquals(Duration.units(a), Duration.units(c), a))
    )

  property("forever absorbs addition"):
    forAll((d: Duration) =>
      d + Duration.Forever == Duration.Forever && Duration.Forever + d == Duration.Forever
    )

  property("addition of finite durations is commutative and associative"):
    forAll((a: Duration, b: Duration, c: Duration) => a + b == b + a && (a + b) + c == a + (b + c))
