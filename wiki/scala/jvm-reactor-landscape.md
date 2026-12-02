# JVM Reactor Landscape

> Sources: GitHub search (first-hand), 2026-12-02; Typelevel cats-effect docs and TestContext, Unknown; ZIO TestClock scaladoc, Unknown; Akka testkit (ManualTime, BehaviorTestKit), Unknown; fs2 guide, Unknown; Project Reactor README, Unknown; Prokopec & Odersky, 2015-10-25
> Raw: [GitHub search for JVM LF ports](../../raw/scala/2026-12-02-github-search-jvm-lf-ports.md); [cats-effect Test Runtime](../../raw/scala/cats-effect-test-runtime-docs.md); [cats-effect TestContext](../../raw/scala/cats-effect-testcontext-source.md); [ZIO TestClock](../../raw/scala/zio-testclock-scaladoc.md); [Akka ManualTime and BehaviorTestKit](../../raw/scala/akka-manualtime-behaviortestkit.md); [fs2 concurrency](../../raw/scala/fs2-guide-concurrency-excerpt.md); [Project Reactor](../../raw/scala/project-reactor-core-readme.md); [Reactors.IO paper](../../raw/concurrency/2015-10-25-prokopec-odersky-reactors-channels-event-streams.md)

## Overview

Update 2026-12-02: this project now has a Scala 3 runtime and a `target Scala` for LF files
([Runtime Implementation](../project/runtime-implementation.md), [LF Tools](../project/lf-tools.md)).
The statements below describe the landscape outside this project.

There is **no maintained LF reactor runtime on the JVM** and **no LF target for Java, Kotlin or
Scala** (checked 2026-12-02). The only find is a 2021 toy (`AntoineSebert/reactor-java`, 0 stars,
abandoned). The LF compiler `lfc` itself runs on the JVM (Java + Kotlin), with targets C, CCpp,
Cpp, Python, Rust, TypeScript and uC. The JVM concurrency libraries (Akka/Pekko, cats-effect,
fs2, ZIO, Project Reactor, Reactors.IO) are all **nondeterministic by design** at the
inter-component level. Their **test kits** give virtual time and, in cats-effect, seeded
reproducible interleavings. A Scala 3 LF runtime would be new work. It can reuse an effect system
for threads and physical time, and its test kit for virtual time.

## Existing JVM Ports of LF Reactors

| Candidate | Status |
|-----------|--------|
| LF Java/Kotlin/Scala target | Does not exist. `Target.java` enum: C, CCpp, Cpp, TS, Python, Rust, uC (the handbook also documents Polyglot, a meta-target, see [Lingua Franca](../reactors/lingua-franca.md)). No issue proposes a JVM target. |
| `lf-lang` org JVM runtime | Does not exist. Runtimes: reactor-c, reactor-cpp, reactor-rs, reactor-ts, reactor-uc. Also `reactor-model` (Lean formalization). |
| `AntoineSebert/reactor-java` | Toy Java runtime + parser of `.lf` files with `target Java`. Created 2021-04-25, last push 2021-06-03, 0 stars. Classes for Reactor, Reaction, Port, Action, Timer, Deadline, Scheduler. Not usable. |
| Code search `target Scala` / `target Kotlin` in `.lf` | 0 hits. |

Implication: a Scala target could be added to `lfc` as a new code generator (Kotlin, like
`CppGenerator.kt`, `RustGenerator.kt`, `TSGenerator.kt`). See
[design options](../project/scala-design-options.md), option D.

Ptolemy II is a Java framework with a deterministic discrete-event (DE) domain; it is the
ancestor of many LF ideas ([Ptolemy II book](../../raw/determinism/ptolemaeus-ptolemy-ii-book-determinate-mocs-2014.md);
[models of computation](../concurrency/models-of-computation.md)).

DPJ (Deterministic Parallel Java) is a deterministic-by-default Java research extension (effect
annotations on regions), not a reactor runtime. See
[Deterministic Parallel Programming](../concurrency/deterministic-parallel-programming.md).

## JVM Concurrency Libraries vs Reactors

