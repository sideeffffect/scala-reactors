package reactors.cap

import language.experimental.captureChecking
import language.experimental.separationChecking

import reactors.{Duration, ms}

/** Test programs of phase 2b: split views, `par`, mutations. Compiled with separation checking. */
object CapPrograms2b:

  /** Writes one channel of a split multiport per reaction; the reactions run in parallel. */
  final class Fan extends Reactor:
    val t = timer(Duration.Zero, 1.ms)
    val out = multiOutput[Int](3).split3()
    val n0 = state(0)
    val n1 = state(0)
    val n2 = state(0)
    par(
      reaction(t).effects(out.c0).writes(n0) { n0.modify(_ + 1); out.c0.set(n0.get) },
      reaction(t).effects(out.c1).writes(n1) { n1.modify(_ + 10); out.c1.set(n1.get) },
      reaction(t).effects(out.c2).writes(n2) { n2.modify(_ + 100); out.c2.set(n2.get) }
    )

  /** Sums its multiport input (the whole multiport: one capability). */
  final class Sum(width: Int) extends Reactor:
    val in = multiInput[Int](width)
    val out = output[Int]
    reaction(in).effects(out) { out.set(in.values.flatten.sum) }

  /** Fan into Sum, multiport to multiport. */
  final class FanIn extends Reactor:
    val f: Fan^ = child(Fan())
    val s: Sum^ = child(Sum(3))
    connect(f.out.all, s.in)

  /** A bank member: doubles its input. */
  final class Worker(val index: Int) extends Reactor:
    val in = input[Int]
    val out = output[Int]
    reaction(in).effects(out) { out.set(in.get * 2) }

  /** A bank of two workers. The parent feeds each member from its own reaction (split views of
    * the bank's inputs) and reads all outputs at once.
    */
  final class Farm extends Reactor:
    val t = timer(Duration.Zero, 1.ms)
    val ws = bank(2)(i => Worker(i))
    val ins = ws.inputs[Worker](_.in).split2()
    val outs = ws.outputs[Worker](_.out)
    val got = output[String]
    val k0 = state(0)
    val k1 = state(0)
    par(
      reaction(t).effects(ins.c0).writes(k0) { k0.modify(_ + 1); ins.c0.set(k0.get) },
      reaction(t).effects(ins.c1).writes(k1) { k1.modify(_ + 2); ins.c1.set(k1.get) }
    )
    reaction(outs).effects(got) { got.set(outs.values.map(_.getOrElse(0)).mkString(",")) }

  /** Four independent reactions of one reactor, no `par`: the assembly finds them separate from
    * their declarations and puts them on one level. Each burns some CPU.
    */
  final class Quad(spin: Int) extends Reactor:
    val t = timer(Duration.Zero, 1.ms)
    val o0 = output[Long]
    val o1 = output[Long]
    val o2 = output[Long]
    val o3 = output[Long]
    val s0 = state(0L)
    val s1 = state(0L)
    val s2 = state(0L)
    val s3 = state(0L)
    reaction(t).effects(o0).writes(s0) { s0.set(Quad.work(s0.get, spin)); o0.set(s0.get) }
    reaction(t).effects(o1).writes(s1) { s1.set(Quad.work(s1.get + 1, spin)); o1.set(s1.get) }
    reaction(t).effects(o2).writes(s2) { s2.set(Quad.work(s2.get + 2, spin)); o2.set(s2.get) }
    reaction(t).effects(o3).writes(s3) { s3.set(Quad.work(s3.get + 3, spin)); o3.set(s3.get) }

  object Quad:
    /** A deterministic busy loop (xorshift), `n` rounds. */
    def work(seed: Long, n: Int): Long =
      var x = seed ^ 0x9e3779b97f4a7c15L
      var i = 0
      while i < n do
        x ^= x << 13
        x ^= x >>> 7
        x ^= x << 17
        i += 1
      x & 0xffffL

  /** Two reactions that share state stay ordered (one per level). */
  final class Shared extends Reactor:
    val t = timer(Duration.Zero, 1.ms)
    val a = output[Int]
    val b = output[Int]
    val s = state(0)
    reaction(t).effects(a).writes(s) { s.modify(_ + 1); a.set(s.get) }
    reaction(t).effects(b).reads(s) { b.set(s.get * 10) }

  /** Counts timer ticks. */
  final class Ticks extends Reactor:
    val t = timer(Duration.Zero, 1.ms)
    val out = output[Int]
    val n = state(0)
    reaction(t).effects(out).writes(n) { n.modify(_ + 1); out.set(n.get) }

  /** A mutation creates a worker at startup and connects it between two children; a second one
    * deletes a declared child at 2 ms. (An own output as destination would be a second source of
    * it, next to the mutation's declared effect: the core allows one.)
    */
  final class Spawner extends Reactor:
    val src: Ticks^ = child(Ticks())
    val relay: Worker^ = child(Worker(1))
    val got = output[Int]
    connect(relay.out, got)
    val old: Worker^ = child(Worker(9))
    mutation(startup).changes(src.out, relay.in) {
      val w = Mut.create("w", Worker(0))
      Mut.connect(src.out, w.in)
      Mut.connect(w.out, relay.in)
    }
    val t = timer(Duration.Zero, 1.ms)
    val k = state(0)
    mutation(t).writes(k).changes(old) {
      k.modify(_ + 1)
      if k.get == 3 then Mut.deleteChild(old)
    }

  /** Two views of one bank port: rejected when the program is built. */
  final class TwoViews extends Reactor:
    val ws = bank(2)(i => Worker(i))
    val a = ws.inputs[Worker](_.in)
    val b = ws.inputs[Worker](_.in)

  /** `split2` of a width-3 multiport: rejected when the program is built. */
  final class BadSplit extends Reactor:
    val out = multiOutput[Int](3).split2()
