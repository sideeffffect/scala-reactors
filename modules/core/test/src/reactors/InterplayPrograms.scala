package reactors

/** Programs for the feature-interplay tests: mutations with watchdogs, enclaves, supervision and
  * federation. Shared with `crosscheck`.
  */
object InterplayPrograms:
  private type SWorker = SupervisionPrograms.Worker
  private def sworker(failAt: Set[Duration]): SWorker = SupervisionPrograms.Worker(failAt)
  private def mworker(id: Int): _root_.reactors.Worker = _root_.reactors.Worker(id)

  given Codec[Vector[Int]] = Codec.via[String, Vector[Int]](
    _.mkString(","),
    s => if s.isEmpty then Vector.empty else s.split(',').toVector.map(_.toInt)
  )

  // Mutations and watchdogs

  /** Outputs its id when its watchdog (started at startup) expires. */
  final class WdKid(id: Int, timeout: Duration) extends Reactor:
    val wd = watchdog(timeout)(())
    val out = output[Int]
    reaction(startup).effects(wd)(wd.start())
    reaction(wd).effects(out)(out.set(id))

  /** A watchdog of 25 ms armed at startup (outputs -1). Every 10 ms a mutation deletes the last kid
    * and creates kid `k<i>` with a watchdog of 5 ms (even `i`) or 15 ms (odd `i`): odd kids are
    * deleted before their watchdog expires.
    */
  final class WdNursery extends Reactor:
    val wd = watchdog(25.ms)(())
    val out = output[Int]
    reaction(startup).effects(wd)(wd.start())
    reaction(wd).effects(out)(out.set(-1))
    val t = timer(Duration.Zero, 10.ms)
    val n = state(0)
    val last = state(Option.empty[Reactor])
    mutation(t).named("nurse") { v =>
      val i = v(n)
      for
        _ <- v(last).fold(Mutation.unit)(Mutation.delete)
        k <- Mutation.create(s"k$i", WdKid(i, if i % 2 == 0 then 5.ms else 15.ms))
        _ <- Mutation.effects((n := i + 1) ++ (last := Some(k)))
      yield ()
    }

  // Mutations and enclaves

  final class VecSink extends Reactor:
    val in = input[Vector[Int]]
    val got = output[Vector[Int]]
    reaction(in).effects(got)(got.set(in.get))

  /** Requests to a dynamic bank; its answers reach a sink 1 ms later; a spawner mutates the main
    * enclave at the same time. `enclaved`: the bank is an enclave.
    */
  final class EnclaveBank(enclaved: Boolean) extends Reactor:
    val reqs = child(Requests(Vector(3, 0, 2, 1, 0, 4, 0)))
    val bank =
      if enclaved then enclaveNamed("bank", DynamicBank[Int, Int](2, Doubling(_)))
      else childNamed("bank", DynamicBank[Int, Int](2, Doubling(_)))
    val sink = child(VecSink())
    val spawner = child(Spawner(Some(2)))
    connect(reqs.out, bank.in)
    connect(bank.out, sink.in, 1.ms)

  /** Connects a child to an enclave at run time. */
  final class CrossConnect extends Reactor:
    val w = child(mworker(1))
    val e = enclave(mworker(2))
    mutation(startup)(_ => Mutation.connect(w.out, e.in))

  /** Deletes a child that is connected to an enclave. */
  final class DeleteLinked extends Reactor:
    val w = child(mworker(1))
    val e = enclave(mworker(2))
    connect(w.out, e.in)
    mutation(startup)(_ => Mutation.delete(w))

  final class Nest extends Reactor:
    val e = enclave(mworker(1))

  /** Creates a reactor that contains an enclave. */
  final class CreateEnclave extends Reactor:
    mutation(startup)(_ => Mutation.create("n", Nest()))

  // Mutations and supervision

  /** Supervises the declared worker `s0`. At 10 ms a mutation creates worker `d` (fails at `dFail`)
    * and supervises it; at `deleteAt` it deletes `d` (or `s0` if `deleteDeclared`).
    */
  final class Hatchery(
      strategy: Strategy,
      s0Fail: Set[Duration],
      dFail: Set[Duration],
      deleteAt: Option[Duration],
      deleteDeclared: Boolean = false
  ) extends Reactor:
    val s0 = child(sworker(s0Fail))
    val sup = supervise(strategy, s0)
    val log = output[Vector[Fault]]
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))
    val made = state(Option.empty[Reactor])
    val t = timer(10.ms, 5.ms)
    mutation(t).named("hatch") { v =>
      if v.elapsed == 10.ms && v(made).isEmpty then
        for
          d <- Mutation.create("d", sworker(dFail))
          _ <- Mutation.supervise(sup, d)
          _ <- Mutation.effects(made := Some(d))
        yield ()
      else if deleteAt.contains(v.elapsed) then
        if deleteDeclared then Mutation.delete(s0)
        else v(made).fold(Mutation.unit)(Mutation.delete)
      else Mutation.unit
    }

  /** Every 10 ms creates worker `w<n>`. Throws at `throwAt`; at `dupAt` creates `w0` again, which
    * the engine rejects.
    */
  final class Fickle(throwAt: Duration, dupAt: Duration) extends Reactor:
    val t = timer(Duration.Zero, 10.ms)
    val n = state(0)
    mutation(t).named("spawn") { v =>
      val first = v.tag.microstep == 0
      if v.elapsed == throwAt && first then throw IllegalStateException("mutation boom")
      val name = if v.elapsed == dupAt && first then "w0" else s"w${v(n)}"
      Mutation.create(name, mworker(v(n))) *> Mutation.effects(n := v(n) + 1)
    }

  final class FickleHost extends Reactor:
    val f = child(Fickle(20.ms, 40.ms))
    val sup = supervise(Strategy.oneForOne.intensity(5, 1.sec), f)
    val log = output[Vector[Fault]]
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))

  /** Every 10 ms creates worker `w<n>`; the second time it also deletes the declared child `fixed`.
    * Its timer reaction throws at `failAt` (microstep 0).
    */
  final class Pool(failAt: Duration) extends Reactor:
    val fixed = child(mworker(7))
    val t = timer(Duration.Zero, 10.ms)
    val n = state(0)
    mutation(t).named("grow") { v =>
      val i = v(n)
      for
        _ <- if i == 1 then Mutation.delete(fixed) else Mutation.unit
        _ <- Mutation.create(s"w$i", mworker(i))
        _ <- Mutation.effects(n := i + 1)
      yield ()
    }
    reaction(t)(if elapsed == failAt && tag.microstep == 0 then throw IllegalStateException("pool"))

  final class PoolHost(failAt: Duration) extends Reactor:
    val pool = child(Pool(failAt))
    val sup = supervise(Strategy.oneForOne, pool)
    val log = output[Vector[Fault]]
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))

  /** Rest-for-one over declared `a`, `b`, then `d1`, `d2` created and supervised at startup. */
  final class Crew(failB: Set[Duration], failD1: Set[Duration]) extends Reactor:
    val a = child(sworker(Set.empty))
    val b = child(sworker(failB))
    val sup = supervise(Strategy.restForOne.intensity(5, 1.sec), a, b)
    val log = output[Vector[Fault]]
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))
    mutation(startup).named("crew") { _ =>
      for
        d1 <- Mutation.create("d1", sworker(failD1))
        _ <- Mutation.supervise(sup, d1)
        d2 <- Mutation.create("d2", sworker(Set.empty))
        _ <- Mutation.supervise(sup, d2)
      yield ()
    }

  /** As [[Doubling]], but request 13 crashes at startup. */
  final class Flaky(req: Int) extends Responder[Int]:
    val response = output[Int]
    val later = logicalAction[Unit](req.ms)
    reaction(startup).effects(response, later) {
      if req == 13 then throw IllegalStateException(s"bad request $req")
      if req == 0 then response.set(0) else later.schedule(())
    }
    reaction(later).effects(response)(response.set(2 * req))

  /** A dynamic bank of [[Flaky]] responders under a supervisor: a bad request restarts the bank
    * (empty slots, no pending requests, no responders).
    */
  final class BankHost extends Reactor:
    val in = input[Int]
    val out = output[Vector[Int]]
    val bank = child(DynamicBank[Int, Int](2, Flaky(_)))
    val sup = supervise(Strategy.oneForOne.intensity(5, 1.sec), bank)
    val log = output[Vector[Fault]]
    connect(in, bank.in)
    connect(bank.out, out)
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))

  final class SupervisedBank(reqs: Vector[Int]) extends Reactor:
    val src = child(Requests(reqs))
    val host = child(BankHost())
    val sink = child(VecSink())
    connect(src.out, host.in)
    connect(host.out, sink.in)

  // Federation

  val bankRequests: Vector[Int] = Vector(3, 13, 2, 1, 0, 4, 0)

  /** [[SupervisedBank]] with one federate per reactor. */
  final class FedBank(c: Coordination) extends Federation(c):
    val src = federate(Requests(bankRequests))
    val host = federate(BankHost())
    val sink = federate(VecSink())
    link(src.out(_.out), host.in(_.in))
    link(host.out(_.out), sink.in(_.in))

  /** Escalates every fault of its worker (fails at 20 ms): beyond the federate's top level. */
  final class Escalator extends Reactor:
    val w = child(sworker(Set(20.ms)))
    val sup = supervise(Strategy.oneForOne.otherwise(Directive.Escalate), w)

  final class EscalatingFed(c: Coordination) extends Federation(c):
    val src = federate(FedPrograms.Source(10.ms, 100))
    val esc = federate(Escalator())
    val sink = federate(FedPrograms.FedSink(10.ms))
    link(src.out(_.out), sink.in(_.in))

  /** Connects a port of another federate to its child at startup. */
  final class Thief(victim: Output[Int]) extends Reactor:
    val w = child(mworker(1))
    mutation(startup).named("steal")(_ => Mutation.connect(victim, w.in))

  final class ThiefFed(c: Coordination) extends Federation(c):
    val src = federate(FedPrograms.Source(10.ms, 100))
    val thief = federate(Thief(src.reactor.out))
    val sink = federate(FedPrograms.FedSink(10.ms))
    link(src.out(_.out), sink.in(_.in))

  /** Sends 0, 1, 2, ... every 10 ms. */
  final class RelayTicker extends Reactor:
    val out = output[Int]
    val t = timer(Duration.Zero, 10.ms)
    val n = state(0)
    reaction(t).effects(out) {
      out.set(n.get)
      n.update(_ + 1)
    }

  /** Forwards ten times its input; at 3 its reaction throws, and no supervisor handles that. */
  final class FlakyRelay extends Reactor:
    val in = input[Int]
    val out = output[Int]
    reaction(in).effects(out) {
      if in.get == 3 then throw IllegalStateException("flaky at 3") else out.set(in.get * 10)
    }

  final class TwoInSink extends Reactor:
    val direct = input[Int]
    val relayed = input[Int]
    val gotDirect = output[Int]
    val gotRelayed = output[Int]
    reaction(direct).effects(gotDirect)(gotDirect.set(direct.get))
    reaction(relayed).effects(gotRelayed)(gotRelayed.set(relayed.get))

  /** `src` feeds `sink` directly and through `relay`, which fails at 30 ms; `policy` is the relay's
    * [[OnUnhandledFault]].
    */
  final class FailingRelayFed(c: Coordination, policy: OnUnhandledFault) extends Federation(c):
    val src = federate(RelayTicker())
    val relay = federate(FlakyRelay(), onUnhandledFault = policy)
    val sink = federate(TwoInSink())
    link(src.out(_.out), relay.in(_.in))
    link(src.out(_.out), sink.in(_.direct))
    link(relay.out(_.out), sink.in(_.relayed))

  /** A [[FedPrograms.FedSink]] under a supervisor that resumes on every fault. */
  final class GuardedSink extends Reactor:
    val in = input[Int]
    val s = child(FedPrograms.FedSink(10.ms))
    val sup = supervise(Strategy.oneForOne.otherwise(Directive.Resume), s)
    val log = output[Vector[Fault]]
    connect(in, s.in)
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))

  final class GuardedPipeline extends Federation(Coordination.Decentralized):
    val src = federate(FedPrograms.Source(10.ms, 6))
    val sink = federate(GuardedSink(), maxwait = Some(Duration.Zero))
    link(src.out(_.out), sink.in(_.in))

  /** Programs whose fast-mode trace is defined: equal for any worker count and runtime. */
  val deterministic: Vector[(String, () => Reactor)] = Vector(
    "watchdog-nursery" -> (() => WdNursery()),
    "enclave-bank" -> (() => EnclaveBank(true)),
    "supervise-created" -> (() => Hatchery(Strategy.oneForOne, Set.empty, Set(30.ms), None)),
    "delete-supervised" -> (() => Hatchery(Strategy.oneForAll, Set(40.ms), Set.empty, Some(25.ms))),
    "one-for-all-dynamic" -> (() => Hatchery(Strategy.oneForAll, Set(30.ms), Set.empty, None)),
    "mutation-fault" -> (() => FickleHost()),
    "restart-restores" -> (() => PoolHost(30.ms)),
    "rest-for-one-dynamic" -> (() => Crew(Set(20.ms), Set.empty)),
    "supervised-bank" -> (() => SupervisedBank(bankRequests))
  )
