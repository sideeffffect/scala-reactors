// Generated from SparseFallback.lf by reactors-lf. Do not edit.
package examples.conformance.sparsefallback

import reactors.*

class SparseSource(val width: Int = 20) extends Reactor, SparseSource.Body

object SparseSource:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "20")
    val out = multiportNamed[Int]("out", "Int", false, width, "width")
    val count = stateNamed[Int]("count", () => 0, false, "Int", "0")
    val t = timerNamed("t", Duration.Zero, Some(1.ms))
    reaction(t).effects(out) {
      val next = if count.get + 1 >= width then 0 else count.get + 1
      out(count.get).set(count.get)
      out(next).set(next)
      count.set(next)
    }

class SparseSink(val width: Int = 20) extends Reactor, SparseSink.Body

object SparseSink:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "20")
    val in = multiportNamed[Int]("in", "Int", true, width, "width")
    reaction(in) {
      val present = in.presentChannels
      if present != present.sorted then throw AssertionError("Input channels not read in order.")
      present.foreach { c =>
        if in(c).get != c then throw AssertionError(s"Expected $c on channel $c, got ${in(c).get}.")
      }
      if present.isEmpty then throw AssertionError("No present channel.")
    }

class SparseFallback(val width: Int = 10) extends Reactor, SparseFallback.Body

object SparseFallback:
  trait Body extends Reactor:
    val width: Int
    paramNamed("width", "Int", width, "10")
    val s = childNamed("s", SparseSource(width = width))
    lfSource(s, "arg:width", "width")
    val d = childNamed("d", SparseSink(width = width))
    lfSource(d, "arg:width", "width")
    connect(s.out, d.in)

object SparseFallbackMain:
  val config: RunConfig = RunConfig(timeout = Some(20.ms))
  def program(): SparseFallback = SparseFallback()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
