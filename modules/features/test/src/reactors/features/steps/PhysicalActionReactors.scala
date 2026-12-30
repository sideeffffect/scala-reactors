package reactors.features.steps

import language.experimental.captureChecking
import language.experimental.safe

import reactors.*

// Reactors of features/007-physical-actions (capture-checked, safe mode).

/** A main reactor with a physical action `a` (payload `Int`) and a logical action `l`. The reaction
  * to `a` writes the payload to `out`. With `atStartup = Some(v)`, a startup reaction `schedule`
  * schedules `a` with payload v (at the physical time when its body returns); with `second`, a
  * second startup reaction `rest` follows it (for a body cost after the call).
  */
final class PhysicalProbe(
    minDelay: Duration,
    spacing: Option[Duration],
    policy: Policy,
    atStartup: Option[Int],
    second: Boolean = false
) extends Stateless:
  val a: Action[Int] = Action.named[Int]("a", true, minDelay, spacing, policy, "Int")
  val l: Action[Int] = Action.named[Int]("l", false, Duration.Zero, None, Policy.Defer, "Int")
  val out: Output[Int] = Output[Int]
  override def actions = Vector(a, l)
  override def outputs = Vector(out)
  override def reactions =
    atStartup.toVector.flatMap { v =>
      Vector(
        Reaction[S]
          .on(startup)
          .effects(a)((s, _) => (s, a.scheduled(v)))
          .named("schedule")
      ) ++ Vector(
        Reaction[S].on(startup)((s, _) => (s, Effects.none)).named("rest")
      ).filter(_ => second)
    } ++ Vector(
      Reaction[S].on(a).effects(out)((s, v) => (s, out := v.get(a))),
      Reaction[S].on(l)((s, _) => (s, Effects.none))
    )
