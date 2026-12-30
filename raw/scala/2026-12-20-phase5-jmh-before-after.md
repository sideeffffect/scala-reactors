# Phase 5: JMH before/after of the capability redesign

> Source: first-hand JMH runs on scala-reactors, origin/main 3199e11 vs branch docs/safe-scala-capture-checking-research (878f617 plus the new `QuadBench`), midpoints 74e2bcf and 1447c2a; JMH 1.37 via `mill-contrib-jmh`, Mill 1.4.0
> Collected: 2026-12-20
> Published: 2026-12-20

## Trees

| Id | Tree | Compiler | DSL / engine |
|---|---|---|---|
| B0 (before) | origin/main `3199e113996db020aa18874e45c45615af82b86a` (= merge base of the branch) | Scala 3.10.1 | old DSL, no `LiveContext`, run-time access checks on every read and write |
| M1 | `74e2bcf` (branch, last commit on 3.10.1) | Scala 3.10.1 | safe DSL (`Ctx[E]`), `LiveContext` per body, engine under separation checking |
| M2 | `1447c2a` (branch, phase 1 done) | nightly 3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY | as M1, ported to the nightly |
| A (after) | branch HEAD `878f617` + `QuadBench.scala`, `QuadReactor.scala` | same nightly | capability DSL, static reactions skip `LiveContext` and access checks, level-parallel assembly |

Each tree came from `git archive <sha> | tar -x -C <scratch>/<dir>` and ran with its own `./mill`.
The branch checkout was not touched for B0, M1, M2. Library versions are equal in all trees
(cats-effect 3.7.1, zio-blocks `0.0.58+20-8bbf3635-SNAPSHOT`); only `Versions.scala` differs.
`ReactionBench` and `BodyBench` are the same code in all trees; A wraps the reactor in
`Program.coreOf(...)`. `QuadBench` is new: committed in A; for B0 an old-DSL twin was put into
the scratch tree only (same reactor, without `.writes(sN)`, which the old DSL does not have).

## Machine

- CPU: 11th Gen Intel Core i7-11800H @ 2.30GHz, 8 cores, 16 threads; 125 GB RAM; Linux 6.8.0-155.
- JVM of the JMH forks (from the JSON): Temurin `21.0.13+9-LTS` (coursier,
  `jdk-21.0.13+9/bin/java`). System `java -version`: OpenJDK 21.0.13.1 (not used by Mill).
