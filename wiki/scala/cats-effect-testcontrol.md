# Cats Effect TestControl

> Sources: Typelevel, cats-effect docs "Test Runtime", Unknown; Typelevel, cats-effect TestContext.scala, Unknown
> Raw: [Test Runtime docs](../../raw/scala/cats-effect-test-runtime-docs.md); [TestContext source](../../raw/scala/cats-effect-testcontext-source.md)

## Overview

`cats.effect.testkit.TestControl` is a mock `IO` runtime. It runs all fibers on **one thread**,
with **virtual time** that moves only when the test says so. It is **not** a deterministic
scheduler in the LF sense: at each yield point it picks a pending task **pseudo-randomly**, from a
seeded PRNG. With the same seed, a run is reproducible. It is a good tool to test a Scala reactor
runtime's *physical-time* behavior (timers, deadlines, physical actions) fast and repeatably.
It does not give logical time; the reactor runtime must add that.

## Setup

- Dependency: `"org.typelevel" %% "cats-effect-testkit" % "3.7.1" % Test` (latest release
  v3.7.1, 2026-08-23).
- Test integration: munit-cats-effect (`.assertEquals` on `IO`).

## API

| Call | Meaning |
|------|---------|
| `TestControl.executeEmbed(io, config, seed)` | Run `io` to completion in virtual time; return result as `IO[A]`. Raises `NonTerminationException` if the program can never finish (for example `IO.never`), `CancellationException` if canceled. |
| `TestControl.execute(io)` | Returns `IO[TestControl[A]]`, a handle to step the program. |
| `control.tick` | Run all ready work **without** advancing time. Stop when all fibers sleep or finish. |
| `control.nextInterval` | Time until the earliest sleeping fiber wakes. |
| `control.advance(d)` | Move the virtual clock by `d`. Runs nothing. |
| `control.advanceAndTick(d)` | `advance(d)` then `tick`. |
| `control.tickAll` | Loop: `tick`, then `advance(nextInterval)`, until done. |
| `control.results` | `Option[Outcome[Id, Throwable, A]]`; `None` while running. |
| `control.isDeadlocked` | All fibers wait and no timer is pending. |

`executeEmbed` = `execute` + `tickAll` + embed the outcome.

## How It Schedules (from the source)

`TestContext` is the `ExecutionContext` + scheduler behind `TestControl`.

- It keeps tasks in a sorted set. The order is `(runsAt, id + rnd)`. `rnd` is a random `Long`
  drawn from `new Random(seed)` at submission. So tasks due at the same virtual instant run in a
  seed-dependent random order.
- `tickOne()` runs one task. `tick()` runs until no task is due now.
- The seed is a Base64-encoded `Long`. `TestContext.apply(seed)` replays a run. `TestControl`
  takes `seed: Option[String]`.
- The docs say it plainly: it "randomly selects between all pending fibers at each yield point",
  so it can find sequencing bugs. It "may *mask*" true parallel races because only one thread runs.

## Gotchas

- `IO.cede.foreverM` (a fiber that yields forever) makes `tickAll` loop forever. It never counts
  as deadlocked, because time cannot advance while work is ready.
- Advancing time **before** a fiber reaches `IO.sleep` does not wake that fiber. For
  `IO.sleep(1.second) >> IO.realTime`, a first `advanceAndTick(1.second)` leaves `results` at
  `None`: the sleep starts after the advance. Fix: `tick`, then `advance(1.second)`, then `tick`.
- Inside `TestControl`, `realTime` and `monotonic` are identical and start at `0.nanos`.
- Blocking calls (`IO.blocking`, `Thread.sleep`) use real threads/time; they break the model.
- Default to testing with the production runtime. Use `TestControl` for time-dependent logic.

## Relevance for a Scala Reactor Runtime

- A cats-effect based reactor runtime (see [design options](../project/scala-design-options.md))
  that reads physical time only through `Clock[F]`/`Temporal[F]` gets virtual physical time in
  tests for free. Then a test can check deadline misses and physical-action tags exactly.
- LF determinism must not depend on the seed. Conjecture: a good property test is "run the same
  reactor program under many `TestControl` seeds; the trace of (tag, reaction, outputs) must be
  identical". Any seed-dependent difference is a determinism bug in the runtime. This is a
  cheap form of [deterministic simulation testing](../concurrency/deterministic-simulation-testing.md).
  This is road 2 (deterministic execution) in
  [Determinate vs Deterministic](../determinism/determinate-vs-deterministic.md); to test
  determinacy, compare tagged port values.
- Parallel reaction execution (same level of the precedence graph) on several fibers is still
  checked only for interleavings on one thread. True memory-model races need a real multithreaded
  run (or a tool like JCStress; not studied here).

## See Also

- [Scala Implementation Gotchas](implementation-gotchas.md)
- [JVM reactor landscape](jvm-reactor-landscape.md)
- [Deterministic simulation testing](../concurrency/deterministic-simulation-testing.md)
- [Logical time](../determinism/logical-time.md)
- [Scala design options](../project/scala-design-options.md)
- [Determinate vs Deterministic](../determinism/determinate-vs-deterministic.md)
- [Deterministic Parallel Programming](../concurrency/deterministic-parallel-programming.md)
