# Deterministic Simulation Testing

> Sources: Apple, FoundationDB "Simulation and Testing", Unknown; TigerBeetle, "Deterministic Simulation Testing" (VOPR), Unknown; Antithesis, "How Antithesis works", Unknown; madsim-rs, MadSim README, Unknown; tokio-rs, Turmoil README, Unknown; Typelevel, cats-effect TestContext, Unknown
> Raw: [FoundationDB](../../raw/concurrency/foundationdb-simulation-testing.md); [TigerBeetle VOPR](../../raw/concurrency/tigerbeetle-vopr.md); [Antithesis](../../raw/concurrency/antithesis-how-it-works.md); [MadSim](../../raw/concurrency/madsim-readme.md); [Turmoil](../../raw/concurrency/turmoil-readme.md); [cats-effect TestContext](../../raw/scala/cats-effect-testcontext-source.md)

## Overview

Deterministic simulation testing (DST) runs a whole distributed system inside **one process,
usually one thread**, with **all sources of nondeterminism replaced by a seeded simulator**:
clock, network, disk, scheduler, random numbers. A seed then fully defines a run. A failing seed
replays the bug exactly. Simulated time runs faster than real time. DST is a **testing**
technique: it makes an inherently nondeterministic system *reproducible* under test. The reactor
model is a **programming model** that makes the system's *semantics* deterministic. They are
complementary: a reactor runtime still needs DST to test its own nondeterministic parts
(physical time, network, federation, failures).

## The Recipe (common to all systems below)

1. Route every nondeterministic input through an interface: time, sockets, files, threads, RNG.
2. In test mode, implement the interface with a simulator driven by one PRNG seed.
3. Run the system single-threaded, as a discrete-event simulation: a queue of future events
   ordered by simulated time; jump the clock to the next event.
4. Inject faults from the seed: drop, delay, reorder, duplicate packets; partitions; crashes and
   restarts; disk corruption, full disk, torn writes.
5. Check invariants with assertions and global checkers. On failure, print the seed (and the
   commit). Replay = same seed + same code.

## Systems

| System | Language | Scope | Notes |
|--------|----------|-------|-------|
| FoundationDB Simulation | C++ (Flow actors/coroutines) | Whole cluster in one single-threaded process | Flow has a production mode and a deterministic simulation mode. Tens of thousands of simulations per night; estimate ~1 trillion CPU-hours total. Simulates machines, drives, network, datacenters. "Swizzle-clogging": clog a random subset of nodes' connections one by one, then unclog in random order. Docs: "about a 10-1 factor of real-to-simulated time" (direction of the ratio is not explicit). |
| TigerBeetle VOPR | Zig | Cluster (consensus, recovery) | Deterministic given seed + Git commit. Stubs clock, network, disk. Faults: drop/reorder packets, partitions, corrupt reads/writes. Assertions stay on in production. Checkers: caught-up replicas have byte-identical data files. "One minute of VOPR time is equivalent to days of real-world testing." |
| Antithesis | Any (deterministic hypervisor) | Whole VM: system, dependencies, workload, checkers | "The Antithesis environment is fully deterministic." Explores a tree of branching timelines ("multiverse") with fault injection and guided input randomization. Needs no code change. |
| MadSim | Rust | Drop-in replacements for tokio, tonic, etcd-client, rdkafka, aws-sdk-s3 | Patches crates such as `getrandom` and `quanta` to remove hidden nondeterminism. Inspired by FoundationDB and sled. Used by RisingWave. |
| Turmoil | Rust | Many hosts in one thread; simulated net (`turmoil-net`), fs (`turmoil-fs`), io_uring | Faults: latency, drops, partitions, crashes, torn writes; manual control or seeded RNG. |
| cats-effect `TestControl` | Scala | One `IO` program | Seeded random choice among ready fibers + virtual time. No network/disk simulation. See [TestControl](../scala/cats-effect-testcontrol.md). |

No FoundationDB-style DST framework for the JVM was found (a web search on 2026-12-02 returned
only cats-effect testkit and test-framework integrations). This is a gap.

## DST vs Reactor Determinism

| Question | DST | LF reactors |
|----------|-----|-------------|
| What is deterministic? | A *test run*, given a seed | The *program semantics*, for given inputs and tags |
| In production? | No: the real scheduler and network are nondeterministic | Yes: same tagged inputs give same outputs on any thread count |
| Where does nondeterminism remain? | Everywhere outside the simulator | At the boundary: physical actions (assignment of tags to external events), physical time, network delays in federations |
| Cost | Must abstract all I/O; big engineering effort | Must express the program as reactors with declared dependencies |

Insight (conjecture): a reactor runtime *is* a discrete-event simulator whose event queue is
ordered by tag. A DST harness for a Scala reactor runtime can therefore be thin:

- Replace physical time with a virtual clock (for example cats-effect `TestControl`, or the
  runtime's own clock interface).
- Replace the sources of physical actions with seeded generators.
- In federated mode, simulate the network between federates (delays, drops, partitions) with a
  seeded model, and check that the outputs stay the same when the safe-to-advance (STA) bounds
  are respected, and that violations are detected.
- Property to check: the trace of `(tag, reaction, outputs)` is identical across seeds of the
  *scheduler* (thread interleaving), and changes only with seeds of the *environment*.

## See Also

- [Deterministic concurrency](../determinism/deterministic-concurrency.md)
- [Deterministic parallel programming](deterministic-parallel-programming.md) (DST belongs to the deterministic-execution camp, like Kendo/CoreDet/dthreads)
- [Determinate vs deterministic](../determinism/determinate-vs-deterministic.md)
- [Logical time](../determinism/logical-time.md)
- [Federated execution](../scheduling/federated-execution.md)
- [Cats Effect TestControl](../scala/cats-effect-testcontrol.md)
- [JVM reactor landscape](../scala/jvm-reactor-landscape.md)
