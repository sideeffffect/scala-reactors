# Architecture Decision Records

> Sources: Project owner, 2026-12-30; Martin Fowler, 2026-03-24; adr.github.io (living); architecture-decision-record.github.io (living); Wikipedia, Architectural decision, 2026-12-04; Wikipedia, Architecturally significant requirements, 2026-04-23
> Raw: [Fowler](../../raw/software-architecture/2026-03-24-fowler-architecture-decision-record.md); [adr.github.io](../../raw/software-architecture/adr-github-io.md); [architecture-decision-record site](../../raw/software-architecture/architecture-decision-record-site.md); [Architectural decision](../../raw/software-architecture/2026-12-04-wikipedia-architectural-decision.md); [Architecturally significant requirements](../../raw/software-architecture/2026-04-23-wikipedia-architecturally-significant-requirements.md)

## Overview

Decision (project owner, 2026-12-30): significant decisions are recorded as ADRs in
[`docs/adr/`](../../docs/adr/README.md). The feature documents under `features/` do **not** become
ADRs. An ADR captures one decision with its context, alternatives and consequences.

## Why feature documents are not ADRs

| | Feature document | ADR |
|---|---|---|
| Question | How does it work now? | Why did we choose this? |
| Scope | one feature, often many choices | one decision |
| Change | edited together with the spec and the scenarios | not edited; superseded by a new ADR |
| Length | 85 to 397 lines (2026-12-30) | about one page |

The change rule is the conflict. A feature document must follow the code (1:1:1 rule, see
[Allium Features](allium-features.md)). An accepted ADR stays as it is.

## What the sources say

- **Fowler**: one short document per decision, numbered, in the source repository; status proposed,
  accepted or superseded; the most important part first; list the serious alternatives.
- **adr.github.io**: a decision is significant when it addresses an architecturally significant
  requirement (ASR): one with a measurable effect on architecture and quality.
- **Wikipedia (ASR)**: such requirements can be functional or not; signs are high business value or
  technical risk.
- **Disagreement on change**: Fowler and Wikipedia keep the record unchanged and write a new one.
  The architecture-decision-record site also says this, but reports that "living" records with
  dated additions worked better for its teams. We follow Fowler: git and the wiki already hold the
  living text.

## How this project uses them

- The filter: a measurable effect on the whole system, costly to reverse, or a large deviation from
  Lingua Franca. Most items of "Deviations from upstream" are details and stay in the document.
- The ADR owns the reason. Wiki articles keep the research, probes, benchmarks and history, and
  link to the ADR.
- The first six ADRs (2026-12-30) are retrospective: they were written from decisions that the wiki
  had recorded. The reason for two library families was missing; the owner gave it on 2026-12-30
  ([ADR 0002](../../docs/adr/0002-one-engine-two-library-families.md)).
- [ADR 0007](../../docs/adr/0007-let-the-resource-own-running-work.md) (2027-01-02, PR #15) is the
  first one written when the decision was made: the `Resource` owns running work, the handle only
  waits for its end.

## Gotchas

- A file can be missing from git without a warning. `0001-build-with-mill.md` matched `*-build-*` in
  the owner's global gitignore, so `git add -A` skipped it: the local lint passed and CI failed with
  "broken link" (2026-12-30). Hence the name `0001-use-mill.md`. Check new files with
  `git status --short --ignored`.

## See Also

- [Allium Features](allium-features.md)
- [Build Tool Decision](build-tool-decision.md)
- [Runtime Implementation](runtime-implementation.md)
- [Deterministic Supervision](deterministic-supervision.md)
- [Functional DSL and Model](functional-dsl-proposal.md)
- [Functional DSL with a Capability Layer](functional-capability-layer.md)
