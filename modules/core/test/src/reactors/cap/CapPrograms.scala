package reactors.cap

import language.experimental.captureChecking

import reactors.{Copy, Duration, ms, sec}

/** Test programs in the capability DSL. */
object CapPrograms:

  /** Doubles its input; counts the messages (state per reaction). */
  final class Doubler extends Reactor:
    val in = input[Int]
    val out = output[Int]
    val n = state(0)
    reaction(in).effects(out).writes(n) {
      n.set(n.get + 1)
      out.set(Doubler.twice(in.get))
    }
    reaction(shutdown).reads(n).effects(out) { out.set(-n.get) }

  object Doubler:
    /** A helper: bodies cannot call methods of their reactor, but may call this. */
    def twice(v: Int): Int = v * 2

  /** Counts timer ticks. */
  final class Counter extends Reactor:
    val t = timer(Duration.Zero, 10.ms)
    val count = state(0)
    val out = output[Int]
    reaction(t).effects(out).writes(count) {
      count.modify(_ + 1)
      out.set(count.get)
    }

  /** A counter feeds a doubler; the parent shows the result with `uses[Io]`. */
  final class Pipeline extends Reactor:
    val c: Counter^ = child(Counter())
    val d: Doubler^ = child(Doubler())
    val shown = output[String]
    private val label: Int -> String = v => s"<$v>"

    connect(c.out, d.in)
    reaction(d.out).effects(shown).uses[Io] {
      shown.set(label(d.out.get))
      Io.println(d.out.get)
    }

  /** Logical action with a delay, a source port, and `uses[Rng]`. */
  final class Delays extends Reactor:
    val tick = timer(Duration.Zero, 5.ms)
    val a = logicalAction[Int](2.ms)
    val base = input[Int]
    val out = output[Int]
    val r = output[Int]
    reaction(tick).effects(a) { a.schedule((elapsed.toNanos / 1000000L).toInt) }
    reaction(a).sources(base).effects(out) {
      out.set(a.get + base.getOption.getOrElse(100))
    }
    reaction(tick).effects(r).uses[Rng] { r.set(Rng.nextInt(1000)) }

  /** Modes: a counter that switches between two modes every two ticks. */
  final class Modal extends Reactor:
    val t = timer(Duration.Zero, 1.ms)
    val out = output[String]
    val up = initialMode
    val down = mode
    val k = state(0)
    inMode(up)
    reaction(t).effects(out, down.reset).writes(k) {
      k.modify(_ + 1)
      out.set(s"up${k.get}")
      if k.get % 2 == 0 then down.reset.set()
    }
    inMode(down)
    reaction(t).effects(out, up.history).reads(k) {
      out.set(s"down${k.get}")
      up.history.set()
    }
    noMode()

  /** Checked exceptions: a throw is a fault for the supervisor. */
  final class Thrower extends Reactor:
    val go = input[Int]
    reaction(go).throws[java.io.IOException] {
      if go.get == 2 then throw java.io.IOException("boom")
    }

  final class Supervised extends Reactor:
    val t = timer(Duration.Zero, 1.ms)
    val w: Thrower^ = child(Thrower())
    val sup = supervise(reactors.Strategy(), w)
    val faults = output[Int]
    val n = state(0)
    reaction(t).effects(w.go).writes(n) {
      n.modify(_ + 1)
      w.go.set(n.get)
    }
    reaction(sup.faults).effects(faults) { faults.set(sup.faults.get.size) }

  /** Mutable messages: `give` consumes, `take` copies. */
  final class ArraySource extends Reactor:
    val out = output[Array[Int]]
    reaction(startup).effects(out) {
      val a = Array(1, 2, 3)
      a(0) = 10
      out.give(a)
    }

  final class ArraySink extends Reactor:
    val in = input[Array[Int]]
    val sum = output[Int]
    reaction(in).effects(sum) {
      val mine = in.take(using summon[Ctx], Copy.array[Int])
      mine(1) = 20
      sum.set(mine.sum)
    }

  final class Arrays extends Reactor:
    val s: ArraySource^ = child(ArraySource())
    val k: ArraySink^ = child(ArraySink())
    connect(s.out, k.in)

  /** Physical time and deadlines; a watchdog. */
  final class Timing extends Reactor:
    val t = timer(Duration.Zero, 1.ms)
    val out = output[String]
    val late = state(0)
    val expired = logicalAction[Unit]()
    val wd = watchdog(3.ms).effects(expired).writes(late) {
      late.modify(_ + 1)
      expired.schedule()
    }
    reaction(startup).effects(wd) { wd.start() }
    reaction(t)
      .effects(out)
      .withPhysicalTime {
        val _ = summon[PhysicalCtx].physicalNow
        out.set("ok")
      }
      .deadline(1.sec) { out.set("late") }
    reaction(expired).effects(out).reads(late) { out.set(s"wd${late.get}") }

  /** `par` over two reactions that write one port. Without `separationChecking` (this file) it
    * compiles; the assembly rejects it.
    */
  final class BadPar extends Reactor:
    val t = timer(Duration.Zero, 1.ms)
    val out = output[Int]
    par(reaction(t).effects(out)(out.set(1)), reaction(t).effects(out)(out.set(2)))
