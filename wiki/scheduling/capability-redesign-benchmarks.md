# Capability Redesign Benchmarks (Phase 5, Before vs After)

> Sources: first-hand JMH runs, origin/main 3199e11 vs branch HEAD 878f617 (+ `QuadBench`), midpoints 74e2bcf and 1447c2a, 2026-12-20
> Raw: [Phase 5 JMH before/after](../../raw/scala/2026-12-20-phase5-jmh-before-after.md); [Engine separation checking (earlier typelevelVirtual runs)](../../raw/scala/2026-12-19-engine-separation-checking.md)

## Overview

> **Status 2026-12-29:** these numbers are for the deleted `reactors.cap` DSL. A new before/after run against `main`'s functional DSL is step 8 of [Functional DSL with a Capability Layer](../project/functional-capability-layer.md).

Phase 5 of the [capability redesign](../project/capability-redesign.md) measures performance
before and after. Owner decision: report only, no gate. Result:

- **Heavy bodies and the body runners: no change** (all within ±4 %, errors overlap).
- **Trivial reactions: up to ~16 % slower on zio-blocks** (`fan` +13 % and +16 % in two sets,
  0 of 6 pairs faster, about +55 to +60 ns per reaction). Typelevel trivial shapes: −2 % to +10 %, all
  inside the error bars.
- **Level parallelism inside one reactor: new, 3.0× (Typelevel) and 2.9× (zio) on 4 workers**
  (`QuadBench`). The old engine chained such reactions in priority order: 4 workers gave nothing.
- **The ~15 % `typelevelVirtual` slowdown (2026-12-19) is refuted**: `heavyW4` −4 %, `fanW4`
  −8 %; trivial shapes +4 % to +6 %, inside or at the edge of the error bars.

## Setup

Trees built with their own `./mill` from `git archive` (the branch checkout stays untouched):
B0 = origin/main (old DSL, Scala 3.10.1), A = branch HEAD (capability DSL, pinned nightly
3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY, level-parallel assembly). Library versions are equal.
JMH 1.37, `-f 2 -wi 3 -w 1 -i 5 -r 1` (the settings of the earlier alternated runs in
[Runtime Implementation](../project/runtime-implementation.md)), runs alternated, each started
at 1-minute load < 4. Machine: i7-11800H (8 cores, 16 threads), 125 GB, Linux 6.8, Temurin
21.0.13+9. Exact commands, full tables and load log: raw file.

## Before vs after (set 1: 3 runs each, ms/op, mean ± JMH error)

