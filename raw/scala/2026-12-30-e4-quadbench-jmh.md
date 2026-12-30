# E4 QuadBench: footprint parallelism on the functional DSL (JMH)

> Source: first-hand JMH run on scala-reactors, branch `pr8-kernel` at 5ffb060 plus the new `QuadBench.scala`/`QuadReactor.scala` (uncommitted at run time)
> Collected: 2026-12-30
> Published: 2026-12-30

## Setup

- Machine: 16 cores (`nproc`), Linux 6.8; load average 4.7 at start, 3.8 at end (other agents).
- JDK: `openjdk version "21.0.13.1" 2026-11-17` (Temurin, from Mill).
- Compiler: Scala `3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY`.
- Reactor `Quad(20000, footprints)`: 4 reactions on one timer (1 ns period), each about 20 µs of
  xorshift (`Busy.spin`), each with its own state field and output. Timeout 99 ns: 100 tags,
  400 reactions per op. `RunConfig(fast = true, trace = false)`.
- Shapes: `serial` = no `.state` (LF order, 4 levels), 4 workers; `quad` = `.state[F_i]`
  (1 level), 1 worker; `quadW4` = `.state[F_i]`, 4 workers.

## Command

```sh
./mill bench.runJmh -f 2 -wi 3 -w 1 -i 5 -r 1 -rf json -rff /tmp/k-scripts/quad1.json 'QuadBench'
```

## Output

```text
Benchmark                (shape)  Mode  Cnt   Score   Error  Units
QuadBench.typelevelReal   serial  avgt   10  15.170 ± 0.397  ms/op
QuadBench.typelevelReal     quad  avgt   10  15.071 ± 0.458  ms/op
QuadBench.typelevelReal   quadW4  avgt   10   5.151 ± 0.800  ms/op
QuadBench.zio             serial  avgt   10  14.228 ± 0.306  ms/op
QuadBench.zio               quad  avgt   10  14.139 ± 0.294  ms/op
QuadBench.zio             quadW4  avgt   10   4.467 ± 0.409  ms/op
```
