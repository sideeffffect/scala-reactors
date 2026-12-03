package reactors

import reactors.typelevel.Runtime

import munit.CatsEffectSuite

/** Watchdogs: logical expiry in fast mode, physical expiry in real-time mode. */
class WatchdogSuite extends CatsEffectSuite:

  private def ms(n: Long) = Tag(n * 1000000L, 0)

  /** Restarts its watchdog on every tick until `ticks` ticks; reports each expiry. */
  final class Watcher(period: Duration, timeout: Duration, ticks: Int) extends Reactor:
    val t = timer(Duration.Zero, period)
    val n = state(0)
    val handled = state(0)
    val fired = output[Int]
    val w = watchdog(timeout)(handled.update(_ + 1))
    reaction(t).effects(w) {
      n.update(_ + 1)
      if n.get <= ticks then w.start()
    }
    reaction(w).effects(fired)(fired.set(handled.get))

  test("fast mode: expiry at start tag + timeout, after the last restart"):
    Runtime.run(Watcher(10.ms, 25.ms, 3), RunConfig(fast = true, timeout = Some(200.ms))).map { r =>
      // Restarts at 0, 10, 20 ms; expiry at 45 ms; the handler ran before the reaction.
      assertEquals(r.valuesOf("main.fired"), Vector(ms(45) -> 1))
    }

  test("fast mode: stop disarms; start with extra delays the expiry"):
    final class Top extends Reactor:
      val w = watchdog(10.ms)(())
      val v = watchdog(10.ms)(())
      val t = timer(5.ms)
      val keep = timer(50.ms) // an armed watchdog is no event
      val out = output[String]
      reaction(startup).effects(w, v) {
        w.start()
        v.start(extra = 7.ms)
      }
      reaction(t).effects(w)(w.stop())
      reaction(keep)(())
      reaction(w).effects(out)(out.set("w"))
      reaction(v).effects(out)(out.set("v"))
    Runtime.run(Top(), RunConfig(fast = true)).map { r =>
      assertEquals(r.valuesOf("main.out"), Vector(ms(17) -> "v"))
    }

  test("fast mode: pure start and stop effects"):
    final class Top extends Reactor:
      val w = watchdog(3.ms)(())
      val keep = timer(50.ms)
      val out = output[Long]
      reaction(startup).effects(w).pure(_ => w.started())
      reaction(keep)(())
      reaction(w).effects(out).pure(v => out := v.elapsed.toNanos)
    Runtime.run(Top(), RunConfig(fast = true)).map { r =>
      assertEquals(r.valuesOf("main.out").map(_._2), Vector(3000000L))
    }

  test("fast mode: an armed watchdog alone does not keep the program alive (reactor-c)"):
    final class Top extends Reactor:
      val w = watchdog(3.ms)(())
      val out = output[Int]
      reaction(startup).effects(w)(w.start())
      reaction(w).effects(out)(out.set(1))
    for
      starved <- Runtime.run(Top(), RunConfig(fast = true))
      kept <- Runtime.run(Top(), RunConfig(fast = true, keepalive = true, timeout = Some(10.ms)))
    yield
      assertEquals(starved.finalTag, Tag(0, 1))
      assertEquals(starved.valuesOf("main.out"), Vector.empty)
      assertEquals(kept.valuesOf("main.out"), Vector(ms(3) -> 1))

  test("a reaction cannot start a watchdog it does not declare"):
    final class Top extends Reactor:
      val w = watchdog(3.ms)(())
      reaction(startup)(w.start())
    Runtime.run(Top(), RunConfig(fast = true)).attempt.map { r =>
      assert(r.left.exists(_.getMessage.contains("not among its effects")), r)
    }

  test("handler effects must be actions of the same reactor"):
    final class Top extends Reactor:
      val out = output[Int]
      val w = watchdog(3.ms, out)(())
    intercept[AssemblyError](Assembly.of(Top()))

  test("real time: restarted in time, the watchdog never expires"):
    Runtime.run(Watcher(20.ms, 300.ms, 100), RunConfig(timeout = Some(400.ms))).map { r =>
      assertEquals(r.valuesOf("main.fired"), Vector.empty)
    }

  test("real time: a slow reaction elsewhere delays the restart; expiry tag is logical"):
    final class Slow extends Reactor:
      val t = timer(250.ms)
      reaction(t)(Thread.sleep(400))
    final class Top extends Reactor:
      val w = child(Watcher(100.ms, 150.ms, 100))
      val s = child(Slow())
    Runtime.run(Top(), RunConfig(timeout = Some(1.sec))).map { r =>
      // Last timely restart at 200 ms: physical time passes 350 ms while Slow blocks.
      val fired = r.valuesOf("main.w.fired")
      assert(fired.nonEmpty, r.trace.mkString("\n"))
      assertEquals(fired.head._1, ms(350))
      // The late restart at 300 ms runs after 450 ms of physical time, so its handler fires at
      // once and may run before reaction(w) at 350 ms reads the count: 1 or 2.
      assert(Set(1, 2).contains(fired.head._2), fired)
    }

  test("real time: the handler waits for the owner's running reaction (mutual exclusion)"):
    final class Top extends Reactor:
      val phase = state("init")
      val out = output[String]
      val w = watchdog(1.ms) {
        if phase.get != "startup done" then throw AssertionError(s"handler during ${phase.get}")
        phase.set("handled")
      }
      reaction(startup).effects(w) {
        w.start()
        Thread.sleep(100)
        phase.set("startup done")
      }
      reaction(w).effects(out)(out.set(phase.get))
    // keepalive: an armed watchdog is no event, so without it the program may starve and stop
    // before the expiry is queued (reactor-c has the same rule).
    Runtime.run(Top(), RunConfig(timeout = Some(300.ms), keepalive = true)).map { r =>
      assertEquals(r.valuesOf("main.out"), Vector(ms(1) -> "handled"))
    }
