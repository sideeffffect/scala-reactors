# LF Performance (Savina vs Akka and CAF)

> Sources: Menard et al., 2023-10-26 (ACM TACO; arXiv 2023-01-06); Lin et al., 2024-06-10; lf-lang/benchmarks-lingua-franca (2026-11-12)
> Raw: [Menard et al. TACO](../../raw/runtimes/2023-10-26-menard-taco-high-performance-deterministic-concurrency.md); [Menard et al. arXiv](../../raw/runtimes/2023-01-06-menard-high-performance-deterministic-concurrency.md); [PretVM](../../raw/runtimes/2024-06-10-lin-pretvm.md)

## Overview

The main performance study of LF is Menard et al., "High-Performance Deterministic
Concurrency using Lingua Franca" (ACM TACO 20(4), 2023, doi:10.1145/3617687). It ports 22 of
30 Savina actor benchmarks to the LF C++ target (reactor-cpp) and compares with Akka and CAF.
Result: at 20 threads, LF is 1.85x faster than Akka and 1.42x faster than CAF (geometric mean
of per-benchmark speedups; the abstract says 1.86x; the body and conclusion say 1.85x; the paper disagrees with itself). Determinism does not cost performance
here. The biggest wins are in benchmarks that need synchronization; the losses are in pure
message-passing micro benchmarks.

## Setup

- Hardware: Intel Core i9-10900K (10 cores, 20 hardware threads), 32 GiB DDR4-2933.
- Software: Ubuntu 22.04, Akka 2.6.17, CAF "17.6" (as written in the paper; the benchmark
  repository README builds CAF 0.16.5, so the exact CAF version is unclear).
- Method: Savina methodology, initialization and cleanup excluded. 32 iterations per
  measurement; the first 2 are warm-up (caches, JVM) and dropped. Mean and 99% confidence
  intervals. Thread counts 1, 2, 4, 8, 12, 16, 20.
- Akka and CAF code: original Savina implementations; CAF versions from
  github.com/woelke/savina.
- LF code: github.com/lf-lang/benchmarks-lingua-franca (`Cpp/Savina`; there are also `C`,
  `Rust` and `TS` ports). Runner: Python + hydra (`run_benchmark.py benchmark=...
  target=lf-cpp|lf-c|lf-rust|lf-ts|akka|caf threads=N iterations=N`).

## Excluded benchmarks

- Need dynamic actor creation (LF had no mutations): Fork Join (actor creation), Fibonacci,
  Quicksort, Bitonic Sort, Sieve of Eratosthenes, Unbalanced Cobwebbed Tree, Online Facility
  Location, Successive Over-Relaxation.
- A*-Search: severe race condition, wildly varying times.
- Logistic Map Series: violates actor semantics; CAF must block and is 100x slower.

## Benchmark characteristics (TACO Table 1)

| ID | Benchmark | Reactors | Reactions | Tags | Reactions run | Time per reaction [ns] |
|----|-----------|---------:|----------:|-----:|--------------:|----------------------:|
| 1 | Ping Pong | 4 | 8 | 1,000,004 | 3,000,005 | 74 |
| 2 | Thread Ring | 103 | 109 | 1,004 | 101,008 | 71 |
| 3 | Counting Actor | 4 | 11 | 1,000,005 | 2,000,010 | 77 |
| 4 | Fork Join (throughput) | 63 | 67 | 10,004 | 610,006 | 26 |
| 7 | Chameneos | 103 | 208 | 4,005 | 408,209 | 169 |
| 8 | Big | 123 | 487 | 20,004 | 6,472,034 | 221 |
| 9 | Concurrent Dictionary | 24 | 30 | 10,004 | 220,028 | 217 |
| 10 | Concurrent Sorted Linked List | 24 | 31 | 8,005 | 176,029 | 43,323 |
| 12 | Dining Philosophers | 23 | 71 | 20,004 | 460,019 | 123 |
| 13 | Sleeping Barber | 2,005 | 8,017 | 4,004 | 18,008 | 1,265 |
| 14 | Cigarette Smokers | 203 | 208 | 1,005 | 2,007 | 2,692 |
| 16 | Bank Transaction | 1,003 | 3,007 | 79 | 78,905 | 464 |
| 11 | Producer Consumer (bounded) | 83 | 209 | 1,005 | 122,128 | 12,325 |
| 17 | All-Pairs Shortest Path | 45 | 115 | 304 | 21,643 | 45,270 |
| 19 | N Queens First K Solutions | 23 | 30 | 256 | 5,472 | 46,150 |
| 20 | Recursive Matrix Multiplication | 23 | 50 | 37 | 651 | 1,268,569 |
| 22 | Radix Sort | 64 | 248 | 899,962 | 7,000,100 | 86 |
| 23 | Filter Bank | 54 | 141 | 34,821 | 1,073,278 | 2,075 |
| 28 | Trapezoidal Approximation | 103 | 108 | 5 | 108 | 6,050,557 |

