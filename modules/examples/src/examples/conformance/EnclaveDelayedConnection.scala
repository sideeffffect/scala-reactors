// Generated from EnclaveDelayedConnection.lf by reactors-lf. Do not edit.
package examples.conformance.enclavedelayedconnection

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
      if now != 50.ms.toNanos && now - last.get != 50.ms.toNanos then throw AssertionError(s"now=$now last=${last.get}")
      last.set(now)
      cnt.set(cnt.get + 1)
    }
    reaction(shutdown) {
      if cnt.get != 40 then throw AssertionError(s"Expected 40 events, got ${cnt.get}.")
    }

class EnclaveDelayedConnection() extends Reactor, EnclaveDelayedConnection.Body

object EnclaveDelayedConnection:
  trait Body extends Reactor:
    val sender = enclaveNamed("sender", Sender())
    val receiver = enclaveNamed("receiver", Receiver())
    connect(sender.out, receiver.in, 50.ms)

object EnclaveDelayedConnectionMain:
  val config: RunConfig = RunConfig(timeout = Some(2.sec), fast = true)
  def program(): EnclaveDelayedConnection = EnclaveDelayedConnection()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
