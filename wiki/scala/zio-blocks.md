# ZIO Blocks

> Sources: ZIO, zio-blocks docs (async, installation, resource), 2026-10-05; first-hand use in `runtime-zio`, 2026-12-02; issue #2039 and PRs #2040, #2041, 2026-12-02; PRs #2040 (merge state) and #2057, 2026-12-04; release v0.0.57, issue #2064, PR #2065, dotty-cps-async #143 and PR #146, 2026-12-05; PR #2065 review and merge, snapshot `0.0.58+6-82201d4f`, 2026-12-10; dotty-cps-async 1.4.1/1.4.2 and zio-blocks #2092, 2026-12-15; DCA #250 reply and 1.4.2 on Maven Central, 2026-12-15; #2057 and #2095 merged, snapshot `0.0.58+20-8bbf3635`, 2026-12-19; zio-parser and zio-blocks repos, 2026-12-02
> Raw: [Async reference](../../raw/scala/zio-blocks-async-reference.md); [Installation](../../raw/scala/zio-blocks-installation.md); [Resource reference](../../raw/scala/zio-blocks-resource-reference.md); [Wake and drive internals](../../raw/scala/2026-10-05-zio-blocks-async-runner-source.md); [zio-parser and zio-blocks parsers](../../raw/scala/2026-12-02-zio-parser-and-zio-blocks-parsers.md)

## Overview

