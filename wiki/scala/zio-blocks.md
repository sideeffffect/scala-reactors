# ZIO Blocks

> Sources: ZIO, zio-blocks docs (async, installation, resource), 2026-10-05; first-hand use in `runtime-zioblocks`, 2026-12-02
> Raw: [Async reference](../../raw/scala/zio-blocks-async-reference.md); [Installation](../../raw/scala/zio-blocks-installation.md); [Resource reference](../../raw/scala/zio-blocks-resource-reference.md)

## Overview

[zio-blocks](https://github.com/zio/zio-blocks) (v0.0.56) is a family of small Scala 3 libraries
without an effect system: `async` (`Async[A]`), `scope` (`Scope`, `Resource`, `Wire`),
`streams`, `ringbuffer`, `chunk`, `schema` and more. This project uses `async`, `scope` and
`streams` in `runtime-zioblocks` (`modules/runtime-zioblocks/src/reactors/zioblocks/Runtime.scala`).
It has **no parser library**, so the "zio-blocks side" LF parser (`lfparser-zioblocks`) is
hand-written and has no dependencies ([LF Tools](../project/lf-tools.md)). Plain ZIO was not
needed.

## Build

- Scala 3.10 needs the `zio-blocks-next-<module>` artifacts; they are compiled with
  `-experimental`, so the calling module needs `-experimental` too (Mill:
  `mvn"dev.zio::zio-blocks-next-async:0.0.56"`). `zio-blocks-<module>` is for Scala 2.13 / 3.9.
- `async` pulls in `dotty-cps-async` (direct style) and `combinators`.
- Under `-Werror`, the `Async.async` and `Async.attempt` macros give "unused explicit parameter"
  and "Catching Throwable" warnings that point into zio-blocks code. Fix:
  `-Wconf:msg=unused explicit parameter:s` and `-Wconf:msg=Catching Throwable:s` on that module.
- `cellar` cannot read these jars (TASTy from a newer compiler). Read the sources jar from the
  coursier cache instead (`~/.cache/coursier/.../zio-blocks-next-async_3-0.0.56-sources.jar`).

## Async

- `Async[A]` is **eager**: building it runs the synchronous part, up to the first genuine wait (a
  `Pollable` that says "not yet"). Not referentially transparent; closer to `Future` than to `IO`.
- Waits come only from a `Pollable`: `Completer[A]` (complete once; first `succeed`/`fail` wins),
  `Async.Running[A]` (from `.start`), or your own.
- `Async.async { ... }` with `.await` inside: a `while` loop with awaits is stack-safe; use it for
  long loops instead of recursive `flatMap` over pending values.
- `Async.start(body)` runs `body` on its own daemon thread; `fa.start` drives `fa` on
  `ForkJoinPool.commonPool()` tasks. To run a loop off the caller's thread:
  `Async.start(()).flatMap(_ => loop).start`.
- `.block` parks the caller; use only at the edge (main, tests).
- No sleep: use a `ScheduledExecutorService` that completes a `Completer`.

## Gotchas found here

- **`Completer.succeed` resumes the waiting continuation inline**, on the completing thread
  (stack: `wakeUnsafe` → `Completer.succeed` → `FlatMapPollable.poll` → the waiting loop). In the
  runtime, enclave A's `coord.completed` (inside the coordinator lock) woke enclave B and ran B's
  loop on A's stack; B and A then livelocked in `canProcess` (hang in 2 of 6 cross-check runs,
  `EnclaveSimpleConnection`). Fix: complete Completers from a pool task
  (`ForkJoinPool.commonPool().execute(() => c.succeed(x))`), also from the timer thread.
  Regression test: enclave stress test in `RuntimeContract` (hangs without the fix).
- **Cancelling a `Running` from its own completion leaves it unsettled**:
  `r.join.ensuring(Async.attempt(r.cancel()))` never completed. A finished run needs no cancel;
  only the `Resource` release cancels.
- `Resource.use(f)` needs `Unscoped[B]` for the result. Instances exist for primitives and
  collections of `Unscoped`; a case class with `Any` fields needs an explicit
  `given Unscoped[RunResult]` (at package level, so `import reactors.zioblocks.given` works).
- `new Completer[A]`, not `Completer[A]()` (a class without a universal apply).

## Scope and streams

- `Resource.acquireRelease(acquire)(release)` is lazy; `resource.use(f)` opens a child of
  `Scope.global` and runs finalizers after `f`.
- `Stream[E, A].foreachAsync(f: A => Async[Unit]): Async[Either[E, Unit]]` feeds values
  (`Running.feed`).

## See Also

- [Runtime Implementation](../project/runtime-implementation.md)
- [JVM Reactor Landscape](jvm-reactor-landscape.md)
- [Cats Effect TestControl](cats-effect-testcontrol.md)
- [Scala Project Setup](project-setup.md)
