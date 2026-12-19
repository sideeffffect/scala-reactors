package reactors.features.steps

import reactors.cap.*

// LF tests that share a C global between reactors. A shared variable is not a capability, so
// these probes have no capture checking and use dynamic reactions (checked at run time).

/** LF tests DeadlinePriority.lf (`inherited = false`) and DeadlineInherited.lf (`inherited`): `a`
  * (declared first) increments a counter shared by both reactors, as the C global `global_cnt`, at
  * each tag of `timer t(0, 100 ms)`. The reaction of `b`, with `deadline(100 sec)` unless
  * `deadline` is false, writes the counter it sees to `b.seen` and decrements it. With `inherited`,
  * `b` first has a reaction without a deadline (it inherits the deadline, level 0; the deadline
  * reaction is at level 1). `b` sees 0 only if it runs before `a`.
  */
final class DeadlinePriorityProbe(inherited: Boolean, deadline: Boolean = true) extends Reactor:
  private var globalCnt = 0
  final class NoDeadline extends Reactor:
    val t: Timer = timerNamed("t", Duration.Zero, Some(100.ms))
    dynamicReaction(Vector(t)).named("r")(globalCnt += 1)
  final class WithDeadline extends Reactor:
    val t: Timer = timerNamed("t", Duration.Zero, Some(100.ms))
    val seen: Output[Int] = outputNamed[Int]("seen", "Int")
    if inherited then dynamicReaction(Vector(t)).named("first")(())
    private val r = dynamicReaction(Vector(t)).effect(seen).named("r") {
      seen.set(globalCnt)
      globalCnt -= 1
    }
    if deadline then r.deadline(100.sec)(())
  val a: NoDeadline = childNamed("a", NoDeadline())
  val b: WithDeadline = childNamed("b", WithDeadline())

/** LF test DeadlineWithAfterDelay.lf: `a` sends 1 every 100 ms `after 100 ms` to `b` and increments
  * the shared counter; `b` (`deadline(100 sec)`) decrements it and writes it to `b.seen`. The delay
  * stops inference: `a` has no inferred deadline, so at each tag from 100 ms `b` runs first and
  * sees 0.
  */
final class DeadlineAfterDelayProbe extends Reactor:
  private var globalCnt = 0
  final class Source extends Reactor:
    val out: Output[Int] = outputNamed[Int]("out", "Int")
    val t: Timer = timerNamed("t", Duration.Zero, Some(100.ms))
    dynamicReaction(Vector(t)).effect(out).named("r") {
      out.set(1)
      globalCnt += 1
    }
  final class SinkWithDeadline extends Reactor:
    val in: Input[Int] = inputNamed[Int]("in", "Int")
    val seen: Output[Int] = outputNamed[Int]("seen", "Int")
    dynamicReaction(Vector(in))
      .effect(seen)
      .named("r") {
        globalCnt -= 1
        seen.set(globalCnt)
      }
      .deadline(100.sec)(())
  val a: Source = childNamed("a", Source())
  val b: SinkWithDeadline = childNamed("b", SinkWithDeadline())
  connect(a.out, b.in, 100.ms)

/** LF test DeadlineWithBanks.lf: a bank `rp` of 4 reactors, each with `timer t(0, 100 ms)` and a
  * reaction that sends to its own sink: `rp.out -> s1.in, s2.in, s3.in, s4.in`, with sink deadlines
  * 14, 12, 11 and 13 ms. Each member writes the shared counter it sees to `rp[i].seen` and
  * increments it; member 0 resets it. The members inherit the deadlines of their sinks, so they run
  * in the order 2, 1, 3, 0 and see 3, 1, 0, 2.
  */
final class DeadlineBanksProbe extends Reactor:
  private var globalCnt = 0
  final class Member(idx: Int) extends Reactor:
    val t: Timer = timerNamed("t", Duration.Zero, Some(100.ms))
    val out: Output[Int] = outputNamed[Int]("out", "Int")
    val seen: Output[Int] = outputNamed[Int]("seen", "Int")
    dynamicReaction(Vector(t)).effect(out).effect(seen).named("r") {
      seen.set(globalCnt)
      out.set(idx)
      globalCnt += 1
      if idx == 0 then globalCnt = 0
    }
  final class Sink(dead: Duration) extends Reactor:
    val in: Input[Int] = inputNamed[Int]("in", "Int")
    dynamicReaction(Vector(in)).named("r")(()).deadline(dead)(())
  val rp: Bank = bankNamed("rp", 4)(Member(_))
  val sinks: Vector[Sink] =
    Vector(14, 12, 11, 13).zipWithIndex.map((d, i) => childNamed(s"s${i + 1}", new Sink(d.ms)))
  connectAll(
    Vector(rp.outputsNamed[Int]("Member", "out")),
    sinks.map(_.in),
    iterated = false,
    None,
    physical = false
  )

/** Equal deadlines: `a` (declared first) has a reaction to the timer without a deadline (level 0)
  * and then one with a deadline of 10 ms (level 1) that writes the shared counter it sees to
  * `a.seen`; `b` has one reaction with a deadline of 10 ms (level 0) that increments it. All three
  * have the inferred deadline 10 ms, so the level decides: `a`'s second reaction sees 1.
  */
final class EqualDeadlineProbe extends Reactor:
  private var globalCnt = 0
  final class A extends Reactor:
    val t: Timer = timerNamed("t", Duration.Zero, None)
    val seen: Output[Int] = outputNamed[Int]("seen", "Int")
    dynamicReaction(Vector(t)).named("first")(())
    dynamicReaction(Vector(t)).effect(seen).named("r")(seen.set(globalCnt)).deadline(10.ms)(())
  final class B extends Reactor:
    val t: Timer = timerNamed("t", Duration.Zero, None)
    dynamicReaction(Vector(t)).named("r")(globalCnt += 1).deadline(10.ms)(())
  val a: A = childNamed("a", A())
  val b: B = childNamed("b", B())
