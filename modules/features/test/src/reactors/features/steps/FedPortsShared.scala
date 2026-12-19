package reactors.features.steps

import reactors.cap.*

/** Ported federations whose reactions share a variable across reactors: dynamic reactions (checked
  * at run time), without capture checking. See [[FedPortsPrograms]].
  */
object FedPortsShared:

  final class PrioReceiver extends Reactor:
    val in: Input[Int] = input[Int]
    private var shared = 0
    final class NoDeadline extends Reactor:
      val t: Timer = timer(Duration.Zero, 100.ms)
      dynamicReaction(Vector(t))(shared += 1)
    final class WithDeadline extends Reactor:
      val in: Input[Int] = input[Int]
      val t: Timer = timer(Duration.Zero, 100.ms)
      val seen: Output[Int] = output[Int]
      val got: Output[Int] = output[Int]
      dynamicReaction(Vector(t))(())
      dynamicReaction(Vector(t, in))
        .effect(seen)
        .effect(got) {
          seen.set(shared)
          shared -= 1
          got.set(in.get)
        }
        .deadline(100.sec)(())
    val a: NoDeadline = child(NoDeadline())
    val b: WithDeadline = child(WithDeadline())
    connect(in, b.in)
