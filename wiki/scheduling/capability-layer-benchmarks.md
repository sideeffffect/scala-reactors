# Capability Layer Benchmarks (PR #8 vs main)

> Sources: first-hand JMH runs, origin/main bb44d1c vs PR #8 head 84e7530, 2026-12-30
> Raw: [JMH: capability layer vs main](../../raw/scala/2026-12-30-capability-layer-jmh-vs-main.md); [JMH: review, before and after](../../raw/scala/2026-12-30-capability-review-jmh.md)

## Overview

Step 8 of [Functional DSL with a Capability Layer](../project/functional-capability-layer.md):
JMH before (main's functional DSL) and after (the typed builder, separation-checked kernel,
footprint-parallel engine). Owner rule: report only, no gate. Result:

- **Body runners (`BodyBench`) and Typelevel reactions: no change.** All within the error bars
  (−8 % to +8 %).
- **zio, trivial reactions: 5 % to 11 % slower.** About half comes from the nightly compiler
  alone (main on the nightly: `fan` +5.5 %), half from the PR (+5 % to +6 % against main on the
  nightly). Not profiled. Suspects: the per-reaction `Access`/footprint data and the `Rec.stray`
  check after each body.
- **zio, heavy bodies: no change.**
- **Footprint parallelism inside one reactor: 2.9× (Typelevel), 3.2× (zio) on 4 workers**
  (`QuadBench`, see [Level-Parallel Footprints](level-parallel-footprints.md)). Main has no
  such case: it orders all reactions of a reactor.

## zio trivial reactions (ms/op, 4 forks × 8 iterations)

| Shape | main (3.10.1) | main (nightly) | PR (nightly) | PR vs main | PR vs main on nightly |
|---|---|---|---|---|---|
| chain | 61.32 ± 3.88 | 62.19 ± 3.27 | 65.55 ± 3.39 | +6.9 % | +5.4 % |
| chainW4 | 64.37 ± 3.92 | 63.91 ± 2.69 | 67.30 ± 3.54 | +4.6 % | +5.3 % |
| fan | 45.84 ± 1.31 | 48.35 ± 2.02 | 50.93 ± 2.05 | +11.1 % | +5.3 % |
| fanW4 | 53.44 ± 1.67 | 55.12 ± 1.07 | 58.62 ± 1.61 | +9.7 % | +6.4 % |
| heavy | 33.76 ± 0.13 | 35.98 ± 2.79 | 33.77 ± 0.10 | +0.0 % | −6.2 % |
| heavyW4 | 12.34 ± 1.49 | 11.93 ± 0.53 | 11.55 ± 0.26 | −6.4 % | −3.2 % |

Only `fan` and `fanW4` are clearly outside the error bars against main. The Typelevel and
`BodyBench` tables are in the raw file.

## After the review (2026-12-30)

The review of PR 8 removed `Rec.stray` and added the focused record and the closed-view check. Old
and new on the same nightly, zio only: `fan` 53.4 ± 1.6 to 54.8 ± 2.9 ms, `quad` 14.4 ± 0.3 to
15.4 ± 1.3, `quadW4` 4.8 ± 0.6 to 5.1 ± 0.8. All are within the error bars. `chain` is
inconclusive: three runs gave old 69, 74, 73 and new 86, 67, 83, with errors up to ±21 ms.
Typelevel was not measured.

## Caveats

- One machine, load average 3 to 5 from other sessions; no CPU pinning.
- The cause of the zio cost is not profiled. A profile (async-profiler on `ReactionBench.zio fan`)
  is the next step if it matters.
- The earlier `reactors.cap` numbers ([Capability Redesign Benchmarks](capability-redesign-benchmarks.md))
  measured another DSL and do not apply.

## See Also

- [Functional DSL with a Capability Layer](../project/functional-capability-layer.md)
- [Level-Parallel Footprints](level-parallel-footprints.md)
- [Capability Redesign Benchmarks](capability-redesign-benchmarks.md)