[zio-blocks](https://github.com/zio/zio-blocks) (snapshot `0.0.58+20-8bbf3635-SNAPSHOT`, see Build) is a family of small Scala 3 libraries
without an effect system: `async` (`Async[A]`), `scope` (`Scope`, `Resource`, `Wire`),
`streams`, `ringbuffer`, `chunk`, `schema` and more. This project uses `async` (handles only), `scope` and `streams` in `runtime-zio` (`modules/runtime-zio/src/reactors/zio/Runtime.scala`).
It has **no parser library**, so the "zio-blocks side" LF parser (`lfparser-zio`) is
hand-written and has no dependencies ([LF Tools](../project/lf-tools.md)). Plain ZIO was not
needed.

### Parser options (checked 2026-12-02)

- zio-blocks: no general parser-combinator module. `combinators` is type-level
  (`Tuples`, `Eithers`, `Unions`), not parsing. Some modules have their own hand-written,
  format-specific parsers (`markdown` `docs.Parser`, `config-hocon` `HoconParser`, `smithy`
  `SmithyParser`, `schema` `PathParser`/`SchemaParser`); none is reusable for a new grammar.
- [zio-parser](https://github.com/zio/zio-parser) (`dev.zio::zio-parser`, v0.1.13, 2026-11-19):
  the ZIO ecosystem parser library. Invertible `Syntax`: one grammar gives a parser and a
  printer. Scala 2.12/2.13/3, JVM/JS/Native. It depends on `zio` and `zio-streams` (not on
  zio-blocks), so using it would add ZIO core to the "zio-blocks side". Small project (29 stars),
  stage "Development", releases were idle 2024-11 to 2026-11.
- Decision stands: the hand-written parser keeps `lfparser-zio` free of ZIO core. zio-parser
  is the candidate if a "ZIO side" parser is wanted later (open question).

## Build

- Scala 3.10 needs the `zio-blocks-next-<module>` artifacts; they are compiled with
  `-experimental`, so the calling module needs `-experimental` too (Mill:
  `mvn"dev.zio::zio-blocks-next-async:<version>"`). `zio-blocks-<module>` is for Scala 2.13 / 3.9.
- Version (2026-12-19): snapshot `0.0.58+20-8bbf3635-SNAPSHOT`, because #2065, #2057 and #2095
  (dotty-cps-async 1.4.2) merged after the 0.0.58 release. Before: `0.0.58+6-82201d4f` (2026-12-10).
  Snapshot number: `+N` = `ahead_by` of `gh api repos/zio/zio-blocks/compare/v0.0.58...<sha>`. `Common.repositories` in `build.mill` adds the snapshots repository. Move to the
  next release (0.0.59 or later) when it is out, and remove that repository.
- `async` pulls in `dotty-cps-async` (direct style) and `combinators`.
- Under `-Werror`, code that calls `Async.async` gets "unused explicit parameter" (from
  dotty-cps-async's `cps.async`, fixed in its 1.4.2). Fixed: zio-blocks uses 1.4.2 since #2095
  (2026-12-15), so the snapshot brings it. No `-Wconf` and no pin. From 2026-12-15 to 2026-12-19
  `runtime-zio` pinned 1.4.2 itself; the pin is removed.
  The "Catching Throwable" `-Wconf` was removed on 2026-12-10 (fixed by #2065). Causes and
  upstream status: see the `-Wconf` bullet under Gotchas.
- `cellar` cannot read these jars (TASTy from a newer compiler). Read the sources jar from the
  coursier cache instead (`~/.cache/coursier/.../zio-blocks-next-async_3-<version>-sources.jar`).

## Async

> It is not an analogue of `IO`. Rule of this project (ADR
> [0007](../../docs/adr/0007-let-the-resource-own-running-work.md), 2027-01-02): return an `Async`
> only for the start or the end of work that **already runs** and completes once (`Running.join`,
> `Runtime.rti`, `Runtime.startFederate`). Never for internal control flow, and not because a method
> calls something that waits: on the JVM a blocking loop on its own thread is simpler. See
> [Runtime Implementation](../project/runtime-implementation.md), zio-blocks driver.

- **Which type for a handle?** `Completer.peek: Async[A]` is the result only; `Async.Running[A]` can
  also cancel its driver (not the work behind a `Completer`). If a `Resource` owns the work, give out
  the plain `Async[A]`, as cats-effect `background` gives only the join. `Async.Running` has members
  private to zio-blocks: your own handle cannot extend it, so it contains an `Async`.
- `new Completer[A]`, not `Completer[A]()`: its companion is private, so the short form does not
  compile.
- `.block` throws `InterruptedException` on an interrupt of the waiting thread.

- `Async[A]` is **eager**: building it runs the synchronous part, up to the first genuine wait (a
  `Pollable` that says "not yet"). Not referentially transparent; closer to `Future` than to `IO`.
- Waits come only from a `Pollable`: `Completer[A]` (complete once; first `succeed`/`fail` wins),
  `Async.Running[A]` (from `.start`), or your own.
- `Async.async { ... }` with `.await` inside: a `while` loop with awaits is stack-safe; use it for
  long loops instead of recursive `flatMap` over pending values.
- `Async.start(body)` runs `body` on its own **new** daemon thread (`AsyncRunner.startEval`:
  `new Thread` per call, named `zio-blocks-async-eval`), so never per level or per reaction: it
  cost this project 16.8 µs per trivial reaction (see
  [Runtime Implementation](../project/runtime-implementation.md) Parallel levels); `fa.start` drives `fa` on
  `ForkJoinPool.commonPool()` tasks. To run a loop off the caller's thread:
  `Async.start(()).flatMap(_ => loop).start`.
- `.block` parks the caller; use only at the edge (main, tests).
- No sleep: use a `ScheduledExecutorService` that completes a `Completer`.

## Gotchas found here

- **A wake on a commonPool worker runs the woken computation inline and nested.**
  `Completer.settle` calls each waker on the completing thread; the waker of a started run is
  `requestDrive()`, which calls `run()` directly when `PlatformAsync.isSchedulerThread` (the
  thread is a `ForkJoinPool.commonPool()` worker), else schedules a pool task. Upstream calls it
  intended ("inline when the caller is already a worker of that pool", `AsyncRunner` Scaladoc on
  `main`, 2026-12-01). Consequences, each shown with zio-blocks alone (scala-cli repro below):
  1. `succeed` returns only after the woken computation suspends or ends; it runs **inside the
     caller's locks** (`Thread.holdsLock` is true in the continuation).
  2. The caller is **starved** meanwhile: a continuation that waits for a flag the caller sets
     after `succeed` never sees it (it gave up after 2 s).
  3. **Nesting is unbounded**: run i completes the completer of run i+1, and so on. With the
     default stack, 300 runs finish and 500 do not. The `StackOverflowError` is **swallowed**
     (`catch { case _: Throwable => () }` in `Completer.settle` and `runWaker`): 0 runs failed,
     304 of 700 stay pending forever, no error anywhere. `-XX:ThreadStackSize=262144` makes 20000
     finish, so the hang is the overflow.
  A completion from a plain thread (timer, `new Thread`) is scheduled, not inline.
- **How it hit this project** (2026-12-02): the engine's enclaves busy-waited (each turn woke
  itself, see [Runtime Implementation](../project/runtime-implementation.md)). Enclave A's
  `coord.completed` (holding the coordinator lock) woke B; B's loop ran nested on A's stack and
  spun; A could not continue until B suspended, which needed A: livelock (2 of 6 cross-check runs,
  `EnclaveSimpleConnection`; jstack: one worker at 39 s CPU in `noMoreInput` / `eot`, the others
  BLOCKED on the lock). After the engine fix the inline variant passes the contract and
  cross-check suites (3 and 5 runs), but a chain of 1000 enclaves runs on one thread with 36+
  nested drivers and gave no result in 390 s (81 s with the pool hop, 42 s on cats-effect). So
  on 0.0.56 the driver completed every `Completer` in a new pool task (`later`, removed 2026-12-05, in
  `modules/runtime-zio/src/reactors/zio/Runtime.scala`).
- **Upstream: issue [zio/zio-blocks#2039](https://github.com/zio/zio-blocks/issues/2039), PRs
  [zio/zio-blocks#2041](https://github.com/zio/zio-blocks/pull/2041) (merged 2026-12-02) and
  [zio/zio-blocks#2040](https://github.com/zio/zio-blocks/pull/2040) (merged 2026-12-03, `5f5ce814`)** (filed 2026-12-02).
  #2041 only changes `Completer.settle` and `runWaker` to catch `NonFatal`; its test makes a
  `Completer` waker throw a `StackOverflowError` and expects `succeed` to rethrow it. #2040 is
  stacked on it. A fork PR cannot use another fork branch as its base, so #2040 targets `main`
  and also contains #2041's commits. Each PR has a test-only commit first, then the fix, so CI
  shows the tests fail without the fix. CI: #2041 test-only commit fails 1 test; #2040
  test-only commit fails the 2 new tests on JDK 17, but on the JDK 25 + coverage job the test JVM
  stops with a `StackOverflowError` (exit 255): with `NonFatal`, the chain's overflow reaches ZIO
  Test as a fatal error. #2041 alone is green on all 20 checks. #2040: `requestDrive` (the wake path) drives inline only when a thread-local depth counter,
  raised in `SuspendedRunning.run`, is 0; otherwise `scheduleRaw` (a push to the worker's local
  queue, stealable). `kick` (`start`) still drives inline inside a driver: a first version that
  also scheduled `start` broke 2 tests in `streams` (`AsyncConcurrentReadersReachableSpec`), whose
  test hooks call `reader.close().start` and then `.block` inside a driver. 3 new tests in `AsyncConcurrencySpec`; 2 of them fail without the
  fix. Checks run: `asyncJVM/test`, `asyncJS/test`, `streamsJVM/test`, `scaladoc-check/test` on
  Scala 3.9.0, `asyncJVM/test` on 3.10.0. JMH benchmarks not run.
  CI on the fix commit `96e52dee`: `testJVM (17, JVM, 3.10.x)` (40 min) and `testJS (17, JS, 3.9.x)`
  (55 min) hit their time limits; all other checks green. The fix changes only JVM code (plus
  Scaladoc), so the JS hang cannot come from it: zio-blocks CI has flaky hangs. A fork author
  cannot rerun jobs (needs admin), and close/reopen of the PR did not start a new `CI` run.
  #2041 was merged (squash, `48b11db9`) on 2026-12-02. #2040 then conflicted with `main` in the
  `Completer` Scaladoc; fixed by merging `main` into the branch (no force-push), so the PR diff
  shows only #2040's changes. An empty commit re-triggers CI on a fork PR, but not during a
  GitHub Actions outage (githubstatus.com showed `major_outage`; no runs were created).
  `testJS (17, JS, 3.9.x)` then timed out on `d502dc8f` too (logs of timed-out jobs are not
  kept: `BlobNotFound`), but `asyncJS/test` + `streamsJS/test` on 3.9.0 passed locally in 4 min,
  and a second empty commit (`144f5342`) made all CI checks green. So the timeouts were flaky.
  On 0.0.56 user code must not complete a `Completer` while it holds a lock or breaks an
  invariant on a commonPool worker.
- **Release 0.0.57 contains #2040 and #2041** (`git tag --contains 5f5ce814` → `v0.0.57`). The
  project moved to it on 2026-12-05 and dropped the `later` pool hop: a wake inside a driver is now
  scheduled by zio-blocks itself. Chain of 1000 enclaves (fast mode, 1 ms timer, 5 ms timeout,
  temporary munit test, same machine): 75 s on 0.0.56 with the hop, 71 s on 0.0.57 without it.
  `CrossRuntimeSuite` (91) and `ZioContractSuite` (7) green in 3 of 3 runs. A release was chosen
  over a snapshot: a snapshot needs an extra repository and is not reproducible.
- **Snapshots**: every push to `main` publishes `0.0.<next>+<n>-<sha>-SNAPSHOT` (sbt-ci-release,
  CI jobs "release (Scala 3.9/3.10 snapshots)") to
  `https://central.sonatype.com/repository/maven-snapshots/` (list:
  `dev/zio/zio-blocks-next-async_3/maven-metadata.xml`). Use one only when a needed fix is not
  yet in a release. Gotcha (2026-12-10): that list can be stale. It did not show
  `0.0.58+6-82201d4f` for `async` although the CI log said "published"; Mill resolved it anyway.
  Check the CI job log ("published zio-blocks-next-async_3 ...") instead.
- **Follow-up PR [zio/zio-blocks#2057](https://github.com/zio/zio-blocks/pull/2057)** (opened
  2026-12-04, from the #2041 review; approved and merged 2026-12-16, in the `+20` snapshot). Gotcha: a `NonFatal` catch at the waker is not enough if an
  outer `catch Throwable` wraps the call. JVM `driveUntilWait` called `publish` → `wakeAll` inside
  its catch-all; the run was already settled, so the catch's `publish(Failure(...))` lost its CAS
  and the fatal error vanished. Fix: `publish` returns whether it won; `wakeAll` runs after the
  `try`. Test: start the run on a commonPool worker (it drives inline and suspends on a
  `Completer`), register a waker that throws `StackOverflowError`, complete the `Completer` on a
  commonPool worker (the wake drives inline there), expect `succeed` to rethrow. The JS runner
  `complete` also changed from `Throwable` to `NonFatal`. Checks: `asyncJVM/test` (1068),
  `asyncJS/test` (895), `scaladoc-check/test` (53) on Scala 3.9.0.
- `zio-blocks-async_3` (no `next-`) 0.0.56 is built on Scala 3.3.8 (LTS) and has the same
  `Completer`/`start` API and the same bug; the issue repro uses it, because Scastie's Scala-CLI
  runner timed out on Scala 3.10.1 (see [Share a Scala Reproducer](../skills/share-scala-repro.md)).
- Repro (scala-cli, `//> using dep dev.zio::zio-blocks-next-async:0.0.56`, `-experimental`):
  start `c.peek.map(f).start`, wait 200 ms, then on the common pool
  `lock.synchronized { c.succeed(1) }`: `f` runs on that worker with the lock held. Chain: `n`
  completers, run i is `cs(i).peek.map(v => cs(i + 1).succeed(v + 1)).start`; complete `cs(0)` on
  the pool; `n = 500` hangs.
- **`ensuring` builds its finalizer at once** (not a zio-blocks bug; corrected 2026-12-05):
  `r.join.ensuring(Async.attempt(r.cancel()))` never completed because `Async.attempt` is eager:
  it ran `r.cancel()` while building the value, before `r` settled, so `r` never settled. The
  `ensuring` Scaladoc says so ("`finalizer` is a value, not a function"). Experiment (scala-cli,
  0.0.57): the hang happens only when `r` is pending at that moment;
  `r.flatMap(_ => Async.attempt(r.cancel()))` completes. Put cleanup that must wait in `flatMap`,
  `tap` or `foldCause`. A finished run needs no cancel; only the `Resource` release cancels.
- The `-Wconf` suppressions in `build.mill` for `runtime-zio` were needed on 0.0.57:
  without them `runtime-zio.compile` fails under `-Werror` (4 warnings). Causes (2026-12-05):
  - `Catching Throwable`: a lint **new in Scala 3.10.1** (3.9.0 and 3.10.0: none). The inline
    `Async.attempt`, `catchAll`, `mapError`, `foldCause` contain `case t: Throwable =>`, which is
    type-checked in the caller. `case t =>` catches the same and does not warn. Issue
    [zio/zio-blocks#2064](https://github.com/zio/zio-blocks/issues/2064), PR
    [zio/zio-blocks#2065](https://github.com/zio/zio-blocks/pull/2065) (merged 2026-12-09, after
    0.0.58; `-Wconf` removed here 2026-12-10 on the snapshot). Semantics unchanged: the
    scrutinee of `catch` is `Throwable`, so `case t =>` still catches fatal errors, as the
    `attempt` Scaladoc says. The reviewer checked that a library-side `@nowarn` does not suppress
    the warning at the call site, and noted that `case t =>` also matches `null` (JS `throw null`
    only). Checked with
    `publishLocal` (`set ThisBuild / version := "..."` in the same sbt session for `combinators`
    and `async`, else sbt-dynver gives each a different timestamped version): 4 warnings → 0.
  - `unused explicit parameter`: from dotty-cps-async's `cps.async` context lambda
    (`evidence$5`), not zio-blocks; plain `async[Future] { await(x) + 1 }` warns too. Fixed on
    dotty-cps-async `main` ([#143](https://github.com/dotty-cps-async/dotty-cps-async/issues/143),
    PR #146, 2026-11-11; #143 closed), not in any tag (1.4.0, next-1.1.2) as of 2026-12-05;
    release requested in a comment on #143.
    Status 2026-12-15: 1.4.1 (Maven Central 2026-12-12) contains #146 but crashes the compiler on
    `runtime-zio` (`Runtime.scala`, `ready().await` in `Async.async`): `assertion failed:
    unresolved symbols: value InferAsyncArg_this ... when pickling`, a 1.4.1 regression (DCA #244).
    1.4.2 (GitHub release 2026-12-13) fixes it. On purpose it is not on Maven Central yet
    (monthly publishing limit, release notes): it is in https://dotty-cps-async.github.io/maven-repo/
    first. Checked 2026-12-15: 1.4.2 from that repository (pinned in `runtime-zio`, repository
    added to `Common.repositories`) compiles clean without the `-Wconf`, and `features-zio.test` +
    `crosscheck.test` pass; pin reverted (not committed). Reported on DCA
    [#250](https://github.com/dotty-cps-async/dotty-cps-async/pull/250#issuecomment-7718122622). zio-blocks
    Steward PR [#2092](https://github.com/zio/zio-blocks/pull/2092) (1.4.1) fails all test jobs.
    Later on 2026-12-15: the maintainer replied on #250 that Maven Central support allows the
    upload, and 1.4.2 is on Maven Central (`maven-metadata.xml` latest = 1.4.2). `runtime-zio` now
    pins 1.4.2 from Central (no extra repository) and the `-Wconf` is removed: `__.compile`,
    `__.checkFormat` and `__.test` pass. Do not pin 1.4.1.
    Status 2026-12-19: zio-blocks uses 1.4.2 since #2095; snapshot `0.0.58+20-8bbf3635` brings
    it, so the `runtime-zio` pin is removed (see Build).
- `Resource.use(f)` needs `Unscoped[B]` for the result. Instances exist for primitives and
  collections of `Unscoped`; a case class with `Any` fields needs an explicit
  `given Unscoped[RunResult]` (at package level, so `import reactors.zio.given` works).
- `new Completer[A]`, not `Completer[A]()` (a class without a universal apply).
- **`.start` independent runs before `Async.collectAll`** (seen 2026-12-06, 0.0.57): three federates,
  each `completer.peek.flatMap(launch)`; all completers were completed, but only the first
  continuation ran and the run hung. Observed: an un-started `Async` after its first wait went on
  only while awaited, and `collectAll` awaited the first one, which needed the others. Fix:
  `runFederate(...).start` for each (see [Federation Implementation](../project/federation-implementation.md)).

## Scope and streams

- `Resource.acquireRelease(acquire)(release)` is lazy; `resource.use(f)` opens a child of
  `Scope.global` and runs finalizers after `f`.
- `Stream[E, A].foreachAsync(f: A => Async[Unit]): Async[Either[E, Unit]]` feeds values
  (`Running.feed`).

## See Also

- [Runtime Implementation](../project/runtime-implementation.md)
- [Federation Implementation](../project/federation-implementation.md)
- [JVM Reactor Landscape](jvm-reactor-landscape.md)
- [Cats Effect TestControl](cats-effect-testcontrol.md)
- [Scala Project Setup](project-setup.md)
