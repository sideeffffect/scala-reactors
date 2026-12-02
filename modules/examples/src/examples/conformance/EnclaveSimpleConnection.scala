// Generated from EnclaveSimpleConnection.lf by reactors-lf. Do not edit.
package examples.conformance.enclavesimpleconnection

import reactors.*

class Sender() extends Reactor, Sender.Body

object Sender:
  trait Body extends Reactor:
    val out = outputNamed[Int]("out", "Int")
    val t = timerNamed("t", Duration.Zero, Some(50.ms))
    val cnt = stateNamed[Int]("cnt", () => 0, false, "Int", "0")
    reaction(t).effects(out) {
      out.set(cnt.get)
      cnt.set(cnt.get + 1)
    }

class Receiver() extends Reactor, Receiver.Body

object Receiver:
  trait Body extends Reactor:
    val in = inputNamed[Int]("in", "Int")
    val last = stateNamed[Long]("last", () => 0, false, "Long", "0")
    val cnt = stateNamed[Int]("cnt", () => 0, false, "Int", "0")
    reaction(in) {
      val now = elapsed.toNanos
      if in.get != cnt.get then throw AssertionError(s"recv=${in.get} exp=${cnt.get}")
      if now != 0 && now - last.get != 50.ms.toNanos then throw AssertionError(s"now=$now last=${last.get}")
      if elapsedTag.microstep != 0 then throw AssertionError(s"Microstep at $elapsedTag.")
      last.set(now)
      cnt.set(cnt.get + 1)
    }
    reaction(shutdown) {
      if cnt.get != 41 then throw AssertionError(s"Got ${cnt.get} events.")
    }

class EnclaveSimpleConnection() extends Reactor, EnclaveSimpleConnection.Body

object EnclaveSimpleConnection:
  trait Body extends Reactor:
    val sender = enclaveNamed("sender", Sender())
    val receiver = enclaveNamed("receiver", Receiver())
    connect(sender.out, receiver.in)

object EnclaveSimpleConnectionMain:
  val config: RunConfig = RunConfig(timeout = Some(2.sec), fast = true)
  def program(): EnclaveSimpleConnection = EnclaveSimpleConnection()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
