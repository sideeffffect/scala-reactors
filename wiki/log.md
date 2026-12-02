# Wiki Log

## [2026-12-02] init | Wiki initialized
- Created raw/, wiki/index.md, wiki/log.md, scripts/wiki-lint.py.
- No sources ingested yet.

## [2026-12-02] learn | Research Plan

## [2026-12-02] learn | Scala Project Setup

## [2026-12-02] learn | Scala Project Setup (gotcha: package-only file under -Werror)

## [2026-12-02] lint | 0 issues found, 0 auto-fixed

## [2026-12-02] ingest | Determinism as a Property of Models (Lee, ICFP 2026)
- Also created: Fixed-Point Semantics of Reactors; Reactors as a Deterministic Coordination Layer; Skill: Ingest a YouTube Talk

## [2026-12-02] ingest | Reactor Model
- Also created: Actions and Timers; Precedence Graph; Lingua Franca; LF Advanced Features

## [2026-12-02] ingest | Deterministic Concurrency
- Also created: Logical Time, Tags and Superdense Time; Reactor Formalization; Formal Verification of Reactors; Reactor and LF Papers

## [2026-12-02] ingest | Reactor Runtimes Overview
- Also created: reactor-c/cpp/rs/ts/uc Runtime; Embedded Reactor APIs; LF Schedulers; LF Performance

## [2026-12-02] ingest | Federated Execution
- Also created: PTIDES and Spanner; Maxwait Coordination Patterns; Parallel Discrete-Event Simulation; CAL Theorem; Models of Computation Compared with Reactors; Actors vs Reactors; Synchronous Languages; Logical Execution Time; Tagged Signal Model

## [2026-12-02] ingest | JVM Reactor Landscape
- Also created: Reactors.IO (Prokopec); Deterministic Simulation Testing; Cats Effect TestControl; Scala 3 Features for a Reactor DSL; Scala 3 Reactor Runtime: Design Options

## [2026-12-02] learn | Research Plan
- Updated: Research Plan (phase 1 done, key findings, open decisions)
- Updated: Logical Time (microstep open question resolved from reactor-c source)
- Updated: Reactors as a Deterministic Coordination Layer (chain-ID open question: current reactor-c uses levels only)

## [2026-12-02] lint | 3 issues found, 3 fixed
- Fixed: 39 missing index entries; orphan "Skill: Ingest a YouTube Talk" (linked from Research Plan); 2 resolved open questions cross-linked.
- Checked: maxwait default (forever since reactor-c PR #583) is consistent in all articles; "no JVM target" is consistent.

## [2026-12-02] learn | Build Tool Decision
- Created: Build Tool Decision (Scala CLI now; Mill when Scala CLI is not enough; never back to sbt)
- Updated: Scala Project Setup (sbt to Scala CLI: project.scala, test scope, commands, CI)
- Updated: Scala 3 Reactor Runtime: Design Options (separate -experimental module is the Mill trigger)

## [2026-12-02] lint | 0 issues found
- Checked: no stale sbt instructions left in wiki (only history notes); new article indexed and linked from 2 articles.

## [2026-12-02] ingest | Determinate vs Deterministic
- Also created: Classic Determinacy Theory; Deterministic Parallel Programming
- Raw: 48 new sources in raw/determinism/ (classic theory, parallel programming, MoC/synchronous, Wikipedia, dictionaries)
- Updated: Deterministic Concurrency; Tagged Signal Model; Synchronous Languages; Actors vs Reactors; Deterministic Simulation Testing; Models of Computation; Research Plan

## [2026-12-02] lint | 3 issues found, 3 fixed
- Fixed: 3 raw sources not cited by any article (SHIM, Edwards & Tardieu receptive processes, Wikipedia actor arrival orderings) now cited in Determinate vs Deterministic.
- Fixed before commit: Lu & Scott containment was first written as a chain; corrected to Theorems 1–5 (Dataflow and SyncOrder incomparable).
- Checked: "determinate" in Tagged Signal Model now annotated as Lee's later "deterministic"; Lee's one-word view consistent across Deterministic Concurrency and the new article; all new articles have inbound links.
