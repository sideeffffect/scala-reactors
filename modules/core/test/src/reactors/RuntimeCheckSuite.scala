package reactors

import reactors.Engine.Next
import reactors.RuntimeCheckPrograms.*

/** E2: the run-time effect checks stay where the static check has holes. Each test is a program
  * that compiles but uses an element it does not declare; the engine rejects it at run time.
  */
class RuntimeCheckSuite extends munit.FunSuite:

  /** A fast-mode driver of one enclave on one worker. */
  private def run(main: Reactor, tags: Int): RunResult =
    val asm = Assembly.of(main)
    val timeout = Some(Duration.nanos((tags - 1) * 1_000_000L))
    val cfg = RunConfig(fast = true, timeout = timeout)
    val platform = new Platform:
      def submit(f: Long => Unit): Unit = ()
      def submitBlocking(f: Long => Unit): Unit = ()
    val prog = Engine.program(asm, cfg, 0L, platform)
    val s = prog.schedulers.head
    def processTag(g: Tag, last: Boolean): Unit =
      s.beginTag(g, 0L, last)
      var batch = s.nextBatch()
      while batch.nonEmpty do
        s.commit(batch.map(rid => s.runOne(rid, 0L)), 0L)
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
          if !s.canProcess(t, 0L) || !s.begin(t, 0L) then fail(s"cannot begin $t")
          processTag(t, last)
          if last then result = Some(s.finishRun(t))
    prog.release()
    result.get

  /** A reaction built from data (as the LF elaborator does): the compiler checks nothing. */
  private final class FromData extends Stateless:
    val out: Output[Int] = Output[Int]
    override def outputs = Vector(out)
    override def reactions = Vector(
      Reaction.of[S](
        Vector(startup),
        Vector.empty,
        Vector.empty,
        None,
        None,
        Body.Pure[S]((s, _) => (s, out := 1), "out := 1")
      )
    )

  test("a reaction from Reaction.of that writes an undeclared port fails at run time"):
    val e = intercept[ReactorError](run(FromData(), 1))
    assert(e.getMessage.contains("is not among its effects"), clue(e.getMessage))

  test(
    "a mutation that connects an own output given to .connects, not .effects, fails at run time"
  ):
    val e = intercept[ReactorError](run(ConnectsOwnOutput(), 1))
    assert(e.getMessage.contains("is not among its effects"), clue(e.getMessage))
