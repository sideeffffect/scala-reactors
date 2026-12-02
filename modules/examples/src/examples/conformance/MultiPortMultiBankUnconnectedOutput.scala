// Generated from MultiPortMultiBankUnconnectedOutput.lf by reactors-lf. Do not edit.
package examples.conformance.multiportmultibankunconnectedoutput

import reactors.*

class adder[T: Numeric](val n_ports: Int = 1) extends Reactor, adder.Body[T]:
  override def typeParams: Vector[String] = Vector("T")

object adder:
  trait Body[T: Numeric] extends Reactor:
    val n_ports: Int
    paramNamed("n_ports", "Int", n_ports, "1")
    val add_request = multiportNamed[T]("add_request", "T", true, n_ports, "n_ports")
    val add_response = outputNamed[T]("add_response", "T")
    val unconnected = multiportNamed[T]("unconnected", "T", false, n_ports, "n_ports")
    reaction(add_request).effects(add_response) {
      add_response.set(add_request.values.flatten.sum)
    }

class testing_adder(val bank_index: Int = 0, val bank_width: Int = 1) extends Reactor, testing_adder.Body

object testing_adder:
  trait Body extends Reactor:
    val bank_index: Int
    val bank_width: Int
    paramNamed("bank_index", "Int", bank_index, "0")
    paramNamed("bank_width", "Int", bank_width, "1")
    val add_req = outputNamed[Int]("add_req", "Int")
    val result_req = outputNamed[Int]("result_req", "Int")
    val add_resp = inputNamed[Int]("add_resp", "Int")
    val unconnected = inputNamed[Int]("unconnected", "Int")
    val received = stateNamed[Boolean]("received", () => false, false, "Boolean", "false")
    reaction(startup).effects(add_req) {
      add_req.set(42)
    }
    reaction(add_resp) {
      if add_resp.get != bank_width * 42 then
        throw AssertionError(s"Expected ${bank_width * 42}, got ${add_resp.get}.")
      received.set(true)
    }
    reaction(shutdown) {
      if !received.get then throw AssertionError("No response.")
    }

class MultiPortMultiBankUnconnectedOutput() extends Reactor, MultiPortMultiBankUnconnectedOutput.Body

object MultiPortMultiBankUnconnectedOutput:
  trait Body extends Reactor:
    val test = bankNamed("test", 2)(bank_index => testing_adder(bank_index = bank_index, bank_width = 2))
    val a = childNamed("a", adder[Int](n_ports = 2))
    connect(test.ports(_.add_req), a.add_request)
    broadcast(a.add_response, test.ports(_.add_resp))

object MultiPortMultiBankUnconnectedOutputMain:
  val config: RunConfig = RunConfig(workers = 1)
  def program(): MultiPortMultiBankUnconnectedOutput = MultiPortMultiBankUnconnectedOutput()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
