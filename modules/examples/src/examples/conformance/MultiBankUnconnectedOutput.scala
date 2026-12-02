// Generated from MultiBankUnconnectedOutput.lf by reactors-lf. Do not edit.
package examples.conformance.multibankunconnectedoutput

import reactors.*

class echo[entry_T](val bank_index: Int = 0) extends Reactor, echo.Body[entry_T]:
  override def typeParams: Vector[String] = Vector("entry_T")

object echo:
  trait Body[entry_T] extends Reactor:
    val bank_index: Int
    paramNamed("bank_index", "Int", bank_index, "0")
    val request = inputNamed[entry_T]("request", "entry_T")
    val response = outputNamed[entry_T]("response", "entry_T")
    val unconnected = outputNamed[entry_T]("unconnected", "entry_T")
    reaction(request).effects(response) {
      response.set(request.get)
    }

class testing_echo(val bank_index: Int = 0) extends Reactor, testing_echo.Body

object testing_echo:
  trait Body extends Reactor:
    val bank_index: Int
    paramNamed("bank_index", "Int", bank_index, "0")
    val req = outputNamed[Int]("req", "Int")
    val resp = inputNamed[Int]("resp", "Int")
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    reaction(startup).effects(req) {
      req.set(42 + bank_index)
    }
    reaction(resp) {
      if resp.get != 42 + bank_index then
        throw AssertionError(s"Expected ${42 + bank_index}, got ${resp.get}.")
      received.set(true)
    }
    reaction(shutdown) {
      if !received.get then throw AssertionError("No response.")
    }

class MultiBankUnconnectedOutput() extends Reactor, MultiBankUnconnectedOutput.Body

object MultiBankUnconnectedOutput:
  trait Body extends Reactor:
    val test = bankNamed("test", 2)(bank_index => testing_echo(bank_index = bank_index))
    val e = bankNamed("e", 2)(bank_index => echo[Int](bank_index = bank_index))
    connect(test.ports(_.req), e.ports(_.request))
    connect(e.ports(_.response), test.ports(_.resp))

object MultiBankUnconnectedOutputMain:
  val config: RunConfig = RunConfig(workers = 1)
  def program(): MultiBankUnconnectedOutput = MultiBankUnconnectedOutput()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
