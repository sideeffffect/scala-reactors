package reactors.capports

import reactors.{Assembly, Duration, Engine, Platform, RunConfig, RunResult}
import reactors.Engine.Next

/** Runs a [[CapReactor]] on the core engine, on the calling thread, in fast mode (logical time does
  * not wait for physical time). One enclave, no physical actions: enough for the prototype.
  */
object Run:
  private def now(): Long = System.nanoTime()

  private val platform: Platform = new Platform:
    def submit(f: Long => Unit): Unit = f(now())
    def submitBlocking(f: Long => Unit): Unit = f(now())

  def apply(main: CapReactor, timeout: Duration): RunResult =
    val asm = Assembly.of(CapReactor.toReactor(main))
    val prog = Engine.program(asm, RunConfig(fast = true, timeout = Some(timeout)), now(), platform)
    val s = prog.schedulers match
      case Vector(one) => one
      case more        => throw reactors.ReactorError(s"${more.size} enclaves: not supported")

    def processTag(g: reactors.Tag, last: Boolean): Unit =
      s.beginTag(g, now(), last)
      var batch = s.nextBatch()
      while batch.nonEmpty do
        s.commit(batch.map(rid => s.runOne(rid, now())), now())
        batch = s.nextBatch()
      s.endOfTag(g, now())

    var result: Option[RunResult] = None
    while result.isEmpty do
      s.resetSignal()
      val t0 = now()
      s.next(t0) match
        case Next.Await     => throw reactors.ReactorError("the program waits for an outside event")
        case Next.Finish(t) =>
          processTag(t, last = true)
          result = Some(s.finishRun(t))
        case Next.Step(t, last) =>
          if !s.canProcess(t, t0) then throw reactors.ReactorError("cannot process the next tag")
          if s.begin(t, now()) then
            processTag(t, last)
            if last then result = Some(s.finishRun(t))
    prog.release()
    result.get
