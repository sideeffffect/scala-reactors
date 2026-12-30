# JMH: functional capability layer (PR #8) vs main

> Source: first-hand JMH runs on scala-reactors; origin/main bb44d1c (Scala 3.10.1), the same tree on the pinned nightly 3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY (capture checking off), and PR #8 head 84e7530 (nightly); JMH 1.37 via mill-contrib-jmh; OpenJDK 21.0.13.1; 16 cores; load average about 3 to 5 (no other build running)
> Collected: 2026-12-30
> Published: 2026-12-30

## Commands

- Set 1 (all): `./mill bench.runJmh -f 2 -wi 3 -w 1 -i 5 -r 1 -rf json -rff <file> 'BodyBench|ReactionBench'` on main, then on the PR.
- Set 2 (zio only): `./mill bench.runJmh -f 4 -wi 3 -w 1 -i 8 -r 1 -rf json -rff <file> 'ReactionBench.zio'` on main, main on the nightly, the PR.
- Values: mean ± JMH 99.9 % error.

## Set 1: Typelevel and body runners (2 forks × 5 iterations)

| Benchmark | main bb44d1c (3.10.1) | PR 84e7530 (nightly) | Change |
|---|---|---|---|
| BodyBench.computeBlocking | 2614.82 ± 157.47 | 2588.67 ± 81.53 | -1.0% |
| BodyBench.computeDelay | 1291.31 ± 15.31 | 1271.11 ± 22.60 | -1.6% |
| BodyBench.ownThreadDelay | 1468.76 ± 21.49 | 1442.68 ± 26.04 | -1.8% |
| ReactionBench.typelevelReal chain | 126.37 ± 6.66 | 120.39 ± 10.68 | -4.7% |
| ReactionBench.typelevelReal chainW4 | 117.74 ± 9.93 | 127.50 ± 17.01 | +8.3% |
| ReactionBench.typelevelReal fan | 73.56 ± 13.36 | 73.31 ± 14.32 | -0.4% |
| ReactionBench.typelevelReal fanW4 | 85.37 ± 11.87 | 82.56 ± 3.63 | -3.3% |
| ReactionBench.typelevelReal heavy | 35.88 ± 2.30 | 34.81 ± 0.76 | -3.0% |
| ReactionBench.typelevelReal heavyW4 | 13.76 ± 2.30 | 12.64 ± 0.71 | -8.1% |
| ReactionBench.typelevelVirtual chain | 164.99 ± 43.71 | 157.25 ± 20.91 | -4.7% |
| ReactionBench.typelevelVirtual chainW4 | 143.66 ± 7.27 | 155.71 ± 18.25 | +8.4% |
| ReactionBench.typelevelVirtual fan | 99.54 ± 13.26 | 98.36 ± 15.36 | -1.2% |
| ReactionBench.typelevelVirtual fanW4 | 317.58 ± 7.80 | 313.31 ± 2.85 | -1.3% |
| ReactionBench.typelevelVirtual heavy | 34.94 ± 0.84 | 34.85 ± 0.89 | -0.2% |
| ReactionBench.typelevelVirtual heavyW4 | 16.08 ± 0.89 | 16.11 ± 0.63 | +0.2% |

Units: BodyBench us/op, ReactionBench ms/op.

| zio shape | main (3.10.1) | main (nightly) | PR (nightly) | PR vs main | PR vs main on nightly |
|---|---|---|---|---|---|
| chain | 61.32 ± 3.88 | 62.19 ± 3.27 | 65.55 ± 3.39 | +6.9% | +5.4% |
| chainW4 | 64.37 ± 3.92 | 63.91 ± 2.69 | 67.30 ± 3.54 | +4.6% | +5.3% |
| fan | 45.84 ± 1.31 | 48.35 ± 2.02 | 50.93 ± 2.05 | +11.1% | +5.3% |
| fanW4 | 53.44 ± 1.67 | 55.12 ± 1.07 | 58.62 ± 1.61 | +9.7% | +6.4% |
| heavy | 33.76 ± 0.13 | 35.98 ± 2.79 | 33.77 ± 0.10 | +0.0% | -6.2% |
| heavyW4 | 12.34 ± 1.49 | 11.93 ± 0.53 | 11.55 ± 0.26 | -6.4% | -3.2% |

Set 1 zio rows were noisy (fanW4 70.68 ± 32.38, heavyW4 13.68 ± 6.02 on the PR), so set 2 replaces them.
