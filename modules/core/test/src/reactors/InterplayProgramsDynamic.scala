package reactors

import reactors.cap.{Mut, Reactor as CReactor, Strategy, Supervisor}

/** Programs of the interplay tests that keep created reactors in state: dynamic mutations (checked
  * at run time), without capture checking. See [[InterplayPrograms]].
  */
object InterplayDynamic:

  /** A watchdog of 25 ms armed at startup (outputs -1). Every 10 ms a mutation deletes the last kid
    * and creates kid `k<i>` with a watchdog of 5 ms (even `i`) or 15 ms (odd `i`): odd kids are
    * deleted before their watchdog expires.
    */
  final class WdNursery extends InterplayPrograms.WdNurseryBase:
    val t: cap.Timer = timer(Duration.Zero, 10.ms)
    val n = state(0)
    val last = state(Option.empty[CReactor])
    dynamicReaction(Vector(t)).named("nurse").write(n).write(last).mutation {
      val i = n.get
      last.get.foreach(Mut.delete(_))
      val k = Mut.create(s"k$i", InterplayPrograms.WdKid(i, if i % 2 == 0 then 5.ms else 15.ms))
      n.set(i + 1)
      last.set(Some(k))
    }

  /** Supervises the declared worker `s0`. At 10 ms a mutation creates worker `d` (fails at `dFail`)
    * and supervises it; at `deleteAt` it deletes `d` (or `s0` if `deleteDeclared`).
    */
  final class Hatchery(
      strategy: Strategy,
      s0Fail: Set[Duration],
      dFail: Set[Duration],
      deleteAt: Option[Duration],
      deleteDeclared: Boolean = false
  ) extends CReactor:
    val s0: SupervisionPrograms.Worker = child(SupervisionPrograms.Worker(s0Fail))
    val sup: Supervisor = supervise(strategy, s0)
    val log: cap.Output[Vector[Fault]] = output[Vector[Fault]]
    dynamicReaction(Vector(sup.faults)).effect(log)(log.set(sup.faults.get))
    val made = state(Option.empty[CReactor])
    val t: cap.Timer = timer(10.ms, 5.ms)
    dynamicReaction(Vector(t)).named("hatch").write(made).mutation {
      if cap.elapsed == 10.ms && made.get.isEmpty then
        val d = Mut.create("d", SupervisionPrograms.Worker(dFail))
        Mut.supervise(sup, d)
        made.set(Some(d))
      else if deleteAt.contains(cap.elapsed) then
        if deleteDeclared then Mut.deleteChild(s0)
        else made.get.foreach(Mut.delete(_))
    }
