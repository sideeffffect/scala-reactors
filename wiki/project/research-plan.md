# Research Plan

> Sources: Project owner, 2026-12-02
> Raw: none (project brief)

## Overview

Goal: study concurrency with the Reactor model and deterministic systems, and implement it in
Scala 3. Phase 1 (literature and code research) is done. Phase 2 (first Scala 3 implementation:
runtime plus Lingua Franca tools) is done; see [Runtime Implementation](runtime-implementation.md)
and [LF Tools](lf-tools.md).

## Seed sources

- Talk: <https://www.youtube.com/watch?v=25x0UuSCKuU>, Edward A. Lee, "Deterministic Concurrency",
  ICFP 2026. Ingested: [Determinism as a Model Property](../determinism/determinism-as-model-property.md).
- Talk: <https://www.youtube.com/watch?v=SebmjYDu86U>, Marten Lohstroh, dissertation talk, 2020.
  Ingested: [Deterministic Coordination Layer](../reactors/deterministic-coordination-layer.md).

## Status

- 2026-12-02: repository and wiki initialized.
- 2026-12-02: deep research done. 41 articles, 117 raw sources. Areas covered:
  - the model and LF: [Reactor Model](../reactors/reactor-model.md),
    [Lingua Franca](../reactors/lingua-franca.md);
  - theory: [Deterministic Concurrency](../determinism/deterministic-concurrency.md),
    [Logical Time](../determinism/logical-time.md),
    [Reactor Papers](../determinism/reactor-papers.md);
  - runtimes: [Reactor Runtimes](../scheduling/reactor-runtimes.md),
    [LF Schedulers](../scheduling/lf-schedulers.md),
    [LF Performance](../scheduling/lf-performance.md);
  - distribution: [Federated Execution](../scheduling/federated-execution.md),
    [CAL Theorem](../determinism/cal-theorem.md);
  - other models: [Models of Computation](../concurrency/models-of-computation.md);
  - Scala/JVM: [JVM Reactor Landscape](../scala/jvm-reactor-landscape.md),
    [Scala Design Options](scala-design-options.md).
- 2026-12-02: build migrated from sbt to Scala CLI ([Build Tool Decision](build-tool-decision.md)).
- 2026-12-02: determinate vs deterministic research: 49 raw sources, 3 new articles
  ([Determinate vs Deterministic](../determinism/determinate-vs-deterministic.md),
  [Classic Determinacy Theory](../determinism/classic-determinacy-theory.md),
  [Deterministic Parallel Programming](../concurrency/deterministic-parallel-programming.md)).
  Total: 45 articles, 166 raw sources.
- 2026-12-02: owner answered the design questions ([Owner Answers](scala-design-options.md)).
  Build switched to Mill. Implemented: runtime (`core`), LF parser and formatter (`lfsyntax`),
  validator, LF→Scala and Scala→LF generators, diagrams (`lf`), CLIs `lfs-typelevel` and `lfs-zio` (`lfs-*`), examples.
  The parser and formatter pass all 1304 files of the LF test corpus.
- 2026-12-02: modules moved under `modules/` and split by stack (owner request): shared `core`
  (effect-free engine) and `lfsyntax`; `runtime-typelevel` + `lfparser-typelevel` (cats-effect,
  fs2, cats-parse); `runtime-zio` + `lfparser-zio` (zio-blocks, hand-written parser);
  `crosscheck` compares them ([Runtime Implementation](runtime-implementation.md),
  [LF Tools](lf-tools.md), [ZIO Blocks](../scala/zio-blocks.md)).

## Key findings (2026-12-02)

1. No LF reactor runtime and no LF code-generator target exists on the JVM.
   A Scala 3 runtime is new work.
2. A code generator is not necessary. reactor-cpp, reactor-ts and Xronos build the reaction graph
   and its levels at assembly time ([Embedded Reactor APIs](../scheduling/embedded-reactor-apis.md)).
3. All fast runtimes use the same scheduler shape: levels plus a barrier per tag.
4. Determinism has two proofs: a fixed point
   ([Fixed-Point Semantics](../determinism/fixed-point-semantics.md)) and a Lean mechanization
   ([Formal Verification](../determinism/formal-verification-of-reactors.md)).
   The Lean proof can become a property test: adjacent independent reactions can swap.
5. cats-effect `TestControl` replays from a seed, but its order is random. A test can run a reactor
   runtime under many seeds and require the same trace
   ([TestControl](../scala/cats-effect-testcontrol.md)).
6. "Determinate" (same inputs, same observable outputs) and "deterministic" in the strict sense
   (also a unique internal execution) are different. LF promises determinacy of tagged values;
   its parallel scheduler does not fix one schedule (thread and interleaving order change
   between runs). Conjecture: the (tag, reaction, inputs, outputs) trace is still unique, which is
   internal determinism at reaction granularity. The Scala runtime must state its
   observer (equivalence) explicitly. Repeatable tests can come from a determinate model or
   from a fixed schedule; only the first is a semantics
   ([Determinate vs Deterministic](../determinism/determinate-vs-deterministic.md)).

## Open decisions for the project owner

Answered on 2026-12-02 (see [Owner Answers](scala-design-options.md)). Still open: Scala.js and
Scala Native, federation, mutations, capture-checked handles, performance target.

## Next steps

1. Seed-based determinism test: run examples under many `TestControl` seeds with `workers > 1`
   and require the same trace.
2. Run the validator over the Scala-relevant part of the LF corpus; port C tests to `target Scala`.
3. Benchmarks (Savina subset) against reactor-cpp numbers in [LF Performance](../scheduling/lf-performance.md).
4. Open questions in [LF Tools](lf-tools.md) and [Runtime Implementation](runtime-implementation.md).

## See Also

- [Runtime Implementation](runtime-implementation.md)
- [LF Tools](lf-tools.md)
- [Scala Project Setup](../scala/project-setup.md)
- [How to Ingest a YouTube Talk](../skills/ingest-youtube-talk.md)
- [Build Tool Decision](build-tool-decision.md)
