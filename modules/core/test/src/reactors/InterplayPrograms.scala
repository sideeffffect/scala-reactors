package reactors

import Federation.link

/** Programs for the feature-interplay tests: mutations with watchdogs, enclaves, supervision and
  * federation. Shared with `crosscheck`. Not capture-checked: federations (S2-6), `DynamicBank`
  * (kernel), mutations that use a supervisor or a child port or create in a `flatMap` (S2-9), and
  * `deterministic` (S2-9). The other reactors are in [[InterplayReactors]] (capture-checked, safe
  * mode).
  */
object InterplayPrograms:
  export InterplayReactors.*
  private type SWorker = SupervisionPrograms.Worker
  private def sworker(failAt: Set[Duration]): SWorker = SupervisionPrograms.Worker(failAt)
  private def mworker(id: Int): _root_.reactors.Worker = _root_.reactors.Worker(id)

  given Codec[Vector[Int]] = Codec.via[String, Vector[Int]](
    _.mkString(","),
    s => if s.isEmpty then Vector.empty else s.split(',').toVector.map(_.toInt)
  )

  /** Outputs the faults of `sup` on `log`. */
  private def logFaults[S](sup: Supervisor, log: Output[Vector[Fault]]): Reaction[S] =
    Reaction[S](on = Vector(sup.faults), effects = Vector(log)) { (s, v) =>
      (s, log := v.get(sup.faults))
    }

  private type Made[S] = Rec { val made: Option[Reactor]; def withMade(v: Option[Reactor]): S }

  // Mutations and watchdogs

  /** A watchdog of 25 ms armed at startup (outputs -1). Every 10 ms a mutation deletes the last kid
    * and creates kid `k<i>` with a watchdog of 5 ms (even `i`) or 15 ms (odd `i`): odd kids are
    * deleted before their watchdog expires.
    */
  final class WdNursery extends Reactor:
    type S <: WdNursery.Shape[S]
    def initial: S = Rec.of[S](n = 0, last = Option.empty[Reactor])
    val wd = Watchdog(25.ms)
    val out = Output[Int]
    val t = Timer(Duration.Zero, 10.ms)
    override def watchdogs = Vector(wd)
    override def outputs = Vector(out)
    override def timers = Vector(t)
    override def reactions = Vector(
      Reaction[S](on = Vector(startup), effects = Vector(wd))((s, _) => (s, wd.started())),
      Reaction[S](on = Vector(wd), effects = Vector(out))((s, _) => (s, out := -1)),
      Reaction
        .mutation[S](on = Vector(t)) { (s, _) =>
          val i = s.n
          val m = for
            _ <- s.last.fold(Mutation.unit)(Mutation.delete)
            k <- Mutation.create(s"k$i", WdKid(i, if i % 2 == 0 then 5.ms else 15.ms))
          yield k
          (s.withN(i + 1).withLast(Some(m.value)), m)
        }
        .named("nurse")
    )

  object WdNursery:
    type Shape[S] = Rec {
      val n: Int; def withN(v: Int): S
      val last: Option[Reactor]; def withLast(v: Option[Reactor]): S
    }

  // Mutations and enclaves

  /** Requests to a dynamic bank; its answers reach a sink 1 ms later; a spawner mutates the main
    * enclave at the same time. `enclaved`: the bank is an enclave.
    */
  final class EnclaveBank(enclaved: Boolean) extends Stateless:
    val reqs = Child(Requests(Vector(3, 0, 2, 1, 0, 4, 0)))
    val bank = Child(DynamicBank[Int, Int](2, Doubling(_)), enclave = enclaved)
    val sink = Child(VecSink())
    val spawner = Child(Spawner(Some(2)))
    override def children = Vector(reqs, bank, sink, spawner)
    override def connections =
      Vector(reqs(_.out) ~> bank(_.in), (bank(_.out) ~> sink(_.in)).after(1.ms))

  /** Connects a child to an enclave at run time. */
  final class CrossConnect extends Stateless:
    val w = Child(mworker(1))
    val e = Child(mworker(2), enclave = true)
    override def children = Vector(w, e)
    override def reactions = Vector(
      Reaction.mutation[S](on = Vector(startup))((s, _) => (s, Mutation.connect(w(_.out), e(_.in))))
    )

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
    type S <: Made[S]
    def initial: S = Rec.of[S](made = Option.empty[Reactor])
    val s0 = Child(sworker(s0Fail))
    val sup = Supervisor(strategy, s0)
    val log = Output[Vector[Fault]]
    val t = Timer(10.ms, 5.ms)
    override def children = Vector(s0)
    override def supervisors = Vector(sup)
    override def outputs = Vector(log)
    override def timers = Vector(t)
    override def reactions = Vector(
      logFaults(sup, log),
      Reaction
        .mutation[S](on = Vector(t)) { (s, v) =>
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
        .named("hatch")
    )

  /** Rest-for-one over declared `a`, `b`, then `d1`, `d2` created and supervised at startup. */
  final class Crew(failB: Set[Duration], failD1: Set[Duration]) extends Stateless:
    val a = Child(sworker(Set.empty))
    val b = Child(sworker(failB))
    val sup = Supervisor(Strategy.restForOne.intensity(5, 1.sec), a, b)
    val log = Output[Vector[Fault]]
    override def children = Vector(a, b)
    override def supervisors = Vector(sup)
    override def outputs = Vector(log)
    override def reactions = Vector(
      logFaults(sup, log),
      Reaction
        .mutation[S](on = Vector(startup)) { (s, _) =>
          val m = for
            d1 <- Mutation.create("d1", sworker(failD1))
            _ <- Mutation.supervise(sup, d1)
            d2 <- Mutation.create("d2", sworker(Set.empty))
            _ <- Mutation.supervise(sup, d2)
          yield ()
          (s, m)
        }
        .named("crew")
    )

  /** A dynamic bank of [[Flaky]] responders under a supervisor: a bad request restarts the bank
    * (empty slots, no pending requests, no responders).
    */
  final class BankHost extends Stateless:
    val in = Input[Int]
    val out = Output[Vector[Int]]
    val bank = Child(DynamicBank[Int, Int](2, Flaky(_)))
    val sup = Supervisor(Strategy.oneForOne.intensity(5, 1.sec), bank)
    val log = Output[Vector[Fault]]
    override def inputs = Vector(in)
    override def outputs = Vector(out, log)
    override def children = Vector(bank)
    override def supervisors = Vector(sup)
    override def connections = Vector(in ~> bank(_.in), bank(_.out) ~> out)
    override def reactions = Vector(logFaults(sup, log))

  final class SupervisedBank(reqs: Vector[Int]) extends Stateless:
    val src = Child(Requests(reqs))
    val host = Child(BankHost())
    val sink = Child(VecSink())
    override def children = Vector(src, host, sink)
    override def connections = Vector(src(_.out) ~> host(_.in), host(_.out) ~> sink(_.in))

  // Federation

  val bankRequests: Vector[Int] = Vector(3, 13, 2, 1, 0, 4, 0)

  /** [[SupervisedBank]] with one federate per reactor. */
  final class FedBank(c: Coordination) extends Federation(c):
    val src = Federate(Requests(bankRequests))
    val host = Federate(BankHost())
    val sink = Federate(VecSink())
    override def children = Vector(src, host, sink)
    override def connections = Vector(
      link(src.out(_.out), host.in(_.in)),
      link(host.out(_.out), sink.in(_.in))
    )

  final class EscalatingFed(c: Coordination) extends Federation(c):
    val src = Federate(FedPrograms.Source(10.ms, 100))
    val esc = Federate(Escalator())
    val sink = Federate(FedPrograms.FedSink(10.ms))
    override def children = Vector(src, esc, sink)
    override def connections = Vector(link(src.out(_.out), sink.in(_.in)))

  /** Connects a port of another federate to its child at startup. */
  final class Thief(victim: Output[Int]) extends Stateless:
    val w = Child(mworker(1))
    override def children = Vector(w)
    override def reactions = Vector(
      Reaction
        .mutation[S](on = Vector(startup))((s, _) => (s, Mutation.connect(victim, w(_.in))))
        .named("steal")
    )

  final class ThiefFed(c: Coordination) extends Federation(c):
    val src = Federate(FedPrograms.Source(10.ms, 100))
    val thief = Federate(Thief(src.reactor.out))
    val sink = Federate(FedPrograms.FedSink(10.ms))
    override def children = Vector(src, thief, sink)
    override def connections = Vector(link(src.out(_.out), sink.in(_.in)))

  /** `src` feeds `sink` directly and through `relay`, which fails at 30 ms; `policy` is the relay's
    * [[OnUnhandledFault]].
    */
  final class FailingRelayFed(c: Coordination, policy: OnUnhandledFault) extends Federation(c):
    val src = Federate(RelayTicker())
    val relay = Federate(FlakyRelay(), onUnhandledFault = policy)
    val sink = Federate(TwoInSink())
    override def children = Vector(src, relay, sink)
    override def connections = Vector(
      link(src.out(_.out), relay.in(_.in)),
      link(src.out(_.out), sink.in(_.direct)),
      link(relay.out(_.out), sink.in(_.relayed))
    )

  final class GuardedPipeline extends Federation(Coordination.Decentralized):
    val src = Federate(FedPrograms.Source(10.ms, 6))
    val sink = Federate(GuardedSink(), maxwait = Some(Duration.Zero))
    override def children = Vector(src, sink)
    override def connections = Vector(link(src.out(_.out), sink.in(_.in)))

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
