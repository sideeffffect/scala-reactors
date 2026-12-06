package reactors

import reactors.typelevel.Runtime

import munit.CatsEffectSuite

final class Src(idx: Int) extends Reactor:
  val out = output[Int]
  reaction(startup).effects(out)(out.set(idx))

final class Work(idx: Int) extends Reactor:
  val in = input[Int]
  val out = output[Int]
  reaction(in).effects(out)(
    out.set((1 to 1000).foldLeft(in.get + idx)((a, b) => (a * 31 + b) % 1000003))
  )

final class Fan(n: Int) extends Reactor:
  val t = timer(Duration.Zero, 1.ms)
  val tick = output[Int]
  val count = state(0)
  val ws = bank(n)(Work(_))
  val sum = output[Int]
  reaction(t).effects(ws.ports(_.in)) {
    count.update(_ + 1)
    ws.members.foreach(_.in.set(count.get))
  }
  reaction(ws.ports(_.out)).effects(sum)(sum.set(ws.members.map(_.out.get).sum))

class StructureSuite extends CatsEffectSuite:
