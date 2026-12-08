package reactors

/** Programs for the supervision tests. Shared with `crosscheck`. */
object SupervisionPrograms:

  /** Counts the ticks of a 10 ms timer and outputs the count; throws at the logical times in
    * `failAt` (relative to the start), at microstep 0.
    */
  final class Worker(failAt: Set[Duration]) extends Reactor:
    val t = timer(Duration.Zero, 10.ms)
    val n = state(0)
    val out = output[Int]
    reaction(t).effects(out) {
      n.update(_ + 1)
      // Microstep 0 only: a restart at (t, 1) replays the tick at t.
      if failAt(elapsed) && tag.microstep == 0 then throw IllegalStateException("boom")
      out.set(n.get)
    }

  /** Three workers under one supervisor; `log` outputs the faults. */
  final class Team(strategy: Strategy, failA: Set[Duration], failB: Set[Duration]) extends Reactor:
    val a = child(new Worker(failA))
    val b = child(new Worker(failB))
    val c = child(new Worker(Set.empty))
    val sup = supervise(strategy, a, b, c)
    val log = output[Vector[Fault]]
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))

  /** A team under an outer supervisor. */
  final class Nested(inner: Strategy, outer: Strategy, failA: Set[Duration]) extends Reactor:
    val team = child(Team(inner, failA, Set.empty))
    val sup = supervise(outer, team)
    val log = output[Vector[Fault]]
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))

  /** Kicks a watchdog on each tick until `hangAt`, then stops kicking and outputting. With
    * `recordLag` (real time only), `lag` is the physical lag (ns) of each kick behind its tag, read
    * with `physicalNow` by a second reaction: a real-time start takes effect when the body returns,
    * so `physicalTime` (read before the body) would understate the lag.
    */
  final class Primary(hangAt: Duration, timeout: Duration, recordLag: Boolean) extends Reactor:
    val t = timer(Duration.Zero, 10.ms)
    val wd = watchdog(timeout)(())
    val out = output[Int]
    val lag = output[Long]
    reaction(t).effects(out, wd) {
      if elapsed < hangAt then
        wd.start()
        out.set(1)
    }
    if recordLag then
      reaction(t)
        .effects(lag)
        .withPhysicalTime(if elapsed < hangAt then lag.set((physicalNow - tag).toNanos))

  final class Backup extends Reactor:
    val t = timer(Duration.Zero, 10.ms)
    val out = output[Int]
    reaction(t).effects(out)(out.set(2))

  /** Forwards the primary in mode `normal`; a watchdog expiry switches to the backup. */
  final class Controller(hangAt: Duration, timeout: Duration = 25.ms, recordLag: Boolean = false)
      extends Reactor:
    val p = child(Primary(hangAt, timeout, recordLag))
    val b = child(Backup())
    val normal = initialMode
    val degraded = mode
    val sup = supervise(
      Strategy.oneForOne
        .watching(p.wd)
        .on(FaultKind.WatchdogExpired, Directive.Switch(degraded.reset)),
      p
    )
    val out = output[Int]
    val log = output[Vector[Fault]]
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))
    inMode(normal) {
      reaction(p.out).effects(out)(out.set(p.out.get))
    }
    inMode(degraded) {
      reaction(b.out).effects(out)(out.set(b.out.get))
    }

  /** A watchdog whose handler throws. */
  final class BadHandler extends Reactor:
    val n = state(0)
    val wd = watchdog(5.ms) {
      n.set(99)
      throw IllegalStateException("handler")
    }
    val out = output[Int]
    reaction(startup).effects(wd)(wd.start())
    reaction(wd).effects(out)(out.set(n.get))

  final class HandlerHost extends Reactor:
    val h = child(BadHandler())
    val sup = supervise(Strategy.oneForOne.otherwise(Directive.Resume), h)
    val log = output[Vector[Fault]]
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))
    val t = timer(20.ms)
    reaction(t)(())

  /** A sender that blocks once for `block` ms; a receiver with a 10 ms `deadlineFault`. */
  final class Slow(block: Long) extends Reactor:
    val t = timer(Duration.Zero, 50.ms)
    val out = output[Int]
    // Physical time (ns since start) at which `out` is sent (real-time tests).
    val sent = output[Long]
    reaction(t).effects(out, sent).withPhysicalTime {
      if elapsed == 50.ms then sleep(block.ms)
      sent.set((physicalNow - tag).toNanos + elapsed.toNanos)
      out.set(1)
    }

  final class Receiver extends Reactor:
    val in = input[Int]
    val n = state(0)
    val out = output[Int]
    reaction(in)
      .effects(out) {
        n.update(_ + 1)
        out.set(n.get)
      }
      .deadlineFault(10.ms)

  final class DeadlineHost(block: Long) extends Reactor:
    val s = child(Slow(block))
    val r = child(Receiver())
    connect(s.out, r.in)
    val sup = supervise(Strategy.oneForOne.otherwise(Directive.Resume), r)
    val log = output[Vector[Fault]]
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))

  final class TardySink extends Reactor:
    val in = input[Int]
    val n = state(0)
    val out = output[Int]
    reaction(in).effects(out) {
      n.update(_ + 1)
      out.set(n.get)
    }

  /** An enclave with its own 50 ms timer; its supervised child consumes the input. */
  final class TardyReceiver extends Reactor:
    val in = input[Int]
    val t = timer(Duration.Zero, 50.ms)
    val k = child(TardySink())
    connect(in, k.in)
    val sup = supervise(Strategy.oneForOne.otherwise(Directive.Resume), k)
    val log = output[Vector[Fault]]
    reaction(sup.faults).effects(log)(log.set(sup.faults.get))
    // Physical lag (ns) of the start of each tick behind its tag (real-time tests).
    val lag = output[Long]
    reaction(t).effects(lag).withPhysicalTime(lag.set((physicalTime - tag).toNanos))

  /** A sender enclave that blocks at 50 ms; the receiver enclave may wait at most `maxwait`. */
  final class TardyHost(block: Long, maxwait: Option[Duration]) extends Reactor:
    val s = enclaveNamed("s", Slow(block))
    val r = enclaveNamed("r", TardyReceiver(), maxwait)
    connect(s.out, r.in)

  /** Fast-mode programs whose traces must not depend on the runtime or the worker count. */
  val deterministic: Vector[(String, () => Reactor)] = Vector(
    "resume" -> (() => Team(Strategy.oneForOne.otherwise(Directive.Resume), Set(20.ms), Set.empty)),
    "restart" -> (() => Team(Strategy.oneForOne, Set(20.ms), Set.empty)),
    "one-for-all" -> (() => Team(Strategy.oneForAll, Set.empty, Set(20.ms))),
    "rest-for-one" -> (() => Team(Strategy.restForOne, Set.empty, Set(20.ms))),
    "stop" -> (() => Team(Strategy.oneForOne.otherwise(Directive.Stop), Set(20.ms), Set.empty)),
    "restart-after" -> (() => Team(Strategy.oneForOne.restartAfter(15.ms), Set(20.ms), Set.empty)),
    "intensity" -> (() =>
      Nested(Strategy.oneForOne.intensity(2, 100.ms), Strategy.oneForOne, Set(20.ms, 40.ms, 60.ms))
    ),
    "escalate" -> (() =>
      Nested(Strategy.oneForOne.otherwise(Directive.Escalate), Strategy.oneForOne, Set(20.ms))
    ),
    "watchdog-fallback" -> (() => Controller(30.ms)),
    "handler-crash" -> (() => HandlerHost())
  )
