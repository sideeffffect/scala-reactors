package reactors

import reactors.Engine.Next
import reactors.FootprintPrograms.*

/** Footprint parallelism (E4): reactions of one reactor with separate `.state[F]` footprints share
  * a level, run in parallel and give the same outputs as the serial (LF) order.
  */
class FootprintParallelSuite extends munit.FunSuite:

  override def munitTimeout = scala.concurrent.duration.Duration(5, "min")

  /** A fast-mode driver of one enclave: each level on a [[LevelPool]] of `workers` threads. */
  private def run(main: Reactor, workers: Int, tags: Int): RunResult =
    val asm = Assembly.of(main)
    val timeout = Some(Duration.nanos((tags - 1) * 1_000_000L))
    val cfg = RunConfig(fast = true, timeout = timeout, workers = workers)
    val platform = new Platform:
      def submit(f: Long => Unit): Unit = ()
      def submitBlocking(f: Long => Unit): Unit = ()
    val prog = Engine.program(asm, cfg, 0L, platform)
    val s = prog.schedulers.head
    val pool = Option.when(workers > 1)(LevelPool(workers))
    def processTag(g: Tag, last: Boolean): Unit =
      s.beginTag(g, 0L, last)
      var batch = s.nextBatch()
      while batch.nonEmpty do
        val bufs = pool match
          case Some(p) => p.run(batch, rid => s.runOne(rid, 0L))
          case None    => batch.map(rid => s.runOne(rid, 0L))
        s.commit(bufs, 0L)
        batch = s.nextBatch()
      s.endOfTag(g, 0L)
    var result: Option[RunResult] = None
    while result.isEmpty do
      s.next(0L) match
        case Next.Await     => fail("the driver has nothing to wait for")
        case Next.Finish(t) =>
          processTag(t, last = true)
          result = Some(s.finishRun(t))
        case Next.Step(t, last) =>
          // One enclave, fast mode: it may always process its next tag.
          if !s.canProcess(t, 0L) || !s.begin(t, 0L) then fail(s"cannot begin $t")
          processTag(t, last)
          if last then result = Some(s.finishRun(t))
    prog.release()
    result.get

  /** Port values per tag, sorted inside a tag (the order of parallel reactions is free). */
  private def outputs(r: RunResult): Vector[String] =
    r.trace.groupBy(_.tag).toVector.sortBy(_._1).flatMap { (t, es) =>
      es.flatMap(_.writes.map((p, v) => s"$t ${p.split('.').last}=$v")).sorted
    }

  private def levels(main: Reactor): Vector[Int] = Assembly.of(main).reactions.map(_.level)

  test("separate footprints share a level") {
    assertEquals(levels(Quad(10)), Vector(0, 0, 0, 0))
  }

  test("footprints that write one field keep the priority order") {
    assertEquals(levels(Shared()), Vector(0, 1))
    val r = outputs(run(Shared(), 4, 2))
    // a = 1: o1 sees 1, sets 2; o2 sees 2, sets 3. Next tag: o1 sees 3, o2 sees 6.
    assertEquals(r.map(_.split(' ').last), Vector("o1=1", "o2=2", "o1=3", "o2=6"), clue(r))
  }

  test("a causality loop through a relaxed priority edge is still rejected") {
    val e = intercept[AssemblyError](Assembly.of(LoopTop()))
    assert(e.errors.exists(_.startsWith("causality loop")), clue(e.errors))
  }

  test("a write outside the footprint is an error, not a lost write") {
    val e = intercept[ReactorError](run(Stray(), 1, 2))
    assert(
      e.getMessage.contains("writes state b, which is not in its footprint"),
      clue(e.getMessage)
    )
  }

  test("Quad: 4 workers give the outputs of 1 worker") {
    val serial = outputs(run(Quad(2000), 1, 50))
    for _ <- 1 to 5 do assertEquals(outputs(run(Quad(2000), 4, 50)), serial)
  }

  test("random reactors: footprint-parallel = serial without footprints (property)") {
    val rnd = scala.util.Random(20261230L)
    for round <- 1 to 60 do
      val n = 2 + rnd.nextInt(5)
      val steps = Vector.tabulate(n)(i => Step(rnd.nextInt(Menu.kinds), rnd.nextInt(1000), i))
      val rounds = rnd.nextInt(3000)
      val serial = outputs(run(Random(steps, rounds, fp = false), 1, 20))
      val par = Random(steps, rounds, fp = true)
      assertEquals(outputs(run(par, 4, 20)), serial, clue((round, steps, levels(par))))
      assertEquals(outputs(run(Random(steps, rounds, fp = true), 1, 20)), serial, clue(steps))
  }
