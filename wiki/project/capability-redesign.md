# Capability Redesign: Ports as Capabilities in Core

> Sources: owner interview, 2026-12-19; System Capybara (Xu, Bračevac, Pham, Zhao, Odersky; arXiv 2607.09383), 2026-07-10; Scala 3 nightly reference, capture checking, 2026-12-18; first-hand nightly compiler probes (`cc/nightly-probes`, 0ee81ab), 2026-12-19; port of the project to the nightly (phase 1), 2026-12-19; port of all users and deletion of the old DSL (phase 3), 2026-12-19; JMH before/after (phase 5), 2026-12-20
> Raw: [Phase 5 JMH](../../raw/scala/2026-12-20-phase5-jmh-before-after.md); [Phase 3 port](../../raw/scala/2026-12-19-phase3-port.md); [Phase 2a cap DSL probes](../../raw/scala/2026-12-19-phase2a-cap-dsl.md); [Port of core to the nightly](../../raw/scala/2026-12-19-nightly-port-of-core.md); [System Capybara (full)](../../raw/scala/2026-12-19-arxiv-2607-09383-system-capybara.md); [Nightly cc index](../../raw/scala/2026-12-19-nightly-cc-index.md); [Changes since 3.10.1](../../raw/scala/2026-12-19-nightly-cc-changes-since-3.10.1.md); [Nightly version](../../raw/scala/2026-12-19-nightly-cc-compiler-version.md); [Capybara PR 22218](../../raw/scala/2026-12-19-project-capybara-scala3-pr-22218.md); [Scoped capabilities](../../raw/scala/2026-12-19-nightly-cc-scoped-capabilities.md)

## Overview

Decision record: ADR [0005 Check reactions with capture checking](../../docs/adr/0005-check-reactions-with-capture-checking.md).

> **Superseded 2026-12-29.** Phases 1–5 below were done, then replaced: `main`'s functional DSL (PR #10) became the only DSL, and capture checking is re-applied as its typed layer ([Functional DSL with a Capability Layer](functional-capability-layer.md)). Still valid: the pinned nightly (phase 1) and the compiler findings.

Owner decision (2026-12-19): go all in on capture checking, separation checking (System
Capybara) and safe mode. The [ports-as-capabilities prototype](../scala/ports-as-capabilities.md)
becomes the core DSL. The `Ctx[E]` phantom-type DSL of the
[safe DSL](safe-scala-for-reactors.md) is replaced, not kept beside it. All work lands in draft
PR #8 (https://github.com/sideeffffect/scala-reactors/pull/8).

Status (2026-12-20): **all five phases are done**. `reactors.cap` is the only DSL; the old DSL
and `modules/capports` are deleted; every feature is 1:1:1 again with the capability DSL
(phase 4); the JMH report (phase 5) is in
[Capability Redesign Benchmarks](../scheduling/capability-redesign-benchmarks.md): heavy bodies
unchanged, trivial reactions up to ~16 % slower on zio-blocks, level parallelism inside one
reactor 3× on 4 workers. PR #8 was merged into `main` on 2026-12-30 (a822fbe), after `reactors.cap` was replaced by the functional DSL with a capability layer ([Functional DSL with a Capability Layer](functional-capability-layer.md)).

## Owner decisions (interview 2026-12-19)

