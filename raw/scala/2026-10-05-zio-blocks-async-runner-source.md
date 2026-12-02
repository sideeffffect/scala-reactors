# zio-blocks async: wake and drive internals (source excerpts)

> Source: https://github.com/zio/zio-blocks/tree/main/async (files below); sources jar `dev.zio:zio-blocks-next-async_3:0.0.56`
> Collected: 2026-12-02
> Published: 2026-10-05 (v0.0.56); `main` checked 2026-12-02 (last push 2026-12-01), same logic

Verbatim excerpts, Apache License 2.0, Copyright 2024-2026 John A. De Goes and the ZIO Contributors.

## async/jvm/src/main/scala/zio/blocks/async/internal/AsyncRunner.scala (main, class Scaladoc)

```
 * Ready values settle synchronously. Suspended values are driven by serialized
 * tasks on `ForkJoinPool.commonPool()` (inline when the caller is already a
 * worker of that pool); a task exits whenever its current pollable is still
 * pending, and its registered waker submits the next task.
```

## AsyncRunner.SuspendedRunning (0.0.56)

```scala
    private val waker                                              = new Runnable { def run(): Unit = requestDrive() }
    def run(): Unit = {
      val current = Thread.currentThread()
      driverThread = current
      var missed = 1
      try {
        var continue = true
        while (continue) {
          driveUntilWait()
          missed = work.addAndGet(-missed)
          continue = missed != 0 && terminal.get() == null
        }
      } finally {
        if (driverThread eq current) driverThread = null
        if (terminal.get() != null) work.set(0)
      }
    }

    private def requestDrive(): Unit =
      if (work.getAndIncrement() == 0) {
        if (PlatformAsync.isSchedulerThread) run()
        else PlatformAsync.scheduleRaw(this)
      }

    private def runWaker(w: Runnable): Unit =
      try w.run()
      catch { case _: Throwable => () }
```

## async/jvm/src/main/scala/zio/blocks/async/internal/PlatformAsync.scala (0.0.56)

```scala
  def isSchedulerThread: Boolean = Thread.currentThread() match {
    case worker: ForkJoinWorkerThread => worker.getPool eq ForkJoinPool.commonPool()
    case _                            => false
  }

  def scheduleRaw(runnable: Runnable): Unit = ForkJoinPool.commonPool().execute(runnable)
```

## async/shared/src/main/scala/zio/blocks/async/Completer.scala (0.0.56)

```scala
  @tailrec
  private def settle(value: AnyRef): Unit = {
    val s = state.get
    if (s == null) {
      if (!state.compareAndSet(null, value)) settle(value)
    } else if (s.isInstanceOf[WaitingMarker]) {
      if (state.compareAndSet(s, value)) {
        // Wake every registered waiter: one promise-backed Async may be
        // observed by several independent drivers (fan-out), each of which
        // registered its own onComplete while pending. A throwing waker is a
        // defect of that one driver — it must not starve the rest of the
        // chain, nor surface inside the completing I/O callback.
        var w = s.asInstanceOf[WaitingMarker]
        while (w ne null) {
          try w.onComplete.run()
          catch { case _: Throwable => () }
          w = w.next
        }
      } else settle(value)
    }
    // else: already settled — first writer wins, ignore subsequent attempts.
  }
```
