package reactors

import language.experimental.captureChecking
import language.experimental.safe

/** Reactors of [[InterplayPrograms]] (capture-checked, safe mode). */
object InterplayReactors:
  private def sworker(failAt: Set[Duration]): SupervisionReactors.Worker =
    SupervisionReactors.Worker(failAt)
  private def mworker(id: Int): _root_.reactors.Worker = _root_.reactors.Worker(id)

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
      Reaction[S].on(startup).mutation((s, _) => (s, Mutation.delete(w.reactor)))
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