| Topic | Decision |
|---|---|
| Compiler | Pinned nightly (was `3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY`; since 2026-12-30 `20261230-043d705`, see [Project Setup](../scala/project-setup.md)); bump on purpose, one wiki note per bump |
| Old DSL | Replace it: one DSL; port examples, LF generator, `literature-zio`, features, both runtimes |
| Helpers (body cannot call its reactor's methods) | Companion-object helpers and pure function `val`s; the LF generator moves LF methods there |
| Delivery | Everything in PR #8 |
| Run-time checks | Drop every run-time check that the type system or the assembly check proves; keep only for dynamic code (`dynamicReaction`, `connectDynamic`, `Mut.deleteChild`) |
| Parallelism | Level-parallel engine (footprints separate, assembly-proved) **and** a typed `par` combinator for users (compile-time separation) |
| State | Declared per reaction (`reads(s)`, `writes(s)`): read-only vs write checked by the compiler. Deviation from LF, argued in docs |
| LF state declarations | The generator infers them from the body (as for `Io.`/`Rng.`); LF files stay upstream-compatible |
| Banks, multiports | Split views: each member is its own capability (Capybara disjoint splitting) |
| Mutations | `Mut` capability; created reactors are `fresh`; deleting a reactor `consume`s it |
| Performance | Report only (JMH before/after in the wiki), no gate |

## Design

1. **Elements are capabilities.** Ports, actions, timers and state cells extend `caps.Mutable`;
   reading is a normal method, writing an `update` method. Each is `fresh` per reactor, so two
   reactors never alias (Capybara roots).
2. **A reaction body is `(Context[K], Uses[U], CanThrow[X]) ?->{C} Unit`** (owner text: `Ctx ?->{C} Unit`). `C` is an explicit capture-set argument built from
   dependent builder parameters: triggers and sources as `.rd`, effects and `writes` state in
   full, `reads` state as `.rd`. Never inferred (inferred sets widen; probe e). An undeclared read
   or write is a capture-checking error; the `BodyCheck` read check goes.
3. **Determinism by construction.** Safe mode on all user code; `Io`, `Rng` and clocks are
   capability classifiers a body must declare; messages: `get` is read-only, `give` consumes.
4. **Assembly freezes the program.** `assemble` consumes the builder; the program graph is
   immutable afterwards.
5. **Parallel.** The engine runs one level's reactions in parallel; the assembly proves the
   footprints disjoint for the run-time graph. Users get a typed `par(a, b)` whose branches must
   have separate footprints (Capybara `par` rule, Theorem 5.7).
6. **Engine.** `Program`, `Coordinator`, `Scheduler` are `Mutable`; nested context classes are
   `update class`es (nightly).
7. **Split views for banks and multiports**: a group splits into disjoint member capabilities.

## Known compiler limits (nightly 2026-12-18)

Upstream status of every limit (issue and PR links, bugs vs intended changes): [Capture-Checking Compiler Issues](../scala/capture-checking-compiler-issues.md).

- A body cannot call a method of its own reactor → helpers in objects / function `val`s.
- `ws(i).out` is not a capability path → split views or `val w0 = ws(0)`.
- Phase 2b (F1–F7, [raw](../../raw/scala/2026-12-19-phase2b-cap-dsl.md)): separation errors
  only on a clean capture check; explicit capture-set arguments fail
  ([#26586](https://github.com/scala/scala3/issues/26586)); fields cannot be consumed in a class
  body; `def` results lose interference; one field of two instances overlaps; a `Mutable` type
  argument becomes `.rd` ([#22613](https://github.com/scala/scala3/issues/22613)); a second
  `consume def` passing `this` fails ([#27533](https://github.com/scala/scala3/issues/27533)).
- Inferred capture-set parameters widen silently → always explicit.
- Mutable message ports need explicit field types; `out.set(a)` of a local mutable array is not
  checked.
- `inline def` helpers that compiled on 3.10.1 fail on the nightly: inline arguments are now
  checked against the signature (give closure parameters explicit capture sets).
- A capability-typed type argument (`B[..., Ctx, ...]`) gets a fresh root and every body then
  captures `any`; `Ctx & Io` as a body parameter lets the context escape → one capability class
  with marker type arguments, one parameter per context
  ([Q6–Q8](../../raw/scala/2026-12-19-phase2a-cap-dsl.md)).
- `Mutable` fields are seen `.rd` inside a by-name declaration block → `inMode(m)` is a statement.
- A curried context-function body (`Ctx ?-> CanThrow[X] ?-> Unit`) and a closure for a match-type
  context parameter fail; phase 1 uses `(CtxOf[K, E] & Ctx[E], CanThrow[X]) ?-> Unit`
  ([P7–P8](../../raw/scala/2026-12-19-nightly-port-of-core.md)).
- A `SharedCapability` class (a context) cannot capture a `Mutable` object, not even `.rd`; the
  engine passes it a `Scheduler^{}` view ([P2](../../raw/scala/2026-12-19-nightly-port-of-core.md)).

## Plan (phases, each green before the next)

1. Compiler bump: pinned nightly, fix `core` (88 errors), all tests green. **Done 2026-12-19**
   ([port](../../raw/scala/2026-12-19-nightly-port-of-core.md)); `FederateLink.scala` stays unchecked.
2. New DSL core from the `capports` prototype (deleted in phase 3): elements, builders, contexts, state declarations, split views,
   `par`, classifiers; drop run-time checks the compiler proves.
   - **2a done 2026-12-19**: package `reactors.cap` beside the old DSL
     ([Capability DSL](../scala/capability-dsl.md)): elements, builders with explicit capture
     sets, per-reaction state, `Context[K]` contexts, `Uses[Io/Rng]`, `throws`, modes (statement
     form), watchdogs, deadlines, supervision, physical sources, `give`/`take`; runs on both
     runtimes. Contexts are separate parameters with marker type arguments: an intersection
     `Ctx & Io` lets the context escape, a type parameter for the context type breaks every body
     ([probes Q6–Q8](../../raw/scala/2026-12-19-phase2a-cap-dsl.md)).
   - **2b done 2026-12-19** ([Capability DSL, phase 2b](../scala/capability-dsl.md),
     [Level-Parallel Assembly](../scheduling/level-parallel-footprints.md)): multiports with
     `consume` split views (`split2..4`), non-generic banks with a macro selector and one view per
     port, `par` checked by separation checking (assembly backstop), level-parallel assembly from
     declared footprints (3.9x on 4 workers, same results on both runtimes), mutations with a `Mut`
     context and `Mut.delete(consume r)`, `Program.of(consume main)` freeze, per-access run-time
     checks skipped for static reactions. Compiler findings F1–F7 with upstream links in the
     [raw file](../../raw/scala/2026-12-19-phase2b-cap-dsl.md).
3. Port: LF generator (state inference, helpers to objects), examples, `literature-zio`, features
   steps, runtimes, crosscheck, bench. **Done 2026-12-19**
   ([raw](../../raw/scala/2026-12-19-phase3-port.md)):
   - step 1: the LF generator emits `reactors.cap` (state reads and writes inferred);
   - step 2: examples, runtimes, crosscheck, bench; module `library` (cap `DynamicBank`);
   - step 3: `literature-zio` and the hand-written programs;
   - step 4: all feature steps; every scenario keeps its expectation, or proves a compile error
     where the old one was a run-time error of a static access (002, 012, 014, 034, 035);
   - step 5: old DSL, `Ownership.scala`, `DynamicBank.scala` (core), the engine federation sugar
     and `modules/capports` deleted; specs and docs of 034 and 035 rewritten; 034
     `ConnectionLevelRejected` became an assembly check; watchdog-handler run-time checks removed.
   - Compiler findings P3-F8..P3-F16 in
     [Capture-Checking Compiler Issues](../scala/capture-checking-compiler-issues.md).
   - Relaxed priority edges: two static reactions of one reactor without shared declarations get
     one level; the edges still count for causality loops. Specified in phase 4 (004, 028).
4. Features 1:1:1. **Done 2026-12-20**
   ([raw](../../raw/scala/2026-12-19-phase4-features.md)): no new feature number; new rules in
   002 (state per reaction), 004 (relaxed edges, `par`, `LevelsAreSeparate`), 011 (split and bank
   views), 012 (static mutations, consume on delete), 014 (static watchdog use), 028 (traces
   under relaxed edges), 034 (federate connections, `Program.of` freeze, context kinds), 035
   (cast in safe mode). A rule that moved to compile time keeps its run-time form for dynamic
   code. Every Scala example of the feature documents compiles (`DocExamplesSuite`); generated-code
   examples equal the generator's output (`DocGeneratedExamplesSuite`). Status of the counts:
   [Allium Features](allium-features.md).
5. Bench report and wiki. **Done 2026-12-20**
   ([raw](../../raw/scala/2026-12-20-phase5-jmh-before-after.md),
   [Capability Redesign Benchmarks](../scheduling/capability-redesign-benchmarks.md)): origin/main
   vs HEAD with midpoints 74e2bcf and 1447c2a; new `QuadBench` (level parallelism inside one
   reactor); the ~15 % `typelevelVirtual` slowdown of 2026-12-19 is refuted.

## See Also

- [Capability Redesign Benchmarks](../scheduling/capability-redesign-benchmarks.md)
- [Capture-Checking Compiler Issues and Upstream Status](../scala/capture-checking-compiler-issues.md)
- [Capability DSL](../scala/capability-dsl.md)
- [Ports as Capabilities](../scala/ports-as-capabilities.md)
- [Engine Separation Checking](../scala/engine-separation-checking.md)
- [Level-Parallel Assembly](../scheduling/level-parallel-footprints.md)
- [Safe Scala for scala-reactors](safe-scala-for-reactors.md)
