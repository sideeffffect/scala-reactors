package reactors

import language.experimental.captureChecking

import reactors.cap.*

/** Programs for the feature-interplay tests: mutations with watchdogs, enclaves, supervision and
  * federation. Shared with `crosscheck`.
  */
object InterplayPrograms:
  private type SWorker = SupervisionPrograms.Worker
  private def sworker(failAt: Set[Duration]): SWorker^ = SupervisionPrograms.Worker(failAt)
  private def mworker(id: Int): _root_.reactors.Worker^ = _root_.reactors.Worker(id)

  given Codec[Vector[Int]] = Codec.via[String, Vector[Int]](
    _.mkString(","),
    s => if s.isEmpty then Vector.empty else s.split(',').toVector.map(_.toInt)
  )

  // Mutations and watchdogs

  /** Outputs its id when its watchdog (started at startup) expires. */
  final class WdKid(id: Int, timeout: Duration) extends Reactor:
    val wd: Watchdog^ = watchdog(timeout)(())
    val out: Output[Int]^ = output[Int]
    reaction(startup).effects(wd)(wd.start())
    reaction(wd).effects(out)(out.set(id))

  /** The static part of [[InterplayDynamic.WdNursery]]: a watchdog of 25 ms armed at startup
    * (outputs -1).
    */
  abstract class WdNurseryBase extends Reactor:
    val wd: Watchdog^ = watchdog(25.ms)(())
    val out: Output[Int]^ = output[Int]
    reaction(startup).effects(wd)(wd.start())
    reaction(wd).effects(out)(out.set(-1))

  // Mutations and enclaves

  final class VecSink extends Reactor:
    val in: Input[Vector[Int]]^ = input[Vector[Int]]
    val got: Output[Vector[Int]]^ = output[Vector[Int]]
    reaction(in).effects(got)(got.set(in.get))

  /** Requests to a dynamic bank; its answers reach a sink 1 ms later; a spawner mutates the main
    * enclave at the same time. `enclaved`: the bank is an enclave.
    */
  final class EnclaveBank(enclaved: Boolean) extends Reactor:
    val reqs: Requests^ = child(Requests(Vector(3, 0, 2, 1, 0, 4, 0)))
    val bank: DynamicBank[Int, Int]^ =
      if enclaved then enclaveNamed("bank", DynamicBank[Int, Int](2, Doubling(_)))
      else childNamed("bank", DynamicBank[Int, Int](2, Doubling(_)))
    val sink: VecSink^ = child(VecSink())
    val spawner: Spawner^ = child(Spawner(Some(2)))
    connect(reqs.out, bank.in)
    connect(bank.out, sink.in, 1.ms)

  /** Connects a child to an enclave at run time. */
  final class CrossConnect extends Reactor:
    val w: Worker^ = child(mworker(1))
    val e: Worker^ = enclaveNamed("e", mworker(2))
    mutation(startup).changes(w, e)(Mut.connect(w.out, e.in))

  /** Deletes a child that is connected to an enclave. */
  final class DeleteLinked extends Reactor:
    val w: Worker^ = child(mworker(1))
    val e: Worker^ = enclaveNamed("e", mworker(2))
    connect(w.out, e.in)
    mutation(startup).changes(w)(Mut.deleteChild(w))

  final class Nest extends Reactor:
    val e: Worker^ = enclaveNamed("e", mworker(1))

  /** Creates a reactor that contains an enclave. */
  final class CreateEnclave extends Reactor:
    mutation(startup)(Mut.create("n", Nest()): Unit)

  // Mutations and supervision

  /** Every 10 ms creates worker `w<n>`. Throws at `throwAt`; at `dupAt` creates `w0` again, which
    * the engine rejects.
    */
  final class Fickle(throwAt: Duration, dupAt: Duration) extends Reactor:
    val t: Timer^ = timer(Duration.Zero, 10.ms)
    val n: State.Of[Int, this.type]^ = state(0)
    mutation(t).named("spawn").writes(n) {
      val first = tag.microstep == 0
      if elapsed == throwAt && first then throw IllegalStateException("mutation boom")
      val name = if elapsed == dupAt && first then "w0" else s"w${n.get}"
      val _ = Mut.create(name, mworker(n.get))
      n.set(n.get + 1)
    }

  final class FickleHost extends Reactor:
    val f: Fickle^ = child(Fickle(20.ms, 40.ms))
    val sup: Supervisor^ = supervise(Strategy.oneForOne.intensity(5, 1.sec), f)
    val log: Output[Vector[Fault]]^ = output[Vector[Fault]]
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))

  /** Every 10 ms creates worker `w<n>`; the second time it also deletes the declared child `fixed`.
    * Its timer reaction throws at `failAt` (microstep 0).
    */
  final class Pool(failAt: Duration) extends Reactor:
    val fixed: Worker^ = child(mworker(7))
    val t: Timer^ = timer(Duration.Zero, 10.ms)
    val n: State.Of[Int, this.type]^ = state(0)
    mutation(t).named("grow").changes(fixed).writes(n) {
      val i = n.get
      if i == 1 then Mut.deleteChild(fixed)
      val _ = Mut.create(s"w$i", mworker(i))
      n.set(i + 1)
    }
    reaction(t)(if elapsed == failAt && tag.microstep == 0 then throw IllegalStateException("pool"))

  final class PoolHost(failAt: Duration) extends Reactor:
    val pool: Pool^ = child(Pool(failAt))
    val sup: Supervisor^ = supervise(Strategy.oneForOne, pool)
    val log: Output[Vector[Fault]]^ = output[Vector[Fault]]
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))

  /** Rest-for-one over declared `a`, `b`, then `d1`, `d2` created and supervised at startup. */
  final class Crew(failB: Set[Duration], failD1: Set[Duration]) extends Reactor:
    val a: SWorker^ = child(sworker(Set.empty))
    val b: SWorker^ = child(sworker(failB))
    val sup: Supervisor^ = supervise(Strategy.restForOne.intensity(5, 1.sec), a, b)
    val log: Output[Vector[Fault]]^ = output[Vector[Fault]]
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))
    mutation(startup).named("crew").changes(sup) {
      Mut.supervise(sup, Mut.create("d1", sworker(failD1)))
      Mut.supervise(sup, Mut.create("d2", sworker(Set.empty)))
    }

  /** As [[Doubling]], but request 13 crashes at startup. */
  final class Flaky(req: Int) extends Responder[Int]:
    val response: Output[Int]^ = output[Int]
    val later: LogicalAction[Unit]^ = logicalAction[Unit](req.ms)
    reaction(startup).effects(response, later) {
      if req == 13 then throw IllegalStateException(s"bad request $req")
      if req == 0 then response.set(0) else later.schedule(())
    }
    reaction(later).effects(response)(response.set(2 * req))

  /** A dynamic bank of [[Flaky]] responders under a supervisor: a bad request restarts the bank
    * (empty slots, no pending requests, no responders).
    */
  final class BankHost extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Vector[Int]]^ = output[Vector[Int]]
    val bank: DynamicBank[Int, Int]^ = child(DynamicBank[Int, Int](2, Flaky(_)))
    val sup: Supervisor^ = supervise(Strategy.oneForOne.intensity(5, 1.sec), bank)
    val log: Output[Vector[Fault]]^ = output[Vector[Fault]]
    connect(in, bank.in)
    connect(bank.out, out)
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))

  final class SupervisedBank(reqs: Vector[Int]) extends Reactor:
    val src: Requests^ = child(Requests(reqs))
    val host: BankHost^ = child(BankHost())
    val sink: VecSink^ = child(VecSink())
    connect(src.out, host.in)
    connect(host.out, sink.in)

  // Federation

  val bankRequests: Vector[Int] = Vector(3, 13, 2, 1, 0, 4, 0)

  /** [[SupervisedBank]] with one federate per reactor. */
  final class FedBank(c: Coordination) extends Federation(c):
    val src: Federate[Requests] = federate[Requests](Requests(bankRequests))
    val host: Federate[BankHost] = federate[BankHost](BankHost())
    val sink: Federate[VecSink] = federate[VecSink](VecSink())
    link(src.out(_.out), host.in(_.in))
    link(host.out(_.out), sink.in(_.in))

  /** Escalates every fault of its worker (fails at 20 ms): beyond the federate's top level. */
  final class Escalator extends Reactor:
    val w: SWorker^ = child(sworker(Set(20.ms)))
    val sup: Supervisor^ = supervise(Strategy.oneForOne.otherwise(Directive.Escalate), w)

  final class EscalatingFed(c: Coordination) extends Federation(c):
    val src: Federate[FedPrograms.Source] = federate[FedPrograms.Source](FedPrograms.Source(10.ms, 100))
    val esc: Federate[Escalator] = federate[Escalator](Escalator())
    val sink: Federate[FedPrograms.FedSink] = federate[FedPrograms.FedSink](FedPrograms.FedSink(10.ms))
    link(src.out(_.out), sink.in(_.in))

  /** Connects a port of another federate to its child at startup. */
  final class Thief(victim: Output[Int]^) extends Reactor:
    val w: Worker^ = child(mworker(1))
    mutation(startup).named("steal").changes(victim, w)(Mut.connect(victim, w.in))

  final class ThiefFed(c: Coordination) extends Federation(c):
    private val source = FedPrograms.Source(10.ms, 100)
    val src: Federate[FedPrograms.Source] = federate[FedPrograms.Source](source)
    val thief: Federate[Thief] = federate[Thief](Thief(source.out))
    val sink: Federate[FedPrograms.FedSink] = federate[FedPrograms.FedSink](FedPrograms.FedSink(10.ms))
    link(src.out(_.out), sink.in(_.in))

  /** Sends 0, 1, 2, ... every 10 ms. */
  final class RelayTicker extends Reactor:
    val out: Output[Int]^ = output[Int]
    val t: Timer^ = timer(Duration.Zero, 10.ms)
    val n: State.Of[Int, this.type]^ = state(0)
    reaction(t).effects(out).writes(n) {
      out.set(n.get)
      n.update(_ + 1)
    }

  /** Forwards ten times its input; at 3 its reaction throws, and no supervisor handles that. */
  final class FlakyRelay extends Reactor:
    val in: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
    reaction(in).effects(out) {
      if in.get == 3 then throw IllegalStateException("flaky at 3") else out.set(in.get * 10)
    }

  final class TwoInSink extends Reactor:
    val direct: Input[Int]^ = input[Int]
    val relayed: Input[Int]^ = input[Int]
    val gotDirect: Output[Int]^ = output[Int]
    val gotRelayed: Output[Int]^ = output[Int]
    reaction(direct).effects(gotDirect)(gotDirect.set(direct.get))
    reaction(relayed).effects(gotRelayed)(gotRelayed.set(relayed.get))

  /** `src` feeds `sink` directly and through `relay`, which fails at 30 ms; `policy` is the relay's
    * [[OnUnhandledFault]].
    */
  final class FailingRelayFed(c: Coordination, policy: OnUnhandledFault) extends Federation(c):
    val src: Federate[RelayTicker] = federate[RelayTicker](RelayTicker())
    val relay: Federate[FlakyRelay] = federate[FlakyRelay](FlakyRelay(), onUnhandledFault = policy)
    val sink: Federate[TwoInSink] = federate[TwoInSink](TwoInSink())
    link(src.out(_.out), relay.in(_.in))
    link(src.out(_.out), sink.in(_.direct))
    link(relay.out(_.out), sink.in(_.relayed))

  /** A [[FedPrograms.FedSink]] under a supervisor that resumes on every fault. */
  final class GuardedSink extends Reactor:
    val in: Input[Int]^ = input[Int]
    val s: FedPrograms.FedSink^ = child(FedPrograms.FedSink(10.ms))
    val sup: Supervisor^ = supervise(Strategy.oneForOne.otherwise(Directive.Resume), s)
    val log: Output[Vector[Fault]]^ = output[Vector[Fault]]
    connect(in, s.in)
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))

  final class GuardedPipeline extends Federation(Coordination.Decentralized):
    val src: Federate[FedPrograms.Source] = federate[FedPrograms.Source](FedPrograms.Source(10.ms, 6))
    val sink: Federate[GuardedSink] = federate[GuardedSink](GuardedSink(), maxwait = Some(Duration.Zero))
    link(src.out(_.out), sink.in(_.in))

  /** Programs whose fast-mode trace is defined: equal for any worker count and runtime. */
  def deterministic: Vector[(String, () => Reactor^)] = Vector(
    "watchdog-nursery" -> (() => InterplayDynamic.WdNursery()),
    "enclave-bank" -> (() => EnclaveBank(true)),
    "supervise-created" -> (() => InterplayDynamic.Hatchery(Strategy.oneForOne, Set.empty, Set(30.ms), None)),
    "delete-supervised" -> (() => InterplayDynamic.Hatchery(Strategy.oneForAll, Set(40.ms), Set.empty, Some(25.ms))),
    "one-for-all-dynamic" -> (() => InterplayDynamic.Hatchery(Strategy.oneForAll, Set(30.ms), Set.empty, None)),
    "mutation-fault" -> (() => FickleHost()),
    "restart-restores" -> (() => PoolHost(30.ms)),
    "rest-for-one-dynamic" -> (() => Crew(Set(20.ms), Set.empty)),
    "supervised-bank" -> (() => SupervisedBank(bankRequests))
  )