The raw table also has columns for actions, ports, connections, set ports and scheduled actions.
Key reading: the runtime overhead per reaction is about 70–80 ns in Ping Pong, Thread Ring and
Counting Actor (74, 71, 77 ns, including the trivial body); other micro benchmarks range from 26
to 221 ns. Bank Transaction has 2,004,004 ports because
of fully connected multiports; only sparse iteration makes it fast.

## Results by group (20 threads unless stated)

- Micro (Ping Pong, Thread Ring, Counting Actor, Fork Join, Chameneos, Big): comparable
  overall. Ping Pong and Thread Ring: LF much faster than Akka, slower than CAF. Counting Actor
  and Big: Akka best, LF slightly behind CAF. Fork Join and Chameneos: LF best, especially with
  many threads.
- Concurrency (Concurrent Dictionary to Bank Transaction): LF significantly faster than both,
  especially with many threads. Reason: actor versions need explicit synchronization
  (acknowledgement messages or blocking), while in LF logically simultaneous requests are
  handled in one reaction at one tag.
- Parallelism: on par and scaling well, except Radix Sort and Filter Bank, where the level
  scheduler runs some reactions later than necessary (level-based barrier).
- Cross-check of fairness: CAF vs Akka at 20 threads is only 1.09x (CAF loses 9 of 16); at 1
  thread Akka beats CAF in 10 benchmarks (1.33x). The authors read this as evidence that the
  Scala/JVM workloads are comparable to C++. Pi Precision is an outlier due to slow big-number
  arithmetic on the JVM.
- Runtime optimizations (TACO Fig. 15): 2.18x geometric mean over an older runtime at 20
  threads. Big and Bank Transaction gain most (sparse multiports); concurrency benchmarks gain
  from less contention; Ping Pong and Counting Actor get slower (parallel-friendly design costs
  sequential programs).

## Limits of the study

- Only the C++ target. The C target had only "preliminary performance indications" before.
- Per-benchmark numbers are only in plots (TACO Fig. 14); text gives group trends and the means.
- Different languages (C++ vs Scala/JVM) confound the Akka comparison.
- No later Savina-vs-actor study was found (search 2026-12-02). The benchmark repository is
  still maintained (HEAD 2026-11-12) but stores no result files.

## Timing accuracy (PretVM, 2024)

A different metric: lag = physical start time − logical tag. On a Raspberry Pi 4 (8
benchmarks: Philosophers, LongShort, CoopSchedule, Counting, ThreadRing, ADASModel, PingPong,
Throughput), the static LOAD BALANCED schedule had lower average and maximum lag than the
dynamic reactor-c scheduler on all benchmarks. The biggest gain was LongShort, where the dynamic
scheduler's per-tag barrier delays short reactions behind a long one. See
[LF Schedulers](lf-schedulers.md#static-scheduling-pretvm).

## Implications for a Scala runtime (own notes)

- Target overhead: reactor-cpp shows about 75 ns per reaction including scheduling. A JVM
  runtime should measure itself against this with the same Savina ports.
- Akka (Scala) is the natural JVM baseline; the Savina Akka code exists already.
- The concurrency-group results suggest the main selling point: synchronization patterns get
  simpler and faster, not only deterministic.

## See Also

- [LF Schedulers](lf-schedulers.md)
- [reactor-cpp Runtime](reactor-cpp-runtime.md)
- [Reactor Runtimes Overview](reactor-runtimes.md)
- [Reactor Model](../reactors/reactor-model.md)
- [Reactors as a Deterministic Coordination Layer](../reactors/deterministic-coordination-layer.md)
