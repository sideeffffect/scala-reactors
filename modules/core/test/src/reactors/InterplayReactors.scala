package reactors

import language.experimental.captureChecking
import language.experimental.safe

/** Reactors of [[InterplayPrograms]] (capture-checked, safe mode). */
object InterplayReactors:
  private def sworker(failAt: Set[Duration]): SupervisionReactors.Worker =
    SupervisionReactors.Worker(failAt)
  private def mworker(id: Int): _root_.reactors.Worker = _root_.reactors.Worker(id)

  given Codec[Vector[Int]] = Codec.via[String, Vector[Int]](
    _.mkString(","),
    s => if s.isEmpty then Vector.empty else s.split(',').toVector.map(_.toInt)
  )

  /** Outputs the faults of `sup` on `log`. */
  private def logFaults[S](sup: Supervisor, log: Output[Vector[Fault]]): Reaction[S] =
    Reaction[S].on(sup.faults).effects(log)((s, v) => (s, log := v.get(sup.faults)))

  /** Outputs its id when its watchdog (started at startup) expires. */
  final class WdKid(id: Int, timeout: Duration) extends Stateless:
    val wd: Watchdog = Watchdog(timeout)
    val out: Output[Int] = Output[Int]
    override def watchdogs = Vector(wd)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(wd)((s, _) => (s, wd.started())),
      Reaction[S].on(wd).effects(out)((s, _) => (s, out := id))
    )

  final class VecSink extends Stateless:
    val in: Input[Vector[Int]] = Input[Vector[Int]]
    val got: Output[Vector[Int]] = Output[Vector[Int]]
    override def inputs = Vector(in)
    override def outputs = Vector(got)
    override def reactions = Vector(
      Reaction[S].on(in).effects(got)((s, v) => (s, got := v.get(in)))
    )

  /** Deletes a child that is connected to an enclave. */
  final class DeleteLinked extends Stateless:
    val wr: Worker = mworker(1)
    val er: Worker = mworker(2)
    val w: Child.One[Worker] = Child.named("w", wr)
    val e: Child.One[Worker] = Child.named("e", er, enclave = true)
    override def children = Vector(w, e)
    override def connections = Vector(wr.out ~> er.in)
    override def reactions = Vector(
      Reaction[S].on(startup).deletes(w).mutation((s, _) => (s, Mutation.delete(w.reactor)))
    )

  final class Nest extends Stateless:
    val e: Child.One[Worker] = Child(mworker(1), enclave = true)
    override def children = Vector(e)

  /** Creates a reactor that contains an enclave. */
  final class CreateEnclave extends Stateless:
    override def reactions = Vector(
      Reaction[S].on(startup).mutation((s, _) => (s, Mutation.create("n", Nest())))
    )

  /** Every 10 ms creates worker `w<n>`. Throws at `throwAt`; at `dupAt` creates `w0` again, which
    * the engine rejects (and the state change of that mutation is lost).
    */
  final class Fickle(throwAt: Duration, dupAt: Duration) extends Reactor:
    type S <: Shapes.N[S]
    def initial: S = Rec.of[S](n = 0)
    val t: Timer = Timer(Duration.Zero, 10.ms)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S]
        .on(t)
        .mutation { (s, v) =>
          val first = v.tag.microstep == 0
          if v.elapsed == throwAt && first then throw IllegalStateException("mutation boom")
          val name = if v.elapsed == dupAt && first then "w0" else s"w${s.n}"
          (s.withN(s.n + 1), Mutation.create(name, mworker(s.n)))
        }
        .named("spawn")
    )

  final class FickleHost extends Stateless:
    val f: Child.One[Fickle] = Child(Fickle(20.ms, 40.ms))
    val sup: Supervisor = Supervisor(Strategy.oneForOne.intensity(5, 1.sec), f)
    val log: Output[Vector[Fault]] = Output[Vector[Fault]]
    override def children = Vector(f)
    override def supervisors = Vector(sup)
    override def outputs = Vector(log)
    override def reactions = Vector(logFaults(sup, log))

  /** Every 10 ms creates worker `w<n>`; the second time it also deletes the declared child `fixed`.
    * Its timer reaction throws at `failAt` (microstep 0).
    */
  final class Pool(failAt: Duration) extends Reactor:
    type S <: Shapes.N[S]
    def initial: S = Rec.of[S](n = 0)
    val fixed: Child.One[Worker] = Child(mworker(7))
    val t: Timer = Timer(Duration.Zero, 10.ms)
    override def children = Vector(fixed)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S]
        .on(t)
        .deletes(fixed)
        .mutation { (s, _) =>
          val i = s.n
          val m = for
            _ <- if i == 1 then Mutation.delete(fixed.reactor) else Mutation.unit
            _ <- Mutation.create(s"w$i", mworker(i))
          yield ()
          (s.withN(i + 1), m)
        }
        .named("grow"),
      Reaction[S].on(t) { (s, v) =>
        if v.elapsed == failAt && v.tag.microstep == 0 then throw IllegalStateException("pool")
        (s, Effects.none)
      }
    )

  final class PoolHost(failAt: Duration) extends Stateless:
    val pool: Child.One[Pool] = Child(Pool(failAt))
    val sup: Supervisor = Supervisor(Strategy.oneForOne, pool)
    val log: Output[Vector[Fault]] = Output[Vector[Fault]]
    override def children = Vector(pool)
    override def supervisors = Vector(sup)
    override def outputs = Vector(log)
    override def reactions = Vector(logFaults(sup, log))

  /** As [[Doubling]], but request 13 crashes at startup. */
  final class Flaky(req: Int) extends Responder[Int] with Stateless:
    val response: Output[Int] = Output[Int]
    val later: Action[Unit] = LogicalAction[Unit](req.ms)
    override def outputs = Vector(response)
    override def actions = Vector(later)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(response, later) { (s, _) =>
        if req == 13 then throw IllegalStateException(s"bad request $req")
        (s, if req == 0 then response := 0 else later.scheduled(()))
      },
      Reaction[S].on(later).effects(response)((s, _) => (s, response := 2 * req))
    )

  /** Escalates every fault of its worker (fails at 20 ms): beyond the federate's top level. */
  final class Escalator extends Stateless:
    val w: Child.One[SupervisionReactors.Worker] = Child(sworker(Set(20.ms)))
    val sup: Supervisor = Supervisor(Strategy.oneForOne.otherwise(Directive.Escalate), w)
    override def children = Vector(w)
    override def supervisors = Vector(sup)

  /** Sends 0, 1, 2, ... every 10 ms. */
  final class RelayTicker extends Reactor:
    type S <: Shapes.N[S]
    def initial: S = Rec.of[S](n = 0)
    val out: Output[Int] = Output[Int]
    val t: Timer = Timer(Duration.Zero, 10.ms)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(t).effects(out)((s, _) => (s.withN(s.n + 1), out := s.n))
    )

  /** Forwards ten times its input; at 3 its reaction throws, and no supervisor handles that. */
  final class FlakyRelay extends Stateless:
    val in: Input[Int] = Input[Int]
    val out: Output[Int] = Output[Int]
    override def inputs = Vector(in)
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction[S].on(in).effects(out) { (s, v) =>
        if v.get(in) == 3 then throw IllegalStateException("flaky at 3")
        (s, out := v.get(in) * 10)
      }
    )

  final class TwoInSink extends Stateless:
    val direct: Input[Int] = Input[Int]
    val relayed: Input[Int] = Input[Int]
    val gotDirect: Output[Int] = Output[Int]
    val gotRelayed: Output[Int] = Output[Int]
    override def inputs = Vector(direct, relayed)
    override def outputs = Vector(gotDirect, gotRelayed)
    override def reactions = Vector(
      Reaction[S].on(direct).effects(gotDirect) { (s, v) =>
        (s, gotDirect := v.get(direct))
      },
      Reaction[S].on(relayed).effects(gotRelayed) { (s, v) =>
        (s, gotRelayed := v.get(relayed))
      }
    )

  /** A [[FedReactors.FedSink]] under a supervisor that resumes on every fault. */
  final class GuardedSink extends Stateless:
    val in: Input[Int] = Input[Int]
    val sink: FedReactors.FedSink = FedReactors.FedSink(10.ms)
    val s: Child.One[FedReactors.FedSink] = Child.named("s", sink)
    val sup: Supervisor = Supervisor(Strategy.oneForOne.otherwise(Directive.Resume), s)
    val log: Output[Vector[Fault]] = Output[Vector[Fault]]
    override def inputs = Vector(in)
    override def outputs = Vector(log)
    override def children = Vector(s)
    override def supervisors = Vector(sup)
    override def connections = Vector(in ~> sink.in)
    override def reactions = Vector(logFaults(sup, log))

  // Mutations and watchdogs

  /** A watchdog of 25 ms armed at startup (outputs -1). Every 10 ms a mutation deletes the last kid
    * and creates kid `k<i>` with a watchdog of 5 ms (even `i`) or 15 ms (odd `i`): odd kids are
    * deleted before their watchdog expires.
    */
  final class WdNursery extends Reactor:
    type S <: WdNursery.Shape[S]
    def initial: S = Rec.of[S](n = 0, last = Option.empty[Reactor ^ {}])
    val wd: Watchdog = Watchdog(25.ms)
    val out: Output[Int] = Output[Int]
    val t: Timer = Timer(Duration.Zero, 10.ms)
    override def watchdogs = Vector(wd)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S].on(startup).effects(wd)((s, _) => (s, wd.started())),
      Reaction[S].on(wd).effects(out)((s, _) => (s, out := -1)),
      Reaction[S]
        .on(t)
        .named("nurse")
        .mutation { (s, _) =>
          val i = s.n
          // Create first, then delete: a `flatMap` lambda cannot return the new kid (S2-9).
          val m = Mutation
            .create(s"k$i", WdKid(i, if i % 2 == 0 then 5.ms else 15.ms))
            .flatMap(k => s.last.fold(Mutation.unit)(Mutation.delete).map(_ => k))
          (s.withN(i + 1).withLast(Some(m.value)), m)
        }
    )

  object WdNursery:
    type Shape[S] = Rec {
      val n: Int; def withN(v: Int): S
      val last: Option[Reactor ^ {}]; def withLast(v: Option[Reactor ^ {}]): S
    }

  // Mutations and enclaves

  /** Requests to a dynamic bank; its answers reach a sink 1 ms later; a spawner mutates the main
    * enclave at the same time. `enclaved`: the bank is an enclave.
    */
  final class EnclaveBank(enclaved: Boolean) extends Stateless:
    val reqsR: Requests = Requests(Vector(3, 0, 2, 1, 0, 4, 0))
    val bankR: DynamicBank[Int, Int] = DynamicBank[Int, Int](2, Doubling(_))
    val sinkR: VecSink = VecSink()
    val reqs: Child.One[Requests] = Child(reqsR)
    val bank: Child.One[DynamicBank[Int, Int]] = Child(bankR, enclave = enclaved)
    val sink: Child.One[VecSink] = Child(sinkR)
    val spawner: Child.One[Spawner] = Child(Spawner(Some(2)))
    override def children = Vector(reqs, bank, sink, spawner)
    override def connections =
      Vector(reqsR.out ~> bankR.in, (bankR.out ~> sinkR.in).after(1.ms))

  /** Connects a child to an enclave at run time. */
  final class CrossConnect extends Stateless:
    val wR: Worker = mworker(1)
    val eR: Worker = mworker(2)
    val w: Child.One[Worker] = Child(wR)
    val e: Child.One[Worker] = Child(eR, enclave = true)
    override def children = Vector(w, e)
    override def reactions = Vector(
      Reaction[S].on(startup).connects(wR.out, eR.in).mutation { (s, _) =>
        (s, Mutation.connect(wR.out, eR.in))
      }
    )

  /** A dynamic bank of [[Flaky]] responders under a supervisor: a bad request restarts the bank
    * (empty slots, no pending requests, no responders).
    */
  final class BankHost extends Stateless:
    val in: Input[Int] = Input[Int]
    val out: Output[Vector[Int]] = Output[Vector[Int]]
    val bankR: DynamicBank[Int, Int] = DynamicBank[Int, Int](2, Flaky(_))
    val bank: Child.One[DynamicBank[Int, Int]] = Child(bankR)
    val sup: Supervisor = Supervisor(Strategy.oneForOne.intensity(5, 1.sec), bank)
    val log: Output[Vector[Fault]] = Output[Vector[Fault]]
    override def inputs = Vector(in)
    override def outputs = Vector(out, log)
    override def children = Vector(bank)
    override def supervisors = Vector(sup)
    override def connections = Vector(in ~> bankR.in, bankR.out ~> out)
    override def reactions = Vector(logFaults(sup, log))

  final class SupervisedBank(reqs: Vector[Int]) extends Stateless:
    val srcR: Requests = Requests(reqs)
    val hostR: BankHost = BankHost()
    val sinkR: VecSink = VecSink()
    val src: Child.One[Requests] = Child(srcR)
    val host: Child.One[BankHost] = Child(hostR)
    val sink: Child.One[VecSink] = Child(sinkR)
    override def children = Vector(src, host, sink)
    override def connections = Vector(srcR.out ~> hostR.in, hostR.out ~> sinkR.in)

  // Federation

  val bankRequests: Vector[Int] = Vector(3, 13, 2, 1, 0, 4, 0)

  /** [[SupervisedBank]] with one federate per reactor. */
  final class FedBank(c: Coordination) extends Federation(c):
    val srcR: Requests = Requests(bankRequests)
    val hostR: BankHost = BankHost()
    val sinkR: VecSink = VecSink()
    val src: Federate[Requests] = Federate(srcR)
    val host: Federate[BankHost] = Federate(hostR)
    val sink: Federate[VecSink] = Federate(sinkR)
    override def children = Vector(src, host, sink)
    override def connections = Vector(
      Federation.link(src.port(srcR.out), host.port(hostR.in)),
      Federation.link(host.port(hostR.out), sink.port(sinkR.in))
    )

  final class EscalatingFed(c: Coordination) extends Federation(c):
    val srcR: FedReactors.Source = FedReactors.Source(10.ms, 100)
    val sinkR: FedReactors.FedSink = FedReactors.FedSink(10.ms)
    val src: Federate[FedReactors.Source] = Federate(srcR)
    val esc: Federate[Escalator] = Federate(Escalator())
    val sink: Federate[FedReactors.FedSink] = Federate(sinkR)
    override def children = Vector(src, esc, sink)
    override def connections = Vector(Federation.link(src.port(srcR.out), sink.port(sinkR.in)))

  /** `src` feeds `sink` directly and through `relay`, which fails at 30 ms; `policy` is the relay's
    * [[OnUnhandledFault]].
    */
  final class FailingRelayFed(c: Coordination, policy: OnUnhandledFault) extends Federation(c):
    val srcR: RelayTicker = RelayTicker()
    val relayR: FlakyRelay = FlakyRelay()
    val sinkR: TwoInSink = TwoInSink()
    val src: Federate[RelayTicker] = Federate(srcR)
    val relay: Federate[FlakyRelay] = Federate(relayR, onUnhandledFault = policy)
    val sink: Federate[TwoInSink] = Federate(sinkR)
    override def children = Vector(src, relay, sink)
    override def connections = Vector(
      Federation.link(src.port(srcR.out), relay.port(relayR.in)),
      Federation.link(src.port(srcR.out), sink.port(sinkR.direct)),
      Federation.link(relay.port(relayR.out), sink.port(sinkR.relayed))
    )

  final class GuardedPipeline extends Federation(Coordination.Decentralized):
    val srcR: FedReactors.Source = FedReactors.Source(10.ms, 6)
    val sinkR: GuardedSink = GuardedSink()
    val src: Federate[FedReactors.Source] = Federate(srcR)
    val sink: Federate[GuardedSink] = Federate(sinkR, maxwait = Some(Duration.Zero))
    override def children = Vector(src, sink)
    override def connections = Vector(Federation.link(src.port(srcR.out), sink.port(sinkR.in)))

  /** Connects a port of another federate to its child at startup (the run-time check rejects it).
    * `victim` is a pure view: a port of another federate cannot be declared.
    */
  final class Thief(victim: Output[Int] ^ {}) extends Stateless:
    val wR: Worker = mworker(1)
    val w: Child.One[Worker] = Child(wR)
    override def children = Vector(w)
    override def reactions = Vector(
      Reaction[S]
        .on(startup)
        .named("steal")
        .connects(wR.in)
        .mutation((s, _) => (s, Mutation.connect(victim, wR.in)))
    )

  final class ThiefFed(c: Coordination) extends Federation(c):
    val srcR: FedReactors.Source = FedReactors.Source(10.ms, 100)
    val sinkR: FedReactors.FedSink = FedReactors.FedSink(10.ms)
    val src: Federate[FedReactors.Source] = Federate(srcR)
    // A pure view, on purpose: `Thief` takes a port that it cannot declare.
    private val victim: Output[Int] ^ {} = Elements.tabulate(1)(_ => srcR)(0).out
    val thief: Federate[Thief] = Federate(Thief(victim))
    val sink: Federate[FedReactors.FedSink] = Federate(sinkR)
    override def children = Vector(src, thief, sink)
    override def connections = Vector(Federation.link(src.port(srcR.out), sink.port(sinkR.in)))

  // Mutations and supervision

  private type Made[S] = Rec {
    val made: Option[Reactor ^ {}]; def withMade(v: Option[Reactor ^ {}]): S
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
  ) extends Reactor:
    type S <: Made[S]
    def initial: S = Rec.of[S](made = Option.empty[Reactor ^ {}])
    val s0: Child.One[SupervisionReactors.Worker] = Child(sworker(s0Fail))
    val sup: Supervisor = Supervisor(strategy, s0)
    val log: Output[Vector[Fault]] = Output[Vector[Fault]]
    val t: Timer = Timer(10.ms, 5.ms)
    override def children = Vector(s0)
    override def supervisors = Vector(sup)
    override def outputs = Vector(log)
    override def timers = Vector(t)
    override def reactions = Vector(
      logFaults(sup, log),
      Reaction[S]
        .on(t)
        .supervises(sup)
        .deletes(s0)
        .named("hatch")
        .mutation { (s, v) =>
          if v.elapsed == 10.ms && s.made.isEmpty then
            val m = for
              d <- Mutation.create("d", sworker(dFail))
              _ <- Mutation.supervise(sup, d)
            yield d
            (s.withMade(Some(m.value)), m)
          else if deleteAt.contains(v.elapsed) then
            if deleteDeclared then (s, Mutation.delete(s0.reactor))
            else (s, s.made.fold(Mutation.unit)(Mutation.delete))
          else (s, Mutation.unit)
        }
    )

  /** Rest-for-one over declared `a`, `b`, then `d1`, `d2` created and supervised at startup. */
  final class Crew(failB: Set[Duration], failD1: Set[Duration]) extends Stateless:
    val a: Child.One[SupervisionReactors.Worker] = Child(sworker(Set.empty))
    val b: Child.One[SupervisionReactors.Worker] = Child(sworker(failB))
    val sup: Supervisor = Supervisor(Strategy.restForOne.intensity(5, 1.sec), a, b)
    val log: Output[Vector[Fault]] = Output[Vector[Fault]]
    override def children = Vector(a, b)
    override def supervisors = Vector(sup)
    override def outputs = Vector(log)
    override def reactions = Vector(
      logFaults(sup, log),
      Reaction[S]
        .on(startup)
        .supervises(sup)
        .named("crew")
        .mutation { (s, _) =>
          val m = for
            d1 <- Mutation.create("d1", sworker(failD1))
            _ <- Mutation.supervise(sup, d1)
            d2 <- Mutation.create("d2", sworker(Set.empty))
            _ <- Mutation.supervise(sup, d2)
          yield ()
          (s, m)
        }
    )