| benchmark | shape | before | after | delta % | after faster |
|---|---|---|---|---|---|
| typelevelReal | chain | 127.1 ± 17.9 | 132.3 ± 21.7 | +4.1 ± 13.0 | 0/3 |
| typelevelReal | chainW4 | 122.9 ± 20.0 | 135.3 ± 13.6 | +10.1 ± 12.2 | 0/3 |
| typelevelReal | fan | 74.8 ± 11.0 | 73.4 ± 8.2 | −1.9 ± 10.5 | 2/3 |
| typelevelReal | fanW4 | 83.3 ± 10.9 | 82.3 ± 14.6 | −1.2 ± 12.5 | 2/3 |
| typelevelReal | heavy | 37.3 ± 1.9 | 37.0 ± 1.7 | −0.7 ± 3.9 | 1/3 |
| typelevelReal | heavyW4 | 14.6 ± 1.1 | 14.7 ± 1.1 | +0.9 ± 6.1 | 1/3 |
| typelevelVirtual | chain | 158.1 ± 12.4 | 167.4 ± 10.1 | +5.9 ± 6.0 | 0/3 |
| typelevelVirtual | chainW4 | 167.1 ± 11.5 | 174.2 ± 21.5 | +4.2 ± 8.5 | 1/3 |
| typelevelVirtual | fan | 105.6 ± 17.2 | 110.4 ± 16.9 | +4.5 ± 13.5 | 1/3 |
| typelevelVirtual | fanW4 | 417.2 ± 65.6 | 383.3 ± 24.5 | −8.1 ± 9.0 | 1/3 |
| typelevelVirtual | heavy | 39.1 ± 2.2 | 39.0 ± 3.1 | −0.2 ± 5.5 | 1/3 |
| typelevelVirtual | heavyW4 | 20.3 ± 3.3 | 19.5 ± 3.1 | −4.1 ± 12.7 | 1/3 |
| zio | chain | 67.9 ± 15.4 | 75.1 ± 6.7 | +10.5 ± 15.6 | 1/3 |
| zio | chainW4 | 64.9 ± 7.2 | 79.4 ± 8.5 | +22.4 ± 10.9 | 0/3 |
| zio | fan | 46.7 ± 2.8 | 52.7 ± 3.0 | +13.0 ± 5.4 | 0/3 |
| zio | fanW4 | 60.8 ± 11.8 | 59.7 ± 3.2 | −1.9 ± 11.4 | 1/3 |
| zio | heavy | 36.8 ± 1.4 | 35.6 ± 1.1 | −3.0 ± 2.8 | 1/3 |
| zio | heavyW4 | 13.5 ± 0.8 | 13.6 ± 0.6 | +0.5 ± 4.1 | 1/3 |
| BodyBench (µs/op) | computeDelay | 1649.7 ± 298.2 | 1453.7 ± 117.0 | −11.9 ± 10.1 | 2/3 |
| BodyBench (µs/op) | computeBlocking | 3188.7 ± 813.8 | 2878.2 ± 203.3 | −9.7 ± 13.8 | 3/3 |
| BodyBench (µs/op) | ownThreadDelay | 1891.2 ± 346.7 | 1627.7 ± 110.3 | −13.9 ± 9.7 | 2/3 |

`BodyBench` code is equal in both trees and uses no reactor code: its "gain" is one noisy B0 run
(errors ±675 to ±2152); without it the three are within ±5 %. Read it as no change.

Set 2 (3 more rounds, lower load) repeats the trivial shapes: zio `fan` +16.0 ± 5.7 % (0/3),
zio `chain` +10.4 ± 14.6 % (0/3), zio `chainW4` +31.2 ± 17.9 % (0/3, one A run 104.6 ± 42.7),
typelevelReal `chain` +9.6 ± 11.1 % (0/3), `chainW4` −1.0 %, `fan` +1.5 %.

## New in after: level parallelism inside one reactor

`QuadBench` (`modules/bench/src/reactors/bench/QuadBench.scala`, reactor `Quad` in
`QuadReactor.scala`): one reactor, 4 reactions of ~20 µs on one timer, each with its own state
and output; 100 tags. B0 ran an old-DSL twin in the scratch tree. Set 2, ms/op:

| benchmark | shape | before | after | delta % |
|---|---|---|---|---|
| typelevelReal | quad (1 worker) | 15.5 ± 0.9 | 14.9 ± 0.4 | −4.0 ± 3.5 |
| typelevelReal | quadW4 | 15.2 ± 0.6 | 5.0 ± 1.0 | −66.9 ± 4.0 |
| zio | quad (1 worker) | 14.7 ± 1.2 | 14.0 ± 0.3 | −4.6 ± 4.8 |
| zio | quadW4 | 14.8 ± 1.0 | 4.8 ± 1.2 | −67.7 ± 5.0 |

Before, `quadW4` = `quad`: the priority edges put the 4 reactions on 4 levels. After, the
declared footprints are separate, so [Level-Parallel Assembly](level-parallel-footprints.md)
puts them on one level: 3.0× (Typelevel) and 2.9× (zio; 3.3× without one noisy run) on 4 workers. The ideal is 4×; a
level of 4 equal reactions pays one helper wake and one barrier per tag (as `heavyW4`).

