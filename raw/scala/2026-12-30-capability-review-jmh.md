# JMH: review of the capability layer, before and after

> Source: first-hand JMH runs on scala-reactors, commit `085c3c9` (old) and `c62c831` (new), both on 3.11.0-RC1-bin-20261230-043d705-NIGHTLY; JMH 1.37; OpenJDK 21; 16 cores; load average 4 to 7 (other sessions)
> Collected: 2026-12-30
> Published: 2026-12-30

Command: `./mill bench.runJmh -f 2 -wi 3 -w 1 -i 6 -r 1 -p shape=<shape> '<Bench>.zio$'` (repeats: `-i 8`, interleaved new, old, new, old). ms/op:

| Benchmark | Shape | Old | New |
|---|---|---|---|
| ReactionBench.zio | fan | 53.364 ± 1.559 | 54.756 ± 2.892 |
| QuadBench.zio | quad | 14.431 ± 0.301 | 15.397 ± 1.286 |
| QuadBench.zio | quadW4 | 4.833 ± 0.618 | 5.117 ± 0.799 |
| ReactionBench.zio | chain, run 1 | 68.942 ± 4.653 | 85.672 ± 21.027 |
| ReactionBench.zio | chain, run 2 | 73.999 ± 8.943 | 67.417 ± 2.328 |
| ReactionBench.zio | chain, run 3 | 73.360 ± 12.964 | 83.190 ± 20.238 |

Typelevel and BodyBench were not run.