- Shared desktop (browser, other agents). Rule: each run starts only when the 1-minute load is
  below 4 (wait up to 10 min). All 24 runs started at load 2.60–3.94. Load sampled every 30 s
  during the runs (includes the benchmark's own threads): set 1 median 4.59, max 6.94;
  set 2 median 3.60, max 6.84.

## Commands

Set 1 (all benchmarks, both trees; order B A A B B A):

```sh
./mill bench.runJmh -f 2 -wi 3 -w 1 -i 5 -r 1 -rf json -rff <abs>/runN-<side>.json '(ReactionBench|BodyBench)'
```

Set 2 (attribution, 3 rounds in orders B0 M1 M2 A / A M2 M1 B0 / B0 M1 M2 A; then `QuadBench`
in orders B0 A / A B0 / B0 A):

```sh
./mill bench.runJmh -f 2 -wi 3 -w 1 -i 5 -r 1 -rf json -rff <abs>/rN-<side>-triv.json -p shape=chain,chainW4,fan 'ReactionBench.(zio|typelevelReal)'
./mill bench.runJmh -f 2 -wi 3 -w 1 -i 5 -r 1 -rf json -rff <abs>/rN-<side>-quad.json 'QuadBench'
```

Settings: 2 forks, 3 × 1 s warm-up, 5 × 1 s measurement per fork (10 samples), average time.
These override the annotations (`@Fork(2)`, 5 × 2 s, 10 × 2 s) with the shorter settings of the
earlier wiki runs, so that alternated runs fit. Error = JMH 99.9 % half-width.

Shapes (unchanged): `ReactionBench` runs 10 000 tags of a 1 ns timer, 110 000 trivial reactions
per op (`chain`: source + 10 levels of 1; `fan`: source + 1 level of 10; `W4`: 4 workers);
`heavy`: 100 tags, 10 bodies of 20 000 xorshift steps. `BodyBench`: 100 000 trivial bodies.
`QuadBench`: one reactor, 4 reactions on one timer (each writes its own state and output, 20 000
xorshift steps), 100 tags, 400 reactions per op.

## Summary, set 1 (B0 vs A, 3 runs each)

Mean of the 3 run scores (ms/op; BodyBench µs/op); "± err" = mean JMH error of the runs;
delta error from the relative errors in quadrature; pairs = run pairs (1,2), (4,3), (5,6) where
A was faster.

| benchmark | shape | before (mean ± err) | after (mean ± err) | delta % | pairs after<before |
|---|---|---|---|---|---|
| BodyBench.computeBlocking | - | 3188.7 ± 813.8 | 2878.2 ± 203.3 | -9.7 ± 13.8 | 3/3 |
| BodyBench.computeDelay | - | 1649.7 ± 298.2 | 1453.7 ± 117.0 | -11.9 ± 10.1 | 2/3 |
| BodyBench.ownThreadDelay | - | 1891.2 ± 346.7 | 1627.7 ± 110.3 | -13.9 ± 9.7 | 2/3 |
| ReactionBench.typelevelReal | chain | 127.1 ± 17.9 | 132.3 ± 21.7 | +4.1 ± 13.0 | 0/3 |
| ReactionBench.typelevelReal | chainW4 | 122.9 ± 20.0 | 135.3 ± 13.6 | +10.1 ± 12.2 | 0/3 |
| ReactionBench.typelevelReal | fan | 74.8 ± 11.0 | 73.4 ± 8.2 | -1.9 ± 10.5 | 2/3 |
| ReactionBench.typelevelReal | fanW4 | 83.3 ± 10.9 | 82.3 ± 14.6 | -1.2 ± 12.5 | 2/3 |
| ReactionBench.typelevelReal | heavy | 37.3 ± 1.9 | 37.0 ± 1.7 | -0.7 ± 3.9 | 1/3 |
| ReactionBench.typelevelReal | heavyW4 | 14.6 ± 1.1 | 14.7 ± 1.1 | +0.9 ± 6.1 | 1/3 |
| ReactionBench.typelevelVirtual | chain | 158.1 ± 12.4 | 167.4 ± 10.1 | +5.9 ± 6.0 | 0/3 |
| ReactionBench.typelevelVirtual | chainW4 | 167.1 ± 11.5 | 174.2 ± 21.5 | +4.2 ± 8.5 | 1/3 |
| ReactionBench.typelevelVirtual | fan | 105.6 ± 17.2 | 110.4 ± 16.9 | +4.5 ± 13.5 | 1/3 |
| ReactionBench.typelevelVirtual | fanW4 | 417.2 ± 65.6 | 383.3 ± 24.5 | -8.1 ± 9.0 | 1/3 |
| ReactionBench.typelevelVirtual | heavy | 39.1 ± 2.2 | 39.0 ± 3.1 | -0.2 ± 5.5 | 1/3 |
| ReactionBench.typelevelVirtual | heavyW4 | 20.3 ± 3.3 | 19.5 ± 3.1 | -4.1 ± 12.7 | 1/3 |
| ReactionBench.zio | chain | 67.9 ± 15.4 | 75.1 ± 6.7 | +10.5 ± 15.6 | 1/3 |
| ReactionBench.zio | chainW4 | 64.9 ± 7.2 | 79.4 ± 8.5 | +22.4 ± 10.9 | 0/3 |
| ReactionBench.zio | fan | 46.7 ± 2.8 | 52.7 ± 3.0 | +13.0 ± 5.4 | 0/3 |
| ReactionBench.zio | fanW4 | 60.8 ± 11.8 | 59.7 ± 3.2 | -1.9 ± 11.4 | 1/3 |
| ReactionBench.zio | heavy | 36.8 ± 1.4 | 35.6 ± 1.1 | -3.0 ± 2.8 | 1/3 |
| ReactionBench.zio | heavyW4 | 13.5 ± 0.8 | 13.6 ± 0.6 | +0.5 ± 4.1 | 1/3 |

## Summary, set 2 (B0 vs A, 3 rounds)

| benchmark | shape | before (mean ± err) | after (mean ± err) | delta % | pairs after<before |
|---|---|---|---|---|---|
| QuadBench.typelevelReal | quad | 15.5 ± 0.9 | 14.9 ± 0.4 | -4.0 ± 3.5 | 3/3 |
| QuadBench.typelevelReal | quadW4 | 15.2 ± 0.6 | 5.0 ± 1.0 | -66.9 ± 4.0 | 3/3 |
| QuadBench.zio | quad | 14.7 ± 1.2 | 14.0 ± 0.3 | -4.6 ± 4.8 | 3/3 |
| QuadBench.zio | quadW4 | 14.8 ± 1.0 | 4.8 ± 1.2 | -67.7 ± 5.0 | 3/3 |
| ReactionBench.typelevelReal | chain | 109.7 ± 9.0 | 120.2 ± 18.7 | +9.6 ± 11.1 | 0/3 |
| ReactionBench.typelevelReal | chainW4 | 120.8 ± 37.9 | 119.6 ± 12.0 | -1.0 ± 18.8 | 1/3 |
| ReactionBench.typelevelReal | fan | 69.7 ± 11.7 | 70.7 ± 11.9 | +1.5 ± 13.9 | 1/3 |
| ReactionBench.zio | chain | 61.7 ± 11.8 | 68.1 ± 8.6 | +10.4 ± 14.6 | 0/3 |
| ReactionBench.zio | chainW4 | 61.1 ± 4.8 | 80.1 ± 17.9 | +31.2 ± 17.9 | 0/3 |
| ReactionBench.zio | fan | 41.7 ± 2.0 | 48.4 ± 3.4 | +16.0 ± 5.7 | 0/3 |

## Attribution, set 2 (mean ms/op of 3 runs; per-run score ± error in brackets)

| benchmark | shape | B0 | M1 | M2 | A |
|---|---|---|---|---|---|
| ReactionBench.typelevelReal | chain | 109.7 (112.9±11.3, 105.2±8.9, 111.2±6.8) | 112.3 (111.3±19.3, 112.2±18.3, 113.5±13.7) | 119.2 (120.4±20.4, 117.2±8.5, 119.9±10.5) | 120.2 (121.8±22.1, 121.7±22.8, 117.2±11.3) |
| ReactionBench.typelevelReal | chainW4 | 120.8 (121.3±14.4, 137.9±90.6, 103.1±8.8) | 114.2 (116.1±17.5, 118.1±16.2, 108.3±6.1) | 116.8 (124.4±20.2, 118.3±17.7, 107.7±5.6) | 119.6 (127.7±18.2, 118.5±11.0, 112.4±6.8) |
| ReactionBench.typelevelReal | fan | 69.7 (70.8±10.9, 74.2±15.4, 64.1±8.7) | 67.2 (69.2±11.3, 64.0±4.7, 68.3±15.8) | 67.5 (69.6±13.3, 70.9±5.9, 62.1±6.4) | 70.7 (66.2±12.1, 76.4±16.1, 69.7±7.6) |
| ReactionBench.zio | chain | 61.7 (60.3±16.3, 68.0±13.2, 56.8±5.9) | 62.9 (65.9±2.6, 57.7±4.1, 65.2±8.7) | 63.9 (59.9±2.2, 69.2±5.9, 62.8±10.6) | 68.1 (66.5±5.0, 72.8±13.8, 65.0±7.0) |
| ReactionBench.zio | chainW4 | 61.1 (61.1±3.4, 58.2±4.4, 63.9±6.5) | 66.8 (64.4±3.2, 69.1±4.8, 66.9±5.0) | 63.4 (63.5±3.2, 63.8±8.4, 63.1±7.1) | 80.1 (64.0±4.2, 104.6±42.7, 71.7±6.8) |
| ReactionBench.zio | fan | 41.7 (42.3±1.8, 41.6±2.4, 41.2±1.7) | 46.1 (44.5±3.8, 43.7±3.6, 50.1±8.1) | 45.3 (46.7±2.2, 45.5±2.6, 43.6±1.1) | 48.4 (46.7±4.1, 53.4±4.9, 45.0±1.2) |

## Full JMH result tables, set 1

```text
### run1-before
Benchmark                       (bodies)  (shape)  (ticks)  Mode  Cnt     Score     Error  Units
BodyBench.computeBlocking         100000      N/A      N/A  avgt   10  2932.796 ± 121.210  us/op
BodyBench.computeDelay            100000      N/A      N/A  avgt   10  1488.458 ±  93.288  us/op
BodyBench.ownThreadDelay          100000      N/A      N/A  avgt   10  1719.826 ± 154.898  us/op
ReactionBench.typelevelReal          N/A    chain    10000  avgt   10   125.485 ±  11.215  ms/op
ReactionBench.typelevelReal          N/A  chainW4    10000  avgt   10   119.906 ±  17.346  ms/op
ReactionBench.typelevelReal          N/A      fan    10000  avgt   10    74.259 ±   6.988  ms/op
ReactionBench.typelevelReal          N/A    fanW4    10000  avgt   10    84.865 ±  10.032  ms/op
ReactionBench.typelevelReal          N/A    heavy    10000  avgt   10    38.119 ±   2.213  ms/op
ReactionBench.typelevelReal          N/A  heavyW4    10000  avgt   10    14.878 ±   1.213  ms/op
ReactionBench.typelevelVirtual       N/A    chain    10000  avgt   10   160.931 ±  14.838  ms/op
ReactionBench.typelevelVirtual       N/A  chainW4    10000  avgt   10   172.926 ±  11.029  ms/op
ReactionBench.typelevelVirtual       N/A      fan    10000  avgt   10   110.795 ±  33.712  ms/op
ReactionBench.typelevelVirtual       N/A    fanW4    10000  avgt   10   493.672 ± 134.195  ms/op
ReactionBench.typelevelVirtual       N/A    heavy    10000  avgt   10    42.512 ±   2.596  ms/op
ReactionBench.typelevelVirtual       N/A  heavyW4    10000  avgt   10    23.035 ±   5.394  ms/op
ReactionBench.zio                    N/A    chain    10000  avgt   10    70.990 ±  20.956  ms/op
ReactionBench.zio                    N/A  chainW4    10000  avgt   10    63.165 ±   6.606  ms/op
ReactionBench.zio                    N/A      fan    10000  avgt   10    46.497 ±   1.496  ms/op
ReactionBench.zio                    N/A    fanW4    10000  avgt   10    56.153 ±   5.283  ms/op
ReactionBench.zio                    N/A    heavy    10000  avgt   10    34.743 ±   0.652  ms/op
ReactionBench.zio                    N/A  heavyW4    10000  avgt   10    13.014 ±   0.473  ms/op
### run2-after
Benchmark                       (bodies)  (shape)  (ticks)  Mode  Cnt     Score     Error  Units
BodyBench.computeBlocking         100000      N/A      N/A  avgt   10  2808.067 ± 219.751  us/op
BodyBench.computeDelay            100000      N/A      N/A  avgt   10  1452.011 ± 143.309  us/op
BodyBench.ownThreadDelay          100000      N/A      N/A  avgt   10  1600.376 ±  81.951  us/op
ReactionBench.typelevelReal          N/A    chain    10000  avgt   10   131.208 ±  21.912  ms/op
ReactionBench.typelevelReal          N/A  chainW4    10000  avgt   10   125.739 ±   5.436  ms/op
ReactionBench.typelevelReal          N/A      fan    10000  avgt   10    69.808 ±   4.334  ms/op
ReactionBench.typelevelReal          N/A    fanW4    10000  avgt   10    79.854 ±  13.847  ms/op
ReactionBench.typelevelReal          N/A    heavy    10000  avgt   10    36.568 ±   1.724  ms/op
ReactionBench.typelevelReal          N/A  heavyW4    10000  avgt   10    14.704 ±   1.059  ms/op
ReactionBench.typelevelVirtual       N/A    chain    10000  avgt   10   169.645 ±  12.459  ms/op
ReactionBench.typelevelVirtual       N/A  chainW4    10000  avgt   10   171.502 ±  13.236  ms/op
ReactionBench.typelevelVirtual       N/A      fan    10000  avgt   10   110.672 ±  22.253  ms/op
ReactionBench.typelevelVirtual       N/A    fanW4    10000  avgt   10   376.067 ±  19.392  ms/op
ReactionBench.typelevelVirtual       N/A    heavy    10000  avgt   10    37.101 ±   2.934  ms/op
ReactionBench.typelevelVirtual       N/A  heavyW4    10000  avgt   10    18.455 ±   1.668  ms/op
ReactionBench.zio                    N/A    chain    10000  avgt   10    67.892 ±   5.207  ms/op
ReactionBench.zio                    N/A  chainW4    10000  avgt   10    73.029 ±   5.784  ms/op
ReactionBench.zio                    N/A      fan    10000  avgt   10    52.210 ±   4.220  ms/op
ReactionBench.zio                    N/A    fanW4    10000  avgt   10    59.593 ±   2.284  ms/op
ReactionBench.zio                    N/A    heavy    10000  avgt   10    35.572 ±   1.256  ms/op
ReactionBench.zio                    N/A  heavyW4    10000  avgt   10    13.435 ±   0.378  ms/op
### run3-after
Benchmark                       (bodies)  (shape)  (ticks)  Mode  Cnt     Score     Error  Units
BodyBench.computeBlocking         100000      N/A      N/A  avgt   10  2860.227 ± 186.612  us/op
BodyBench.computeDelay            100000      N/A      N/A  avgt   10  1431.732 ±  83.979  us/op
BodyBench.ownThreadDelay          100000      N/A      N/A  avgt   10  1658.553 ± 142.219  us/op
ReactionBench.typelevelReal          N/A    chain    10000  avgt   10   127.203 ±  10.299  ms/op
ReactionBench.typelevelReal          N/A  chainW4    10000  avgt   10   138.276 ±  19.803  ms/op
ReactionBench.typelevelReal          N/A      fan    10000  avgt   10    76.191 ±  12.963  ms/op
ReactionBench.typelevelReal          N/A    fanW4    10000  avgt   10    79.205 ±   8.946  ms/op
ReactionBench.typelevelReal          N/A    heavy    10000  avgt   10    36.865 ±   1.746  ms/op
ReactionBench.typelevelReal          N/A  heavyW4    10000  avgt   10    14.530 ±   1.072  ms/op
ReactionBench.typelevelVirtual       N/A    chain    10000  avgt   10   166.062 ±  10.329  ms/op
ReactionBench.typelevelVirtual       N/A  chainW4    10000  avgt   10   176.827 ±  25.204  ms/op
ReactionBench.typelevelVirtual       N/A      fan    10000  avgt   10   110.432 ±  15.757  ms/op
ReactionBench.typelevelVirtual       N/A    fanW4    10000  avgt   10   375.386 ±  31.636  ms/op
ReactionBench.typelevelVirtual       N/A    heavy    10000  avgt   10    41.558 ±   4.482  ms/op
ReactionBench.typelevelVirtual       N/A  heavyW4    10000  avgt   10    20.124 ±   4.349  ms/op
ReactionBench.zio                    N/A    chain    10000  avgt   10    86.681 ±   8.980  ms/op
ReactionBench.zio                    N/A  chainW4    10000  avgt   10    89.694 ±  14.421  ms/op
ReactionBench.zio                    N/A      fan    10000  avgt   10    52.091 ±   1.386  ms/op
ReactionBench.zio                    N/A    fanW4    10000  avgt   10    57.882 ±   2.470  ms/op
ReactionBench.zio                    N/A    heavy    10000  avgt   10    35.406 ±   1.012  ms/op
ReactionBench.zio                    N/A  heavyW4    10000  avgt   10    13.159 ±   0.587  ms/op
### run4-before
Benchmark                       (bodies)  (shape)  (ticks)  Mode  Cnt     Score     Error  Units
BodyBench.computeBlocking         100000      N/A      N/A  avgt   10  2867.426 ± 167.432  us/op
BodyBench.computeDelay            100000      N/A      N/A  avgt   10  1410.081 ± 125.743  us/op
BodyBench.ownThreadDelay          100000      N/A      N/A  avgt   10  1630.384 ± 140.119  us/op
ReactionBench.typelevelReal          N/A    chain    10000  avgt   10   124.261 ±  20.384  ms/op
ReactionBench.typelevelReal          N/A  chainW4    10000  avgt   10   123.791 ±  24.825  ms/op
ReactionBench.typelevelReal          N/A      fan    10000  avgt   10    77.238 ±  13.906  ms/op
ReactionBench.typelevelReal          N/A    fanW4    10000  avgt   10    81.864 ±  10.833  ms/op
ReactionBench.typelevelReal          N/A    heavy    10000  avgt   10    36.641 ±   1.053  ms/op
ReactionBench.typelevelReal          N/A  heavyW4    10000  avgt   10    14.255 ±   1.046  ms/op
ReactionBench.typelevelVirtual       N/A    chain    10000  avgt   10   155.642 ±  14.667  ms/op
ReactionBench.typelevelVirtual       N/A  chainW4    10000  avgt   10   162.391 ±  10.333  ms/op
ReactionBench.typelevelVirtual       N/A      fan    10000  avgt   10   104.959 ±   9.238  ms/op
ReactionBench.typelevelVirtual       N/A    fanW4    10000  avgt   10   371.461 ±  24.608  ms/op
ReactionBench.typelevelVirtual       N/A    heavy    10000  avgt   10    36.834 ±   1.593  ms/op
ReactionBench.typelevelVirtual       N/A  heavyW4    10000  avgt   10    18.431 ±   1.377  ms/op
ReactionBench.zio                    N/A    chain    10000  avgt   10    63.677 ±  11.861  ms/op
ReactionBench.zio                    N/A  chainW4    10000  avgt   10    67.416 ±   4.402  ms/op
ReactionBench.zio                    N/A      fan    10000  avgt   10    44.089 ±   2.390  ms/op
ReactionBench.zio                    N/A    fanW4    10000  avgt   10    54.377 ±   4.597  ms/op
ReactionBench.zio                    N/A    heavy    10000  avgt   10    34.651 ±   0.733  ms/op
ReactionBench.zio                    N/A  heavyW4    10000  avgt   10    13.000 ±   0.484  ms/op
### run5-before
Benchmark                       (bodies)  (shape)  (ticks)  Mode  Cnt     Score      Error  Units
BodyBench.computeBlocking         100000      N/A      N/A  avgt   10  3766.022 ± 2152.657  us/op
BodyBench.computeDelay            100000      N/A      N/A  avgt   10  2050.476 ±  675.653  us/op
BodyBench.ownThreadDelay          100000      N/A      N/A  avgt   10  2323.503 ±  745.211  us/op
ReactionBench.typelevelReal          N/A    chain    10000  avgt   10   131.529 ±   22.144  ms/op
ReactionBench.typelevelReal          N/A  chainW4    10000  avgt   10   125.010 ±   17.849  ms/op
ReactionBench.typelevelReal          N/A      fan    10000  avgt   10    72.837 ±   12.068  ms/op
ReactionBench.typelevelReal          N/A    fanW4    10000  avgt   10    83.172 ±   11.752  ms/op
ReactionBench.typelevelReal          N/A    heavy    10000  avgt   10    37.170 ±    2.492  ms/op
ReactionBench.typelevelReal          N/A  heavyW4    10000  avgt   10    14.611 ±    1.012  ms/op
ReactionBench.typelevelVirtual       N/A    chain    10000  avgt   10   157.609 ±    7.667  ms/op
ReactionBench.typelevelVirtual       N/A  chainW4    10000  avgt   10   166.111 ±   13.110  ms/op
ReactionBench.typelevelVirtual       N/A      fan    10000  avgt   10   101.136 ±    8.734  ms/op
ReactionBench.typelevelVirtual       N/A    fanW4    10000  avgt   10   386.549 ±   38.020  ms/op
ReactionBench.typelevelVirtual       N/A    heavy    10000  avgt   10    37.947 ±    2.314  ms/op
ReactionBench.typelevelVirtual       N/A  heavyW4    10000  avgt   10    19.449 ±    3.199  ms/op
ReactionBench.zio                    N/A    chain    10000  avgt   10    69.153 ±   13.456  ms/op
ReactionBench.zio                    N/A  chainW4    10000  avgt   10    64.129 ±   10.611  ms/op
ReactionBench.zio                    N/A      fan    10000  avgt   10    49.463 ±    4.391  ms/op
ReactionBench.zio                    N/A    fanW4    10000  avgt   10    72.004 ±   25.387  ms/op
ReactionBench.zio                    N/A    heavy    10000  avgt   10    40.874 ±    2.959  ms/op
ReactionBench.zio                    N/A  heavyW4    10000  avgt   10    14.461 ±    1.328  ms/op
### run6-after
Benchmark                       (bodies)  (shape)  (ticks)  Mode  Cnt     Score     Error  Units
BodyBench.computeBlocking         100000      N/A      N/A  avgt   10  2966.183 ± 203.676  us/op
BodyBench.computeDelay            100000      N/A      N/A  avgt   10  1477.430 ± 123.796  us/op
BodyBench.ownThreadDelay          100000      N/A      N/A  avgt   10  1624.243 ± 106.805  us/op
ReactionBench.typelevelReal          N/A    chain    10000  avgt   10   138.424 ±  32.896  ms/op
ReactionBench.typelevelReal          N/A  chainW4    10000  avgt   10   141.970 ±  15.632  ms/op
ReactionBench.typelevelReal          N/A      fan    10000  avgt   10    74.097 ±   7.268  ms/op
ReactionBench.typelevelReal          N/A    fanW4    10000  avgt   10    87.826 ±  20.903  ms/op
ReactionBench.typelevelReal          N/A    heavy    10000  avgt   10    37.681 ±   1.537  ms/op
ReactionBench.typelevelReal          N/A  heavyW4    10000  avgt   10    14.887 ±   1.109  ms/op
ReactionBench.typelevelVirtual       N/A    chain    10000  avgt   10   166.447 ±   7.398  ms/op
ReactionBench.typelevelVirtual       N/A  chainW4    10000  avgt   10   174.246 ±  25.913  ms/op
ReactionBench.typelevelVirtual       N/A      fan    10000  avgt   10   110.077 ±  12.780  ms/op
ReactionBench.typelevelVirtual       N/A    fanW4    10000  avgt   10   398.406 ±  22.567  ms/op
ReactionBench.typelevelVirtual       N/A    heavy    10000  avgt   10    38.438 ±   1.780  ms/op
ReactionBench.typelevelVirtual       N/A  heavyW4    10000  avgt   10    19.811 ±   3.379  ms/op
ReactionBench.zio                    N/A    chain    10000  avgt   10    70.705 ±   5.860  ms/op
ReactionBench.zio                    N/A  chainW4    10000  avgt   10    75.519 ±   5.323  ms/op
ReactionBench.zio                    N/A      fan    10000  avgt   10    53.923 ±   3.463  ms/op
ReactionBench.zio                    N/A    fanW4    10000  avgt   10    61.543 ±   4.814  ms/op
ReactionBench.zio                    N/A    heavy    10000  avgt   10    35.947 ±   1.134  ms/op
ReactionBench.zio                    N/A  heavyW4    10000  avgt   10    14.080 ±   0.723  ms/op
```

## Full JMH result tables, set 2

```text
### r10-M1-triv
Benchmark                    (shape)  (ticks)  Mode  Cnt    Score    Error  Units
ReactionBench.typelevelReal    chain    10000  avgt   10  113.530 ± 13.682  ms/op
ReactionBench.typelevelReal  chainW4    10000  avgt   10  108.335 ±  6.069  ms/op
ReactionBench.typelevelReal      fan    10000  avgt   10   68.268 ± 15.753  ms/op
ReactionBench.zio              chain    10000  avgt   10   65.168 ±  8.717  ms/op
ReactionBench.zio            chainW4    10000  avgt   10   66.926 ±  4.957  ms/op
ReactionBench.zio                fan    10000  avgt   10   50.103 ±  8.137  ms/op
### r11-M2-triv
Benchmark                    (shape)  (ticks)  Mode  Cnt    Score    Error  Units
ReactionBench.typelevelReal    chain    10000  avgt   10  119.907 ± 10.498  ms/op
ReactionBench.typelevelReal  chainW4    10000  avgt   10  107.658 ±  5.609  ms/op
ReactionBench.typelevelReal      fan    10000  avgt   10   62.050 ±  6.366  ms/op
ReactionBench.zio              chain    10000  avgt   10   62.798 ± 10.574  ms/op
ReactionBench.zio            chainW4    10000  avgt   10   63.111 ±  7.088  ms/op
ReactionBench.zio                fan    10000  avgt   10   43.639 ±  1.141  ms/op
### r12-A-triv
Benchmark                    (shape)  (ticks)  Mode  Cnt    Score    Error  Units
ReactionBench.typelevelReal    chain    10000  avgt   10  117.187 ± 11.257  ms/op
ReactionBench.typelevelReal  chainW4    10000  avgt   10  112.441 ±  6.821  ms/op
ReactionBench.typelevelReal      fan    10000  avgt   10   69.670 ±  7.573  ms/op
ReactionBench.zio              chain    10000  avgt   10   64.996 ±  6.967  ms/op
ReactionBench.zio            chainW4    10000  avgt   10   71.735 ±  6.761  ms/op
ReactionBench.zio                fan    10000  avgt   10   44.995 ±  1.204  ms/op
### r13-B0-quad
Benchmark                (shape)  Mode  Cnt   Score   Error  Units
QuadBench.typelevelReal     quad  avgt   10  14.943 ± 0.395  ms/op
QuadBench.typelevelReal   quadW4  avgt   10  14.937 ± 0.416  ms/op
QuadBench.zio               quad  avgt   10  14.002 ± 0.417  ms/op
QuadBench.zio             quadW4  avgt   10  14.818 ± 1.361  ms/op
### r14-A-quad
Benchmark                (shape)  Mode  Cnt   Score   Error  Units
QuadBench.typelevelReal     quad  avgt   10  14.849 ± 0.308  ms/op
QuadBench.typelevelReal   quadW4  avgt   10   5.362 ± 1.723  ms/op
QuadBench.zio               quad  avgt   10  13.998 ± 0.332  ms/op
QuadBench.zio             quadW4  avgt   10   4.304 ± 0.315  ms/op
### r15-A-quad
Benchmark                (shape)  Mode  Cnt   Score   Error  Units
QuadBench.typelevelReal     quad  avgt   10  14.877 ± 0.393  ms/op
QuadBench.typelevelReal   quadW4  avgt   10   4.849 ± 0.672  ms/op
QuadBench.zio               quad  avgt   10  14.037 ± 0.304  ms/op
QuadBench.zio             quadW4  avgt   10   4.326 ± 0.326  ms/op
### r16-B0-quad
Benchmark                (shape)  Mode  Cnt   Score   Error  Units
QuadBench.typelevelReal     quad  avgt   10  14.980 ± 0.528  ms/op
QuadBench.typelevelReal   quadW4  avgt   10  14.978 ± 0.362  ms/op
QuadBench.zio               quad  avgt   10  15.588 ± 2.770  ms/op
QuadBench.zio             quadW4  avgt   10  15.534 ± 1.385  ms/op
### r17-B0-quad
Benchmark                (shape)  Mode  Cnt   Score   Error  Units
QuadBench.typelevelReal     quad  avgt   10  16.513 ± 1.755  ms/op
QuadBench.typelevelReal   quadW4  avgt   10  15.751 ± 1.134  ms/op
QuadBench.zio               quad  avgt   10  14.448 ± 0.554  ms/op
QuadBench.zio             quadW4  avgt   10  14.008 ± 0.363  ms/op
### r18-A-quad
Benchmark                (shape)  Mode  Cnt   Score   Error  Units
QuadBench.typelevelReal     quad  avgt   10  14.859 ± 0.479  ms/op
QuadBench.typelevelReal   quadW4  avgt   10   4.928 ± 0.707  ms/op
QuadBench.zio               quad  avgt   10  13.973 ± 0.330  ms/op
QuadBench.zio             quadW4  avgt   10   5.695 ± 3.070  ms/op
### r1-B0-triv
Benchmark                    (shape)  (ticks)  Mode  Cnt    Score    Error  Units
ReactionBench.typelevelReal    chain    10000  avgt   10  112.857 ± 11.252  ms/op
ReactionBench.typelevelReal  chainW4    10000  avgt   10  121.312 ± 14.400  ms/op
ReactionBench.typelevelReal      fan    10000  avgt   10   70.849 ± 10.905  ms/op
ReactionBench.zio              chain    10000  avgt   10   60.299 ± 16.302  ms/op
ReactionBench.zio            chainW4    10000  avgt   10   61.106 ±  3.445  ms/op
ReactionBench.zio                fan    10000  avgt   10   42.323 ±  1.845  ms/op
### r2-M1-triv
Benchmark                    (shape)  (ticks)  Mode  Cnt    Score    Error  Units
ReactionBench.typelevelReal    chain    10000  avgt   10  111.316 ± 19.320  ms/op
ReactionBench.typelevelReal  chainW4    10000  avgt   10  116.131 ± 17.545  ms/op
ReactionBench.typelevelReal      fan    10000  avgt   10   69.171 ± 11.287  ms/op
ReactionBench.zio              chain    10000  avgt   10   65.925 ±  2.608  ms/op
ReactionBench.zio            chainW4    10000  avgt   10   64.363 ±  3.216  ms/op
ReactionBench.zio                fan    10000  avgt   10   44.501 ±  3.840  ms/op
### r3-M2-triv
Benchmark                    (shape)  (ticks)  Mode  Cnt    Score    Error  Units
ReactionBench.typelevelReal    chain    10000  avgt   10  120.444 ± 20.367  ms/op
ReactionBench.typelevelReal  chainW4    10000  avgt   10  124.375 ± 20.164  ms/op
ReactionBench.typelevelReal      fan    10000  avgt   10   69.615 ± 13.309  ms/op
ReactionBench.zio              chain    10000  avgt   10   59.850 ±  2.229  ms/op
ReactionBench.zio            chainW4    10000  avgt   10   63.474 ±  3.203  ms/op
ReactionBench.zio                fan    10000  avgt   10   46.748 ±  2.239  ms/op
### r4-A-triv
Benchmark                    (shape)  (ticks)  Mode  Cnt    Score    Error  Units
ReactionBench.typelevelReal    chain    10000  avgt   10  121.808 ± 22.060  ms/op
ReactionBench.typelevelReal  chainW4    10000  avgt   10  127.736 ± 18.218  ms/op
ReactionBench.typelevelReal      fan    10000  avgt   10   66.197 ± 12.067  ms/op
ReactionBench.zio              chain    10000  avgt   10   66.459 ±  4.994  ms/op
ReactionBench.zio            chainW4    10000  avgt   10   64.040 ±  4.242  ms/op
ReactionBench.zio                fan    10000  avgt   10   46.720 ±  4.097  ms/op
### r5-A-triv
Benchmark                    (shape)  (ticks)  Mode  Cnt    Score    Error  Units
ReactionBench.typelevelReal    chain    10000  avgt   10  121.664 ± 22.753  ms/op
ReactionBench.typelevelReal  chainW4    10000  avgt   10  118.494 ± 11.021  ms/op
ReactionBench.typelevelReal      fan    10000  avgt   10   76.373 ± 16.110  ms/op
ReactionBench.zio              chain    10000  avgt   10   72.848 ± 13.822  ms/op
ReactionBench.zio            chainW4    10000  avgt   10  104.633 ± 42.750  ms/op
ReactionBench.zio                fan    10000  avgt   10   53.401 ±  4.880  ms/op
### r6-M2-triv
Benchmark                    (shape)  (ticks)  Mode  Cnt    Score    Error  Units
ReactionBench.typelevelReal    chain    10000  avgt   10  117.168 ±  8.535  ms/op
ReactionBench.typelevelReal  chainW4    10000  avgt   10  118.267 ± 17.685  ms/op
ReactionBench.typelevelReal      fan    10000  avgt   10   70.878 ±  5.939  ms/op
ReactionBench.zio              chain    10000  avgt   10   69.176 ±  5.883  ms/op
ReactionBench.zio            chainW4    10000  avgt   10   63.752 ±  8.355  ms/op
ReactionBench.zio                fan    10000  avgt   10   45.471 ±  2.623  ms/op
### r7-M1-triv
Benchmark                    (shape)  (ticks)  Mode  Cnt    Score    Error  Units
ReactionBench.typelevelReal    chain    10000  avgt   10  112.190 ± 18.267  ms/op
ReactionBench.typelevelReal  chainW4    10000  avgt   10  118.129 ± 16.184  ms/op
ReactionBench.typelevelReal      fan    10000  avgt   10   64.024 ±  4.657  ms/op
ReactionBench.zio              chain    10000  avgt   10   57.727 ±  4.085  ms/op
ReactionBench.zio            chainW4    10000  avgt   10   69.069 ±  4.798  ms/op
ReactionBench.zio                fan    10000  avgt   10   43.671 ±  3.622  ms/op
### r8-B0-triv
Benchmark                    (shape)  (ticks)  Mode  Cnt    Score    Error  Units
ReactionBench.typelevelReal    chain    10000  avgt   10  105.163 ±  8.875  ms/op
ReactionBench.typelevelReal  chainW4    10000  avgt   10  137.906 ± 90.593  ms/op
ReactionBench.typelevelReal      fan    10000  avgt   10   74.167 ± 15.356  ms/op
ReactionBench.zio              chain    10000  avgt   10   68.021 ± 13.244  ms/op
ReactionBench.zio            chainW4    10000  avgt   10   58.164 ±  4.409  ms/op
ReactionBench.zio                fan    10000  avgt   10   41.556 ±  2.359  ms/op
### r9-B0-triv
Benchmark                    (shape)  (ticks)  Mode  Cnt    Score   Error  Units
ReactionBench.typelevelReal    chain    10000  avgt   10  111.169 ± 6.839  ms/op
ReactionBench.typelevelReal  chainW4    10000  avgt   10  103.147 ± 8.761  ms/op
ReactionBench.typelevelReal      fan    10000  avgt   10   64.058 ± 8.732  ms/op
ReactionBench.zio              chain    10000  avgt   10   56.785 ± 5.870  ms/op
ReactionBench.zio            chainW4    10000  avgt   10   63.932 ± 6.476  ms/op
ReactionBench.zio                fan    10000  avgt   10   41.223 ± 1.690  ms/op
```

## Run log (start, end, `/proc/loadavg`)

```text
run 1 before start 2026-12-20T00:10:05+01:00 load 3.85 5.56 7.08 3/8655 1957638
run 1 before end 2026-12-20T00:16:16+01:00 rc 0 load 5.40 5.49 6.51 3/8122 2001936
run 2 after start 2026-12-20T00:17:16+01:00 load 3.34 4.91 6.24 2/7849 2003878
run 2 after end 2026-12-20T00:23:24+01:00 rc 0 load 6.20 5.05 5.81 9/7820 2037723
run 3 after start 2026-12-20T00:24:54+01:00 load 3.43 4.47 5.53 7/8365 2047412
run 3 after end 2026-12-20T00:31:02+01:00 rc 0 load 6.18 5.35 5.56 8/8080 2092491
run 4 before start 2026-12-20T00:32:02+01:00 load 3.77 4.80 5.35 1/8103 2098980
run 4 before end 2026-12-20T00:38:07+01:00 rc 0 load 4.02 4.18 4.89 5/7818 2133334
run 5 before start 2026-12-20T00:38:37+01:00 load 2.96 3.90 4.77 2/7798 2134204
run 5 before end 2026-12-20T00:44:46+01:00 rc 0 load 7.34 5.50 5.17 1/8091 2185536
run 6 after start 2026-12-20T00:46:16+01:00 load 3.51 4.68 4.91 7/8075 2188143
run 6 after end 2026-12-20T00:52:26+01:00 rc 0 load 5.70 5.11 4.99 2/7915 2221675
DONE
run 1 B0 triv start 2026-12-20T01:00:20+01:00 load 2.67 4.05 4.42 1/8184 2257448
run 1 B0 triv end 2026-12-20T01:02:05+01:00 rc 0 load 2.87 3.69 4.25 1/7918 2262862
run 2 M1 triv start 2026-12-20T01:02:05+01:00 load 2.87 3.69 4.25 1/7915 2262867
run 2 M1 triv end 2026-12-20T01:03:51+01:00 rc 0 load 4.69 4.03 4.31 1/7901 2268110
run 3 M2 triv start 2026-12-20T01:04:21+01:00 load 3.29 3.75 4.20 1/7943 2269009
run 3 M2 triv end 2026-12-20T01:06:06+01:00 rc 0 load 3.27 3.60 4.10 1/7899 2274146
run 4 A triv start 2026-12-20T01:06:06+01:00 load 3.27 3.60 4.10 5/7899 2274151
run 4 A triv end 2026-12-20T01:07:52+01:00 rc 0 load 3.94 3.59 4.03 3/7864 2279338
run 5 A triv start 2026-12-20T01:07:52+01:00 load 3.94 3.59 4.03 3/7864 2279343
run 5 A triv end 2026-12-20T01:09:37+01:00 rc 0 load 4.49 3.88 4.09 2/8703 2295206
run 6 M2 triv start 2026-12-20T01:10:07+01:00 load 2.99 3.57 3.98 1/8668 2295974
run 6 M2 triv end 2026-12-20T01:11:51+01:00 rc 0 load 3.87 3.74 4.00 3/7851 2300752
run 7 M1 triv start 2026-12-20T01:11:51+01:00 load 3.87 3.74 4.00 5/7851 2300757
run 7 M1 triv end 2026-12-20T01:13:35+01:00 rc 0 load 2.78 3.43 3.86 2/7868 2304759
run 8 B0 triv start 2026-12-20T01:13:35+01:00 load 2.78 3.43 3.86 1/7868 2304764
run 8 B0 triv end 2026-12-20T01:15:20+01:00 rc 0 load 3.66 3.67 3.91 1/8143 2318110
run 9 B0 triv start 2026-12-20T01:15:20+01:00 load 3.66 3.67 3.91 2/8143 2318115
run 9 B0 triv end 2026-12-20T01:17:04+01:00 rc 0 load 3.81 3.92 3.98 2/7881 2322504
run 10 M1 triv start 2026-12-20T01:17:04+01:00 load 3.81 3.92 3.98 2/7881 2322509
run 10 M1 triv end 2026-12-20T01:18:48+01:00 rc 0 load 4.30 4.05 4.02 2/8132 2331340
run 11 M2 triv start 2026-12-20T01:19:18+01:00 load 3.02 3.75 3.92 1/8167 2331919
run 11 M2 triv end 2026-12-20T01:21:02+01:00 rc 0 load 2.60 3.41 3.78 4/7878 2336067
run 12 A triv start 2026-12-20T01:21:02+01:00 load 2.60 3.41 3.78 2/7878 2336072
run 12 A triv end 2026-12-20T01:22:47+01:00 rc 0 load 3.17 3.28 3.69 4/8111 2343811
run 13 B0 quad start 2026-12-20T01:22:47+01:00 load 3.17 3.28 3.69 3/8111 2343816
run 13 B0 quad end 2026-12-20T01:23:54+01:00 rc 0 load 4.10 3.52 3.74 1/8423 2350820
run 14 A quad start 2026-12-20T01:24:24+01:00 load 3.76 3.52 3.73 1/8475 2357343
run 14 A quad end 2026-12-20T01:25:31+01:00 rc 0 load 4.54 3.76 3.80 2/8413 2386454
run 15 A quad start 2026-12-20T01:26:01+01:00 load 2.94 3.44 3.69 2/8156 2387241
run 15 A quad end 2026-12-20T01:27:08+01:00 rc 0 load 3.93 3.68 3.76 3/7879 2415101
run 16 B0 quad start 2026-12-20T01:27:08+01:00 load 3.93 3.68 3.76 1/7879 2415106
run 16 B0 quad end 2026-12-20T01:28:15+01:00 rc 0 load 4.29 3.80 3.79 6/8452 2425589
run 17 B0 quad start 2026-12-20T01:28:45+01:00 load 3.02 3.54 3.71 2/8368 2431897
run 17 B0 quad end 2026-12-20T01:29:53+01:00 rc 0 load 4.02 3.79 3.78 3/8666 2448727
run 18 A quad start 2026-12-20T01:30:23+01:00 load 2.83 3.52 3.69 1/8178 2449630
run 18 A quad end 2026-12-20T01:31:30+01:00 rc 0 load 3.95 3.63 3.71 2/8447 2476522
DONE
```
