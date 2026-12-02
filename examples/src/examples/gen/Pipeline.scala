// Generated from Pipeline.lf by reactors-lf. Do not edit.
package examples.gen

import reactors.*

class Scale(val factor: Int = 2) extends Reactor:
  paramNamed("factor", "Int", factor, "2")
  val x = inputNamed[Int]("x", "Int")
  val y = outputNamed[Int]("y", "Int")
  reaction(x).effects(y) {
    y.set(x.get * factor)
  }

class Print() extends Reactor:
  val x = inputNamed[Int]("x", "Int")
  val log = outputNamed[String]("log", "String")
  reaction(x).effects(log) {
    log.set(s"${tag.relativeTo(startTime)} ${x.get}")
  }

class Pipeline() extends Reactor:
  val c = childNamed("c", Count(period = 100.ms))
  val s = childNamed("s", Scale(factor = 3))
  val p = childNamed("p", Print())
  connect(c.y, s.x, 10.ms)
  connect(s.y, p.x)

object PipelineMain:
  val config: RunConfig = RunConfig(timeout = Some(1.sec), fast = true)
  def program(): Pipeline = Pipeline()
  def main(args: Array[String]): Unit = LfMain.run(program(), config, args)
