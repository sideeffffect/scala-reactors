package reactors

// Small reactors shared by the tests.

final class Counter(period: Duration = 1.sec) extends Reactor:
  val out = output[Int]
  val t = timer(Duration.Zero, period)
  val count = state(0)
  reaction(t).effects(out) {
    count.update(_ + 1)
    out.set(count.get)
  }

final class Doubler extends Reactor:
  val in = input[Int]
  val out = output[Int]
  reaction(in).effects(out)(out.set(in.get * 2))

final class Sink extends Reactor:
  val in = input[Int]
  val seen = state(Vector.empty[(Tag, Int)])
  reaction(in)(seen.update(_ :+ (elapsedTag, in.get)))

def elapsedTag(using ctx: ReactionContext): Tag = ctx.tag.relativeTo(ctx.startTime)

final class Pipeline(delay: Option[Duration]) extends Reactor:
  val c = child(Counter())
  val d = child(Doubler())
  val s = child(Sink())
  delay match
    case Some(x) => connect(c.out, d.in, x)
    case None    => connect(c.out, d.in)
  connect(d.out, s.in)

/** Doubles with a pure reaction and counts inputs in pure state. */
final class PureDoubler extends Reactor:
  val in = input[Int]
  val out = output[Int]
  val n = state(0)
  reaction(in).effects(out).pure { v =>
    v(in).fold(Effects.none)(x => (out := x * 2) ++ (n := v(n) + 1))
  }