## Attribution of the trivial-reaction cost

Two midpoints split the change: M1 = `74e2bcf` (safe `Ctx[E]` DSL, `LiveContext` per body,
engine under separation checking; still 3.10.1) and M2 = `1447c2a` (M1 on the nightly, phase 1
done). Set 2, mean ms/op of 3 runs:

| benchmark | shape | B0 | M1 | M2 | A |
|---|---|---|---|---|---|
| zio | fan | 41.7 | 46.1 | 45.3 | 48.4 |
| zio | chain | 61.7 | 62.9 | 63.9 | 68.1 |
| zio | chainW4 | 61.1 | 66.8 | 63.4 | 80.1 |
| typelevelReal | chain | 109.7 | 112.3 | 119.2 | 120.2 |
| typelevelReal | fan | 69.7 | 67.2 | 67.5 | 70.7 |

Per-run errors are ±2 to ±20 ms (raw file); only zio `fan` steps are clearly above noise.

## Causes (ranked)

1. **Per-reaction wrapper work in the DSL layer** (main cause, about +4 ms of +6.7 ms on zio
   `fan`; B0 → M1). B0 calls the body with the engine context. M1 wraps every body in a
   `LiveContext` (allocation, `try`/`finally`, a `@volatile` open-check on every access). A skips `LiveContext` for static
   reactions (`Engine.runBody`, `ctx.isStatic`), but the cap body allocates two `Live(rc)`
   views per run (`Decl.live`, `modules/core/src/reactors/cap/Builders.scala`) and each
   element access goes through `c.rc`. Hypothesis, not profiled: the remaining M2 → A step
   (+3 ms on zio `fan`) is these allocations plus engine changes of phases 2b–3.
2. **Removed run-time checks: no visible gain.** A skips the per-access `readPorts`/`writePorts`
   bit-set checks for static reactions (`Scheduler.Ctx.dyn`). They cost a few ns; the wrapper
   cost hides them.
3. **Level-parallel assembly: large gain where it applies** (`QuadBench` 3×), no effect on the
   old shapes (their reactions are in separate reactors, already one level in B0).
4. **Nightly compiler: no clear effect** (M1 → M2: zio `fan` −2 %, `chain` +2 %, `chainW4`
   −5 %; typelevelReal `chain` +6 % inside ±10–20 ms errors).

Why zio shows it and Typelevel does not: zio trivial runs are faster (42 vs 70 ms), so a fixed
~50 ns per reaction is a larger share; Typelevel's own noise (±10–20 ms) hides it.

## typelevelVirtual verdict

The 2026-12-19 note ("typelevelVirtual heavyW4 looked 0–15 % slower", base 3c0d2df vs engine
separation, load 5–6) is **refuted** for heavyW4 (−4.1 ± 12.7 %) and fanW4 (−8.1 ± 9.0 %). The
trivial single-worker shapes are +4 % to +6 % (chain 0/3 pairs faster, at the edge of the
error), the same per-reaction cost as cause 1. `typelevelVirtual` serves tests only.

## Caveats

- Shared desktop machine: load during runs 2.4–6.9 (median 3.6–4.6, includes the benchmark's
  own threads). Between the two sets, B0 zio `fan` moved 46.7 → 41.7 ms: compare only inside a
  set.
- Short JMH settings (5 × 1 s); errors on Typelevel trivial shapes are ±10–20 %.
- The causes in item 1 are from code reading and the midpoints, not from a profile.
- `ReactionBench` builds the reactor per op; A adds `Program.coreOf` (once per op, µs vs ms).

## See Also

- [Capability Redesign](../project/capability-redesign.md)
- [Level-Parallel Assembly](level-parallel-footprints.md)
- [Runtime Implementation](../project/runtime-implementation.md) (Benchmarks, earlier numbers)
- [Capability DSL](../scala/capability-dsl.md)
- [Engine Separation Checking](../scala/engine-separation-checking.md)