| Library | Unit of concurrency | Time | Determinism | Use for an LF runtime |
|---------|--------------------|------|-------------|------------------------|
| Akka / Apache Pekko Typed | Actor with one mailbox; `Behavior[T]` | Scheduler (wall clock) | Nondeterministic message interleaving | Reference for comparison (Savina benchmarks); not a base |
| Reactors.IO (Prokopec) | Reactor with many typed channels + event streams | None | Nondeterministic between reactors | Name clash only; see [Reactors.IO](../concurrency/reactors-io-prokopec.md) |
| Project Reactor (Spring) | `Flux`/`Mono` Reactive Streams pipelines | Schedulers, wall clock | Not a goal | Name clash only |
| cats-effect 3 | Fiber (`IO`, or `F[_]` with type classes) | `Clock`, `Temporal` (`sleep`) | Production: work-stealing, nondeterministic. `TestControl`: seeded | Good base for worker fibers, physical time, physical actions, I/O |
| fs2 | Pull-based `Stream[F, O]` | Via `Temporal[F]` (`awakeEvery`, ...) | `merge`/`either`/`parJoin` interleave nondeterministically | Physical-action sources and sinks at the boundary |
| ZIO 2 | Fiber (`ZIO[R, E, A]`) | `Clock` service | Production nondeterministic. `TestClock`: manual time | Alternative effect base |
| Gears (`lampepfl/gears`) | Direct-style `Async` capability | — | — | "A strawman for a low-level async library in Scala 3"; uses capture checking |

Key point: none of these orders events across components by a logical timestamp. In an
LF runtime, the effect system is a *substrate* (threads, timers, I/O), and the reactor scheduler
on top must enforce tag order and the precedence graph.

## Determinism Test Tooling

| Tool | Time control | Interleaving control | Notes |
|------|-------------|---------------------|-------|
| cats-effect `TestControl` | Virtual; `tick`, `advance`, `nextInterval`, `tickAll` | Single thread; **seeded random** choice among ready tasks; replay by seed | Detects non-termination. See [TestControl](cats-effect-testcontrol.md). |
| ZIO `TestClock` | Virtual; starts at the epoch (UTC); `adjust`, `setTime`, `save` | Normal ZIO runtime | Effects due at or before the new time "will automatically be run in order". Fork the fiber under test, then adjust. Warns if a test sleeps without adjusting within 5 real seconds. |
| Akka `ManualTime` | `timePasses(d)` runs all due scheduled jobs on the calling thread | Normal dispatchers | Needs `ManualTime.config` (`ExplicitlyTriggeredScheduler`). |
| Akka `BehaviorTestKit` | No scheduler support | Synchronous, "deterministic" unit testing of one `Behavior` | No supervision, no futures, interactions with other actors must be stubbed. |
| Project Reactor `reactor-test` | Virtual time (from memory: `StepVerifier.withVirtualTime`) | — | Not studied. |

For whole-system reproducibility (network, disk, failures) see
[deterministic simulation testing](../concurrency/deterministic-simulation-testing.md). No
FoundationDB-style DST framework exists on the JVM (search 2026-12-02).

## fs2 Time Semantics (short)

- An fs2 `Stream` has no global time. Time-based combinators call `Temporal[F]`, so they run in
  virtual time under `TestControl`.
- `merge` runs two streams concurrently; output order depends on timing. `either` is `merge` with
  `Either`. `concurrently` runs a background stream. `mergeHaltL/R/Both` choose when to stop.
- So fs2 is a good fit for the *boundary* of a reactor program (sources of physical actions,
  sinks of outputs), not for the deterministic core.

## See Also

- [Runtime Implementation](../project/runtime-implementation.md): this project's JVM runtime (2026-12-02)
- [Scala design options](../project/scala-design-options.md)
- [Scala 3 features for a reactor DSL](scala3-features-for-reactor-dsl.md)
- [Cats Effect TestControl](cats-effect-testcontrol.md)
- [ZIO Blocks](zio-blocks.md): effect-system-free building blocks; the second runtime uses them
- [Reactor runtimes](../scheduling/reactor-runtimes.md)
- [LF performance](../scheduling/lf-performance.md)
- [Lingua Franca](../reactors/lingua-franca.md)
