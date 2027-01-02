package reactors.features.steps

import language.experimental.captureChecking

import reactors.*

import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean

/** Reactors of the lifetime scenarios (007, 016, 018). Not in safe mode: their bodies tell the test
  * what runs.
  */
object LifetimeReactors:

  /** A physical action with a source; the body tells the test when it starts, then takes `bodyMs`.
    * Not pure on purpose: the scenarios watch the threads.
    */
  final class Watched(bodyMs: Long) extends Stateless:
    val entered = CountDownLatch(1)
    val bodyEnded = AtomicBoolean(false)
    val sourceStopped = CountDownLatch(1)
    val in: Action[Int] =
      PhysicalAction[Int](source = Some(Source.callback[Int](_ => () => sourceStopped.countDown())))
    override def actions = Vector(in)
    override def reactions = Vector(Reaction[S].on(in) { (s, _) =>
      entered.countDown()
      Thread.sleep(bodyMs)
      bodyEnded.set(true)
      (s, Effects.none)
    })

  /** Writes the payload of its physical action to `out`. */
  final class Sensor extends Stateless:
    val a: Action[Int] = PhysicalAction[Int]()
    val out: Output[Int] = Output[Int]
    override def actions = Vector(a)
    override def outputs = Vector(out)
    override def reactions =
      Vector(Reaction[S].on(a).effects(out)((s, v) => (s, out := v.get(a))))

  /** Gives each input to the test, in order. */
  final class Receiver(got: Int -> Unit) extends Stateless:
    val in: Input[Int] = Input[Int]
    val own: Action[Int] = PhysicalAction[Int]()
    override def inputs = Vector(in)
    override def actions = Vector(own)
    override def reactions = Vector(Reaction[S].on(in) { (s, v) =>
      got(v.get(in))
      (s, Effects.none)
    })

  final class SensorFederation(c: Coordination, got: Int -> Unit) extends Federation(c):
    val sensorR: Sensor = Sensor()
    val receiverR: Receiver = Receiver(got)
    val sensor: Federate[Sensor] = Federate(sensorR)
    val receiver: Federate[Receiver] = Federate(receiverR)
    override def children = Vector(sensor, receiver)
    override def connections =
      Vector(Federation.link(sensor.port(sensorR.out), receiver.port(receiverR.in)))
