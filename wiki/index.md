# Knowledge Base Index

## project

Research plan, decisions, open questions and status.

| Article | Summary | Updated |
|---------|---------|---------|
| [Research Plan](project/research-plan.md) | Goal, seed talks, status (phase 2 implemented), key findings, open decisions, next steps | 2026-12-03 |
| [Scala 3 Reactor Runtime: Design Options](project/scala-design-options.md) | Four architecture options with API sketches, trade-offs, recommendation, owner answers | 2026-12-29 |
| [Build Tool Decision](project/build-tool-decision.md) | sbt → Scala CLI → Mill 1.4.0 (current); never sbt; why | 2026-12-03 |
| [Publishing to Maven Central](project/publishing.md) | `com.github.sideeffffect::reactors-*` on Central, Dynver version, snapshot guard, CI job; 0.1.0 waits for zio-blocks | 2026-12-29 |
| [Runtime Implementation](project/runtime-implementation.md) | The Scala 3 runtime as built: effect-free engine with Typelevel and zio-blocks drivers, shared contract and cross-check tests, functional DSL (immutable definitions, `Rec` state, pure bodies, `BodyTime.Virtual` cost instead of `sleep`), assembly, scheduler, actions, modes, watchdogs, enclaves (coordinator, races found, busy-wait fix, EOT scaling), parallel levels (spin-then-park) | 2026-12-29 |
| [Feature Review 2026-12](project/feature-review-2026-12.md) | Independent review of the 28 features vs papers, LF tests, reactor-c: 9 HIGH findings (tag overflow, defer clamp, mode sources, weak stop/physical/tardy tests, tag vs time in RTI spec, validator gaps), coverage-gate and determinism-test weaknesses | 2026-12-29 |
| [LF Tools](project/lf-tools.md) | Two LF parsers (cats-parse, hand-written; differential on 1304-file corpus), formatter (full grammar), validator, LF→Scala and Scala→LF generators, diagrams, `lfs` CLI, Scala target conventions (traits for inheritance, generics, banks), conformance suite, mutations, warning kinds and severities, `@allow`, pure LF bodies `(s, v) =>`, capability-typed output (builder, safe mode, main in its own file, footprint inference) | 2026-12-30 |
| [Deterministic Supervision](project/deterministic-supervision.md) | Faults (crash, deadline miss, watchdog expiry, tardy) as logical events; OTP-style restart/stop/escalate, one-for-one/all/rest, intensity in logical time, fallback mode; `@supervise`, `@deadline_fault`, `@maxwait`; Primary/Backup example; decisions, gotchas | 2026-12-29 |
| [Federation Implementation](project/federation-implementation.md) | Scala federations: `Federation`/`federate`/`link` (Codec, after, absentAfter, maxwait), frames and transports, decentralized and centralized (RTI, TAG/PTAG) coordination, tardy, stop consensus; PR #4 alignment; pull-on-demand horizons and NETs; decisions, gotchas | 2026-12-29 |
| [Allium Features: Spec, Document, Scenarios](project/allium-features.md) | Every feature 1:1:1 as Allium spec, Markdown doc, Gherkin scenarios on both families; 32 features (counts 827 obligations, 528 scenarios per family are for 001–028); owner answers, build (Family, AllSteps, FeatureRunner, CoverageGateSuite, @cross), bugs found, keepalive decision, multi-agent skill, gotchas | 2026-12-29 |
| [Feature Interplay](project/feature-interplay.md) | How mutations, supervision, enclaves, watchdogs and federation compose: interaction matrix with tests, restart restores declared structure, static enclave/federate edges, federate faults stop the federation, concurrency design (StructureLog, RW lock), ResilientFederation example (all features in LF and DSL), bugs, gotchas | 2026-12-29 |
| [Literature Examples](project/literature-examples.md) | `literature-zio`: 13 hand-written DSL examples from papers, handbook and playground, with READMEs and tests; not a feature; watchdog follows the paper (playground order wrong at `(expiration, 0)`), bully not federated (`link` lacks banks), cold-JVM warm-up and scaled times; migrated to the functional DSL (body time as a platform cost `Run.costs`, console output by the driver's watch, sources as values) | 2026-12-29 |
| [Fail on Warning, Allow per Site](project/fail-on-warning.md) | Owner decision 2026-12-19: every warning fails (runtime and all LF tools) unless allowed at its site (`@allow("id")`, DSL `.allowing(...)`); kebab ids; attributes on import/target; keepalive notice becomes info, unevaluated time an error; inventory of warning sites; stages A–C done; site = class + declaration index, unused only for the tool's kinds | 2026-12-29 |
| [Functional DSL and Model: Review and Proposal](project/functional-dsl-proposal.md) | Review 2026-12-22: declarations are hidden registration side effects (`reaction(...)` appends to `declBuf`; priority = call order), mutable builders, `inMode`, 12 `var`s in `Reactor`, undo machinery, pure form unused (6 of 531). Owner decisions D1–D9: explicit element lists, `Child` wrapper with `x(_.dbl)`, pure bodies `(S, View) => (S, Effects)` everywhere (LF too, no escape hatch), one structural `Selectable` state per reactor with abstract bounded `type S` (JMH: 31 ns vs 1278 ns reflective), `Rec.of` macro, elaboration to an immutable instance tree, big-bang migration; implemented in every module 2026-12-29 | 2026-12-29 |
| [Functional DSL: Migration Guide](project/functional-dsl-migration.md) | Every module migrated to the functional model (2026-12-29, all checks green): `Reactor` definition with listed elements, `Rec` state with `Rec.of` macro, pure `Reaction[S]` bodies and `Effects`, `Child`/`Bank`/`Federate`, `~>` connections, pure watchdogs, physical `Source` as data, `BodyTime.Virtual` cost replaces `sleep` (reactions and watchdog handlers, real or virtual clock; no impure test device left: costs, driver watch, real pre-body jitter `BodyTime.Jitter`; virtual clock sees maxwait wakes through `Platform.wakeAfter`); old-to-new recipes for every construct; kernel-only mutability (kernel types `private[reactors]`, `Elaborator` pure API, `modes: Vector[Mode[S]]`); integration lessons (`-Wsafe-init` with Cucumber glue, `LfExtra.State`); verification and open points | 2026-12-29 |
| [Functional DSL with a Capability Layer: Design](project/functional-capability-layer.md) | Owner decisions E1–E8 (2026-12-29): `reactors.cap` dropped; capture checking as the typed layer of the functional DSL (D5): elements are `SharedCapability`, builder `Reaction[S].on(..).effects(..)` gives the body capture set, `Effects^{effects}`, safe mode for all reactor code, `.state[F]` footprints for parallelism inside a reactor, kernel `caps.Mutable` + separation checking, `CanThrow` faults, `consume` children; prototype results and gaps G1–G6 (reach capabilities removed, capture-set inference widens); status of steps 2–2d and 5 (LF tools) | 2026-12-30 |
| [Safe Scala for scala-reactors](project/safe-scala-for-reactors.md) | History of the safe DSL (the `Ctx[-E]` DSL it describes was replaced by `reactors.cap` on 2026-12-19). Safe mode, capture and separation checking applied to the DSL: misuse table, layers 0–5, experiments; since 2026-12-08 the core DSL is the safe DSL (typed `Ctx[-E]` effects, `BodyCheck` on all builders, opt-in physical time, `@assumeSafe` entry points, generated LF code in safe mode; module `safe` deleted); typed connections (value type, direction, level); typed mutation effects (first `Needs[-K]`/`Precise`, now the `MutCtx` capability); immutable messages (`take`, `give`, separation checking); checked exceptions (`.throws[X]`, `CanThrow`, supervision required); context escape closed in `BodyCheck` (context never a value, no thread hand-off), watchdog handlers get `ClockCtx`; owner decisions; effect capabilities `uses[Io]`/`uses[Rng]` and replay of pure reactions (035; feature numbers 034 and 035 since the merge with 033 warnings) | 2026-12-19 |
| [Capability Redesign](project/capability-redesign.md) | Owner decisions 2026-12-19: ports, state, banks as capabilities in core; pinned nightly; par combinator; plan in 5 phases; phase 1 (nightly), 2a (`reactors.cap` DSL), 2b (split views, banks, `par`, level-parallel, mutations, freeze) 3 (port of all users, old DSL and `capports` deleted) 4 (features 1:1:1, no new feature number) and 5 (JMH before/after report) done: all phases done | 2026-12-20 |

## reactors

The Reactor model, Lingua Franca, reactions, ports, actions, timers.

| Article | Summary | Updated |
|---------|---------|---------|
| [Reactor Model](reactors/reactor-model.md) | Core model: components, reaction triggers/sources/effects, tags, one-tag execution, ports, startup/shutdown/termination | 2026-12-06 |
| [Actions and Timers](reactors/actions-and-timers.md) | Timers, logical and physical actions, exact tag rules: min_delay, min_spacing, defer/drop/replace/update policies | 2026-12-06 |
| [Action Collision Semantics](reactors/action-collision-semantics.md) | Two events of one action at one tag: thesis Algorithm 2 vs handbook vs reactor-c/uc/cpp/ts/rs code; cross-target experiment; decision: pile-up | 2026-12-06 |
| [Precedence Graph](reactors/precedence-graph.md) | Reaction precedence edges, levels (Kahn), causality-loop detection and fixes, deadline inference; Scala port DAG | 2026-12-06 |
| [Lingua Franca](reactors/lingua-franca.md) | LF language and tools: grammar, target status (no JVM target), lfc/lfd/lff, VS Code, examples | 2026-12-02 |
| [LF Advanced Features](reactors/lf-advanced-features.md) | after/physical connections, deadlines, modes, multiports/banks, generics, maxwait/tardy, watchdogs, enclaves, lf_async/lf_await, mutations | 2026-12-29 |
| [Reactors as a Deterministic Coordination Layer](reactors/deterministic-coordination-layer.md) | Lohstroh 2020 dissertation talk: semantics, deadlines/EDF, level + chain ID, Savina vs Akka, federation, mutations | 2026-12-02 |
| [Mutations in the Scala Runtime](reactors/mutations.md) | Pure `Mutation` values (create/delete/connect/disconnect), thesis priorities (L7), apply after the level, reassemble and remap by identity, incremental levels on a reaction+port DAG with property tests, declaration rule, DynamicBank, LF `mutation` syntax, Sieve/ActorCreation, gotchas, rejected alternatives | 2026-12-29 |

## determinism

Deterministic concurrency, logical vs physical time, causality, formal semantics.

| Article | Summary | Updated |
|---------|---------|---------|
| [Deterministic Concurrency](determinism/deterministic-concurrency.md) | Lee's definition of determinism, why threads and actors are nondeterministic, reactor rules, proofs, conditions, critique | 2026-12-02 |
| [Determinate vs Deterministic](determinism/determinate-vs-deterministic.md) | Two notions (I/O determinacy vs unique internal execution), Lu & Scott degrees, who uses which word, Lee's one-word view, Hewitt's indeterminacy, meaning for a reactor runtime | 2026-12-02 |
| [Classic Determinacy Theory](determinism/classic-determinacy-theory.md) | Karp–Miller, Van Horn, Patil, Kahn, Kahn–MacQueen, Brock–Ackerman, Milner confluence, CSP refusals; composition lessons | 2026-12-02 |
| [Determinism as a Property of Models](determinism/determinism-as-model-property.md) | Lee ICFP 2026 talk: determinism is a model property; Reflex Game demo; performance claims; CAL/Spanner Q&A | 2026-12-02 |
| [Logical Time, Tags and Superdense Time](determinism/logical-time.md) | Logical vs physical time, tags (t, m), microsteps, multiple timelines, LET generalization, Zeno | 2026-12-06 |
| [Fixed-Point Semantics of Reactors](determinism/fixed-point-semantics.md) | Reactor network as one function on signals; Cantor metric, generalized ultrametric, causality-loop rejection | 2026-12-02 |
| [Reactor Formalization](determinism/reactor-formalization.md) | Formal reactor/reaction/action tuples, set/schedule/next algorithms; CyPhy 2019 vs thesis vs Lean | 2026-12-02 |
| [Formal Verification of Reactors](determinism/formal-verification-of-reactors.md) | Lean semantics with progress and determinism theorems; LF Verifier (UCLID5, Safety MTL) | 2026-12-06 |
| [CAL Theorem](determinism/cal-theorem.md) | Consistency, availability, latency: A = max(O, max(L − C)) in max-plus form, design method, LF mapping | 2026-12-02 |
| [Reactor and LF Papers](determinism/reactor-papers.md) | Annotated bibliography of reactor/LF papers by category, reading order, access notes | 2026-12-02 |
| [Reactor Theory: Gaps, Inconsistencies and Contradictions](determinism/reactor-theory-gaps.md) | [Archived] Where the reactor theory is incomplete (no proof covers deadlines/physical/modes/mutations/federation; observer of determinism), self-inconsistent (min_spacing 0, defer, modes order, maxwait default, keepalive), and where reactor-c/cpp/ts/rs/uc contradict the thesis and each other; this project's choices; open points | 2026-12-07 |

## concurrency

Actors, CSP, Kahn process networks, other models and their comparison.

| Article | Summary | Updated |
|---------|---------|---------|
| [Models of Computation Compared with Reactors](concurrency/models-of-computation.md) | Table of 13 models vs reactors; reactors are DE across tags and SR within a tag | 2026-12-02 |
| [Kahn Process Networks](concurrency/kahn-process-networks.md) | KPN rules (blocking read, no test for empty), continuous history functions, least fixed point, determinacy, boundedness, Brock–Ackerman limit, comparison with reactors | 2026-12-02 |
| [Actors vs Reactors](concurrency/actors-vs-reactors.md) | Hewitt/Agha actors, Pekko and Erlang guarantees, Rebeca/Timed Rebeca vs LF, concept mapping | 2026-12-02 |
| [Dynamism, Location Transparency and Supervision](concurrency/dynamism-location-supervision.md) | Why reactors limit actor-style spawning, location transparency and let-it-crash (static precedence graph, static upstream sets, failure as timing); mutation status in reactor-ts/cpp/c; substitutes: banks, modes, transient federates, watchdogs, tardy handlers | 2026-12-20 |
| [Synchronous Languages](concurrency/synchronous-languages.md) | Esterel, Lustre, Signal semantics and relation to reactors | 2026-12-02 |
| [Logical Execution Time (LET) and Giotto](concurrency/logical-execution-time.md) | Giotto, the LET principle, and how LF generalizes LET | 2026-12-02 |
| [Tagged Signal Model](concurrency/tagged-signal-model.md) | Lee/Sangiovanni-Vincentelli meta model, origin of the LF term "tag" | 2026-12-02 |
| [Reactors.IO (Prokopec) and Other "Reactors"](concurrency/reactors-io-prokopec.md) | Prokopec's Reactors.IO (typed channels, no logical time, nondeterministic); name clashes | 2026-12-02 |
| [Deterministic Parallel Programming](concurrency/deterministic-parallel-programming.md) | Internal vs external determinacy, determinacy races, DPJ, Kendo/DMP/CoreDet/dthreads, LVars quasi-determinism, Blelloch internal determinism | 2026-12-02 |
| [Deterministic Simulation Testing](concurrency/deterministic-simulation-testing.md) | FoundationDB, TigerBeetle VOPR, Antithesis, madsim, turmoil vs reactor determinism | 2026-12-02 |

## scheduling

Runtime schedulers, deadlines, real-time, distributed execution.

| Article | Summary | Updated |
|---------|---------|---------|
| [Reactor Runtimes Overview](scheduling/reactor-runtimes.md) | Architecture of all LF runtimes, comparison table, Python target, status 2026 | 2026-12-02 |
| [reactor-c Runtime](scheduling/reactor-c-runtime.md) | Data structures, main loop, packed deadline+level index, lf_async/lf_await, Python via GIL | 2026-12-02 |
| [reactor-cpp Runtime](scheduling/reactor-cpp-runtime.md) | C++ library: object model, assembly and levels, lock-free level scheduler | 2026-12-02 |
| [reactor-rs Runtime](scheduling/reactor-rs-runtime.md) | Typed borrowed ports, reaction plans, per-level fork/merge of context with rayon | 2026-12-02 |
| [reactor-ts Runtime](scheduling/reactor-ts-runtime.md) | addReaction with typed argument tuples, mutations, priorities, Node event loop | 2026-12-02 |
| [reactor-uc Runtime](scheduling/reactor-uc-runtime.md) | micro-LF: static memory, bitmap level queue, C-macro API, static-schedule interpreter | 2026-12-02 |
| [Capability Redesign Benchmarks](scheduling/capability-redesign-benchmarks.md) | Phase 5 JMH before/after (origin/main vs branch, midpoints 74e2bcf and 1447c2a): heavy bodies unchanged, trivial reactions up to ~16 % slower on zio-blocks (per-reaction wrapper work, not the nightly compiler), new `QuadBench` 3× on 4 workers, ~15 % typelevelVirtual slowdown refuted | 2026-12-20 |
| [Embedded Reactor APIs](scheduling/embedded-reactor-apis.md) | Reactors without a code generator (reactor-cpp, Xronos, reactor-ts, reactor-rs, reactor-uc); lessons for Scala | 2026-12-02 |
| [LF Schedulers](scheduling/lf-schedulers.md) | Reference algorithm, levels, EDF, NP/GEDF_NP/adaptive schedulers, chain IDs, PretVM | 2026-12-02 |
| [Level-Parallel Assembly from Declared Footprints](scheduling/level-parallel-footprints.md) | Phase 2b: reactions of one reactor share a level when their declared footprints are disjoint or they are in a `par` group; `Footprint` table, assembly steps, per-level proof, determinism argument (Capybara par), evidence and perf smoke (3.9x on 4 workers); JMH `QuadBench` 3× on 4 workers; E4 (2026-12-30): back on `.state[F]` footprints (`Access`, `Rec.merge`, LF deviation, property test parallel = serial) | 2026-12-30 |
| [LF Performance](scheduling/lf-performance.md) | Menard et al. Savina setup and results vs Akka/CAF; runtime optimizations; PretVM lag | 2026-12-02 |
| [Federated Execution](scheduling/federated-execution.md) | Federates, RTI, centralized (LTC/NET/TAG/PTAG) and decentralized (maxwait, tardy) coordination, clock sync, Xronos | 2026-12-02 |
| [Maxwait Coordination Patterns](scheduling/maxwait-patterns.md) | maxwait/absent_after/after expressing Chandy-Misra, CRDTs, optimistic execution, LET, pub/sub, RPC | 2026-12-02 |
| [PTIDES and Spanner](scheduling/ptides.md) | PTIDES safe-to-process rule, Spanner TrueTime and commit wait, mapping to LF | 2026-12-02 |
| [Parallel Discrete-Event Simulation](scheduling/parallel-discrete-event-simulation.md) | Lamport clocks, Chandy-Misra-Bryant, Time Warp, HLA, where LF sits | 2026-12-02 |

## scala

Scala 3 skills, library APIs, idioms and gotchas.

| Article | Summary | Updated |
|---------|---------|---------|
| [Scala Project Setup](scala/project-setup.md) | Mill modules under modules/ (shared core/lfsyntax, typelevel and zio-blocks runtimes and parsers, crosscheck, literature-zio), versions (pinned Scala nightly, how to bump), flags, commands, CI, Mill gotchas | 2026-12-29 |
| [cats-parse Gotchas](scala/cats-parse-gotchas.md) | Backtracking, `~` vs `*>` precedence, error offsets, LF time ambiguity, corpus testing skill | 2026-12-06 |
| [Tpolecat Scalac Options](scala/tpolecat-scalac-options.md) | sbt-tpolecat ported to Mill (`tpolecat.mill`, scalac-options 0.1.11): modes by `MILL_TPOLECAT_*`, option sets, console excludes, `-Wsafe-init` extra; fixes for `-Wnonunit-statement`/`-Wvalue-discard` (`this.type`, `: Unit`, `val _ =`, `locked[Unit]`) | 2026-12-29 |
| [Scala Implementation Gotchas](scala/implementation-gotchas.md) | Macros (val names, source capture of closures/constants), name clashes, trait initialization order, unused context bounds, eager IO, blocking reactions vs IO.sleep timers (maxwait wakes via `Platform.wakeAfter`), race hunting, JVM warm-up (first tag 31 ms late cold; warm up each program), `-Wsafe-init` with Cucumber glue, silent zero cost on a wrong fqn | 2026-12-29 |
| [ZIO Blocks](scala/zio-blocks.md) | zio-blocks (snapshot 0.0.58+20-8bbf3635; snapshots repo) async/scope/streams: next- artifacts and -experimental, eager Async, inline nested wake on commonPool (starvation, swallowed StackOverflowError; upstream issue #2039, PRs #2041 (NonFatal, merged), #2040 (stacked fix, merged; in 0.0.57, `later` hop removed) and #2057 (fatal swallowed by outer catch-all, merged)), eager `ensuring` finalizer (no bug), 3.10.1 `Catching Throwable` from inline methods (#2064, #2065 merged, `-Wconf` removed), DCA unused param (1.4.1 crashes; 1.4.2 via zio-blocks #2095, no pin, no `-Wconf`), Unscoped, macro warnings, parser options (no parser module; zio-parser needs ZIO core) | 2026-12-19 |
| [JVM Reactor Landscape](scala/jvm-reactor-landscape.md) | No JVM LF runtime/target exists; Akka/Pekko, cats-effect, fs2, ZIO, Gears and their test kits | 2026-12-02 |
| [Cats Effect TestControl](scala/cats-effect-testcontrol.md) | Virtual time, seeded random fiber order, API, gotchas, use for a reactor runtime | 2026-12-02 |
| [Scala 3 Features for a Reactor DSL](scala/scala3-features-for-reactor-dsl.md) | Opaque types, match types/Tuple.Map, named tuples, context functions, capture checking, macros; tested on 3.10.1 | 2026-12-29 |
| [Safe Mode, Capture Checking and Related Safety Features](scala/safe-mode-and-capture-checking.md) | `language.experimental.safe` (3.8.3+): rules, `@assumeSafe`/`@rejectSafe`, SafeRefs (Random/java.time allowed), static-only check, `-experimental` contagion; cc syntax 2026 (`any`, `fresh`, no reach caps); separation checking; stable lints; versions and nightly; gotchas (inline params not cc-checked, implicit references, `caps.Pure`, pure body types, eta-expanded proxies); making a library safe-callable (top-level defs in a safe-mode file, companions, `Array` args, `Vector` refinement quirk) | 2026-12-19 |
| [Capture-Checking Compiler Issues and Upstream Status](scala/capture-checking-compiler-issues.md) | Register of capture/separation-checking bugs and gaps hit by the capability redesign: regressions without upstream issue (Q6 intersection escape, by-name block read-only), intended changes (#27643 inline checked, #27775 curried literals), open gaps with scala/scala3 links (P7b #26679, F2 #26586, F6 #22613, F7 #27533, phase 3 P3-F8–F16 related #27566, #26586, #24014, #26614, ...; phase 4 P4-F1 #27565 named argument lifted to a val, P4-F2 class-body match; step 2 S2-1–S2-8: `caps.fresh` factory results, default-argument roots #27561, `Vector[Child[?]]`; step 3a S3-1: separation checking poisons Array signatures of later cc-only files, by file order; step 5 S5-1–S5-5: member vs extension selector, pure views not tracked, safe mode and `AssertionError`), workarounds, recheck procedure; owner rule: document only, do not file | 2026-12-30 |
| [The Capability DSL (`reactors.cap`)](scala/capability-dsl.md) | The only DSL since phase 3 (2026-12-19; package kept, static vs dynamic reactions, connection level at assembly, time aliases P3-F16). Phase 2a: elements as `Mutable` capabilities, builder with explicit capture set (triggers/sources/reads `.rd`, effects/writes full), per-reaction state with owner type, `Context[K]` contexts (Logical/Clock/Physical markers), `Uses[Io/Rng]`, `throws`, modes as statements, watchdogs, deadlines; why one parameter per context (intersection escape hole, capability type args); determinism split safe mode vs BodyCheck; misuse→error table; tests on both runtimes; phase 2b: split views, banks, `par`, mutations with `Mut`/consume, `Program.of` freeze, limits F1–F7 with upstream links; context-kind message names the kind | 2026-12-20 |
| [Ports as Capabilities](scala/ports-as-capabilities.md) | Historical: research prototype `capports` (became `reactors.cap`; module deleted 2026-12-19): ports/actions/timers as `Mutable` capabilities, body capture set = declared effects (`.rd` for triggers/sources), builder with explicit capture-set args (inferred `C^` widens: unsound), state via reactor `local`; verdicts per question (partial go), side-by-side with core, errors, cost (~20% less CPU), runs on core engine; nightly 3.11 status (own methods, banks, inferred sets still open); not a feature (no Allium), migration sketch, gotchas | 2026-12-19 |
| [Separation Checking in the Engine](scala/engine-separation-checking.md) | `caps.Mutable`/`update def` in the engine (Dag, LevelPool, Engine): what 3.10.1 checks and what not; patterns (shared-only callbacks, effects as data, capset variable for stored views, inline lock helper); gotchas; escape hatches; counts; nightly 3.11: ported (contexts get a `Scheduler^{}` view, 62 update defs, index lambdas, typed `locked`), read-only lambdas fixed; step 3a (2026-12-30): re-applied to the functional-DSL kernel, all of `core` separation-checked (S3-1), FederateLink and Rti checked | 2026-12-30 |

## skills

Repeatable procedures.

| Article | Summary | Updated |
|---------|---------|---------|
| [Skill: Deflake Real-Time Scenarios](skills/deflake-real-time-scenarios.md) | Loop one scenario under CPU load (temporary Cucumber loop suite, `yes` burners, cold first run counts), find the physical race, replace margins with latches/logical order, progress or recorded-time oracles, tag-anchored test transport, derive kept margins; 14 cases from 003–023; 016/017/019 flakes closed; 019 fast-mode stop-consensus race = reactor-c counteroffer, rule `StopTagFollowsSourceProgress`; loaded loop of 013/014/015/019 (2026-12-29) | 2026-12-29 |
| [Skill: Ingest a YouTube Talk](skills/ingest-youtube-talk.md) | yt-dlp json3 procedure and scripts to get a clean timestamped transcript; gotchas | 2026-12-02 |
| [Skill: Property-Based Testing](skills/property-based-testing.md) | Model-based, metamorphic, differential and fuzz tests (ScalaCheck): random multi-reaction networks vs reference simulator, actions and min_spacing model, banks, modes, scheduler seeds, shrinking, AST round trip; 3 bugs found, test-model errors, gotchas | 2026-12-06 |
| [Skill: Share a Scala Reproducer](skills/share-scala-repro.md) | scala-cli repro plus Scastie snippet via the REST API (`/api/save` JSON shape, checking the run, 30 s limit, sys.exit trap, Scala-CLI timeout) | 2026-12-02 |
