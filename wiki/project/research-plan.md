# Research Plan

> Sources: Project owner, 2026-12-02
> Raw: none (project brief)

## Overview

Goal: study concurrency with the Reactor model and deterministic systems, and implement it in
Scala 3. Phase 1 (literature and code research) is done. Phase 2 (first Scala 3 prototype) waits
for decisions by the project owner.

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

Listed in full in [Scala Design Options](scala-design-options.md). The most important:

1. Must reaction bodies be pure, or is mutable reactor state allowed?
2. Is cats-effect allowed in the core, or only at the physical-time boundary?
3. Are federated execution and mutations in scope for the first prototype?
4. Is the target JVM only, or also Scala.js and Scala Native?

## Next steps

1. Owner answers the open decisions.
2. Build a single-threaded reference scheduler in Scala 3 (tags, event queue, levels).
3. Add a pure reference interpreter as a test oracle and a seed-based determinism test.

## See Also

- [Scala Project Setup](../scala/project-setup.md)
- [How to Ingest a YouTube Talk](../skills/ingest-youtube-talk.md)
- [Build Tool Decision](build-tool-decision.md)
