// Generated from PipelineAfter.lf by reactors-lf. Do not edit.
package examples.conformance.pipelineafter

import reactors.*

class Source() extends Reactor, Source.Body

object Source:
  trait Body extends Reactor:
    val out = outputNamed[Int]("out", "Int")
    reaction(startup).effects(out) {
      out.set(40)
    }

class Compute() extends Reactor, Compute.Body

object Compute:
  trait Body extends Reactor:
    val in = inputNamed[Int]("in", "Int")
    val out = outputNamed[Int]("out", "Int")
    reaction(in).effects(out) {
      out.set(in.get + 2)
    }

class Sink() extends Reactor, Sink.Body

object Sink:
  trait Body extends Reactor:
    val in = inputNamed[Int]("in", "Int")
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    reaction(in) {
      if in.get != 42 then throw AssertionError(s"Expected 42, got ${in.get}.")
      if elapsed != 1.sec then throw AssertionError(s"Expected input after 1 s, got $elapsed.")
      received.set(true)
    }
    reaction(shutdown) {
      if !received.get then throw AssertionError("No input.")
    }

class PipelineAfter() extends Reactor, PipelineAfter.Body

object PipelineAfter:
  trait Body extends Reactor:
    val source = childNamed("source", Source())
    val compute = childNamed("compute", Compute())
    val sink = childNamed("sink", Sink())
    connectAll(Vector(source.out, compute.out), Vector(compute.in, sink.in), false, Some(500.ms), false)

object PipelineAfterMain:
  val config: RunConfig = RunConfig()
  def program(): PipelineAfter = PipelineAfter()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
