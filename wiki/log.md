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
- Raw: 49 new sources in raw/determinism/ (commit message says 48; 49 is correct) (classic theory, parallel programming, MoC/synchronous, Wikipedia, dictionaries)
- Updated: Deterministic Concurrency; Tagged Signal Model; Synchronous Languages; Actors vs Reactors; Deterministic Simulation Testing; Models of Computation; Research Plan

## [2026-12-02] lint | 3 issues found, 3 fixed
- Fixed: 3 raw sources not cited by any article (SHIM, Edwards & Tardieu receptive processes, Wikipedia actor arrival orderings) now cited in Determinate vs Deterministic.
- Fixed before commit: Lu & Scott containment was first written as a chain; corrected to Theorems 1–5 (Dataflow and SyncOrder incomparable).
- Checked: "determinate" in Tagged Signal Model now annotated as Lee's later "deterministic"; Lee's one-word view consistent across Deterministic Concurrency and the new article; all new articles have inbound links.

## [2026-12-02] lint | 36 issues found, 36 fixed; 3 missing-page suggestions reported
- Method: 3 parallel reviews (reactors+scheduling, determinism+concurrency, project+scala+skills), each checked against raw/ and other articles.
- Fixed contradictions: Zeno assumption (thesis) vs transfinite procedure (2026) now annotated in 3 articles; chain IDs are thesis-only (Reactor Formalization); reactor-c spacing policies (4 policies incl. `update`, default `defer`) in reactor-c Runtime, Models of Computation, Reactor Formalization; EDF is 2020 state, default is NP; LF waiting rule in PTIDES table; enclaves stated as fact with sources; `ulfg`/`ulfc` roles; Xronos mutations "not public".
- Fixed source issues: Generalizing LET year (2022 vs 2023) unified on 2023 with conflict note; LF TACO 1.85x vs 1.86x; Xronos X_ij index typo noted; Lee 1994 memo vs Lee & Parks 1995; Lean theorem compares states per tag, not final states; overhead range in LF Performance; two claims with no raw source marked unverified.
- Fixed outdated: research plan status (counts, Scala CLI migration, determinism research) and key finding 6; mutations open question resolved; Kahn 1974 now in raw; stale "check LF rule" note; Ptolemy II note now sourced; microstep size now cited; log count 48 → 49.
- Fixed skill: Ingest a YouTube Talk (`$URL` defined, caption track `en`/`en-orig`, script paths, date rule, lint wording).
- Fixed code sketches: `Tag` ordering (no `.nanos`), `reactionN` comment.
- Added See Also / cross-links in 16 articles; added Matsikoudis–Lee 2015 and Lee 2026 rows to Reactor Papers.
- Reported, not fixed (need new articles): Kahn Process Networks, Enclaves, Xronos have no dedicated page.

## [2026-12-02] learn | Kahn Process Networks
- Created from existing raw sources (Kahn 1974, Kahn & MacQueen 1976, Brock 1983, Lee 1994 memo, Edwards & Tardieu 2005, Wikipedia KPN); no new raw files.
- Updated: Models of Computation and Deterministic Concurrency (table rows link the new page); See Also in Classic Determinacy Theory, Deterministic Concurrency, Determinate vs Deterministic, Models of Computation, Deterministic Parallel Programming, Tagged Signal Model.

## [2026-12-02] lint | 0 issues found
- Checked: new article indexed, linked from 6 articles, all Raw links resolve; Parks claim reduced to what the raw source states.
- Still open from the previous lint: Enclaves and Xronos have no dedicated page.

## [2026-12-02] learn | Runtime implementation and LF tools
- Created: Runtime Implementation; LF Tools; cats-parse Gotchas; Scala Implementation Gotchas
- Updated: Build Tool Decision (now Mill); Scala Project Setup (Mill modules, commands, gotchas); Research Plan (phase 2 done, next steps); Scala 3 Reactor Runtime: Design Options (owner answers); JVM Reactor Landscape (this project now has a JVM runtime); Lingua Franca, Precedence Graph, Cats Effect TestControl (See Also)

## [2026-12-02] lint | 4 issues found, 4 fixed
- Script: `python3 scripts/wiki-lint.py` → 50 articles, 0 errors (after rebase on the Kahn Process Networks article).
- Fixed outdated: JVM Reactor Landscape said no JVM LF runtime exists, now annotated; Scala CLI claims in Build Tool Decision and Scala Project Setup replaced by Mill.
- Fixed missing cross-links: Lingua Franca, Precedence Graph → new project articles.
- Checked: all 4 new articles have inbound links; index matches files.

## [2026-12-02] lint | 4 issues found, 4 fixed
- Script: `python3 scripts/wiki-lint.py` → 50 articles, 0 errors.
- Checked new articles (Runtime Implementation, LF Tools, Project Setup) against the code: symbols, paths, test counts, `RunConfig` fields and versions match.
- Fixed wrong commit hash: Mill switch is `b35ad1b`, not `a805e48` (rewritten, on no branch), in Build Tool Decision and Scala Project Setup.
- Fixed outdated: Scala Design Options constraints still said Scala CLI and munit-only.
- Fixed format: blank line inside the Research Plan See Also list.

## [2026-12-02] learn | Property-based test suite
- Created: Skill: Property-Based Testing
- Updated: Runtime Implementation (self-loop causality fix, pile-up of delayed edges, property tests); LF Tools (property and fuzz suites, two formatter fixes)

## [2026-12-02] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py` → 51 articles, 0 errors.
- Checked: new article indexed and linked from Runtime Implementation and LF Tools; outdated "no seed-based TestControl test" note in Runtime Implementation replaced.

## [2026-12-02] learn | Commit cadence rule
- AGENTS.md now requires frequent, continual commits and pushes to `origin/main`; wiki changes are committed and pushed as soon as the wiki lint is clean.

## [2026-12-02] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py` after the AGENTS.md commit-cadence change.

## [2026-12-02] lint | 3 issues found, 3 fixed
- Script: `python3 scripts/wiki-lint.py` → 51 articles, 0 errors.
- Checked Skill: Property-Based Testing against the code: suite files, library versions, `pileUp`, self-edge fix, `lf.test` → `core.test` dependency all match; pile-up rule matches Actions and Timers.
- Fixed contradiction: index said "4 bugs found"; the article lists 3 bugs and 1 reference-model error.
- Fixed outdated: Scala Project Setup did not list munit-scalacheck and scalacheck-effect-munit, nor the `lf.test` → `core.test` dependency.
- Fixed format: blank line split the Findings list in Skill: Property-Based Testing.

## [2026-12-02] learn | Property tests: multi-reaction networks, actions, banks, modes, shrinking

- Random networks now have 1–3 reactions per node and an optional logical action; the reference simulator, graph oracle (reaction level) and LF printer follow. Added `Shrink[NetSpec]`.
- New properties: bank members = network alone; mode switch (old mode stops, reset target starts fresh at `(S, 1)`); `TestControl` scheduler seeds × workers; physical actions under virtual time; `min_spacing` policies vs a model of `lf_schedule_trigger`.
- Test-model errors (runtime right): physical call at start instant gets microstep 1; `replace`/`update` lose the first value, `update` breaks call order and spacing.
- Gotchas: `TestControl` seed = Base64 of decimal `Long`; wrap range-bound generated values in a case class without `Shrink`.
- Mutation checks: model without action scheduling, mode entry microstep 0, reversed reaction order, runtime `update` without removal: each fails at least one property.
- Updated: Skill: Property-Based Testing, Runtime Implementation, Actions and Timers, index.

## [2026-12-02] lint | After property-test extension

- Script: `python3 scripts/wiki-lint.py` → 51 articles, 0 errors.
- Heuristic: searched for stale claims ("no Shrink", "one reaction per node"): none left outside the log. Inventory, Findings and How-to-run in Skill: Property-Based Testing match the suites. Physical-action edge case in Actions and Timers agrees with rule 5 there.

## [2026-12-02] learn | Conformance suite, inheritance and generics in the Scala target
- Updated: LF Tools (classes as traits, multiple inheritance, generics with code type parameters, bank_index scoping, `packageOf`, conformance suite); Scala Implementation Gotchas (trait initialization order, unused context bound, shadowed lambda parameter).

## [2026-12-02] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py`.
- Checked: index summaries of LF Tools and Scala Implementation Gotchas match the new sections; no other article claims that inheritance or code type parameters are unsupported.

## [2026-12-02] learn | Multiport and bank conformance tests
- Updated: LF Tools (68 conformance programs, `BankInitialization` skipped, dedent bug, `[]` still unsupported); Scala Implementation Gotchas (dedent of body text).

## [2026-12-02] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py`.

## [2026-12-02] ingest | reactor-c watchdog source
- Raw: `raw/runtimes/2026-12-02-reactor-c-watchdog.md` (watchdog.c and the generated expiry function of CWatchdogGenerator).
- Updated: LF Advanced Features (exact expiry tag rule).

## [2026-12-02] learn | Watchdogs in the Scala runtime
- Updated: Runtime Implementation (watchdog design: physical fiber with generation counter and owner lock in real time, logical event in fast mode); LF Tools (generator form); LF Advanced Features (link).

## [2026-12-02] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py`.
- Checked: no article still says watchdogs are unsupported or elaborate to physical actions; index summary of Runtime Implementation mentions watchdogs.

## [2026-12-02] learn | Physical actions with min_spacing

- `ActionPropertySuite`: physical calls under `TestControl` with min spacing and all four policies match the `lf_schedule_trigger` model. A previous event due at the exact call instant makes `replace`/`update` racy (queued or already run), so the model skips those cases.
- Mutation check: runtime ignoring min spacing for physical actions fails the property.

## [2026-12-02] lint | Physical min_spacing

- Script: `python3 scripts/wiki-lint.py` → 0 errors. Heuristic: inventory row in Skill: Property-Based Testing matches the suite.

## [2026-12-02] learn | History modes and deadlines property tests

- `NetworkPropertySuite`: history return (old mode resumes, shifted by the time away; nothing runs while inactive) and deadlines under a virtual clock (no handler runs; trace = plain).
- `RNode`/`RNet` take an optional deadline; the handler writes `RNode.Late`.
- Mutation checks: runtime treating history as reset, deadline check `>=` instead of `>`: each fails its property.
- Recorded open question: `min_spacing` plus collision (pile-up assumed) in Runtime Implementation.
- Updated: Skill: Property-Based Testing, Runtime Implementation, LF Advanced Features.

## [2026-12-02] lint | History modes and deadlines

- Script: `python3 scripts/wiki-lint.py` → 0 errors. Heuristic: the history note in LF Advanced Features agrees with Findings 8 in Skill: Property-Based Testing; open question is listed once.

## [2026-12-02] learn | Flaky watchdog tests: cause and fix

- `WatchdogSuite` failed in about 2 of 5 runs. Two test races: (1) the mutual-exclusion test had no `keepalive`, so the program could starve before the expiry was queued; (2) after a late restart, the handler may run twice before `reaction(w)` reads the count (1 or 2 is correct).
- Runtime bug: the watchdog fiber used `IO.sleep`, whose timer belongs to a compute worker; a blocking reaction body on that worker delayed the expiry past the next restart. `evalOn` to another thread did not help. Fixed with a dedicated `ScheduledExecutorService` (`Runtime.watchdogTimer`): 0 of 30 runs fail.
- Removed the outdated open question "TestControl default seed only" (properties now use random seeds).
- Updated: Implementation Gotchas, Runtime Implementation.

## [2026-12-02] lint | Watchdog fix

- Script: `python3 scripts/wiki-lint.py` → 0 errors. Heuristic: watchdog text in Runtime Implementation and LF Advanced Features agree (handler under owner lock, logical trigger tag); no other article claims `IO.sleep` is safe with blocking bodies.

## [2026-12-02] query | min_spacing collisions in reactor-c

- Read `raw/lingua-franca/reactor-c-schedule-trigger.md`: pile-up only when no min_spacing; with min_spacing a same-tag duplicate is inserted (one firing). Our runtime piles up. Recorded as an open question with both cases in Runtime Implementation.

## [2026-12-02] lint | Open question update

- Script: `python3 scripts/wiki-lint.py` → 0 errors. Heuristic: Actions and Timers rule 3 ("no min_spacing: pile up") agrees with the raw source; open question listed once.

## [2026-12-02] lint | 3 issues found, 3 fixed
- Script: `python3 scripts/wiki-lint.py` → 51 articles, 0 errors.
- Checked 12 upstream commits (watchdogs, conformance suite, property tests): watchdog claims against `raw/runtimes/2026-12-02-reactor-c-watchdog.md`, `min_spacing` open question against `raw/lingua-franca/reactor-c-schedule-trigger.md`, symbols and test files against the code.
- Fixed broken text: in Actions and Timers the new start-instant bullet split the fast-mode sentence from the bullet it belongs to.
- Fixed outdated: LF Tools conformance status said 68 programs; with the 5 watchdog ports there are 73.
- Fixed missing note: Runtime Implementation now states that the runtime runs the watchdog handler before queueing the trigger (reactor-c: the other order) and why the difference is not observable.

## [2026-12-02] ingest | reactor-c lf_request_stop and C enclave tests
- Raw: `raw/runtimes/2026-12-02-reactor-c-enclave-stop.md` (reactor-c main abbf0aaf468a; LF tests ConnectionNoDelay, EnclaveRequestStop).
- Updated: LF Advanced Features (enclave stop rule).

## [2026-12-02] learn | enclave runtime and watchdog timers
- Updated: Runtime Implementation (enclave section: coordinator rule, stop, four races and fixes); Scala Implementation Gotchas (testOnly path; race hunting).

## [2026-12-02] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py`.
- Checked: no article says enclaves are unimplemented in the Scala runtime; index summaries mention enclaves; new raw file is linked from two articles.

## [2026-12-02] learn | @enclave in the LF tools, enclave conformance ports, wake signal
- Generator, elaborator and exporter support `@enclave` (instances and banks); ToolsSuite test.
- 13 C `enclave/` tests ported to `examples/lf/conformance/Enclave*.lf` (+ `lib/SimpleEnclave.lf`); 86 conformance programs pass.
- Runtime wake signal: flag + `IO.async` callback instead of `Deferred` via `Dispatcher` (removed "supervisor already shutdown" noise).
- Updated: LF Tools, Runtime Implementation, Scala Implementation Gotchas.

## [2026-12-02] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py`.
- Checked: LF Tools no longer says enclaves are not executed; conformance count 86 matches `ls examples/lf/conformance/*.lf`; Runtime Implementation open questions updated.
## [2026-12-02] ingest | Action Collision Semantics
- Raw: `raw/lingua-franca/2026-12-02-min-spacing-collision-discussions.md` (handbook 0.5-0.9 and current, reactor-c PR #536 and #318, lf-lang.github.io PR #327, lingua-franca #1464 and PR #2527); `raw/runtimes/2026-12-02-action-collision-runtime-code.md` (reactor-c, -cpp, -ts, -rs, -uc); `raw/runtimes/2026-12-02-action-collision-experiment.md` (lfc 0.13.0 C/Python/C++/TS/Rust, reactor-uc a189629 built from source, this runtime).
- Thesis Algorithm 2 (already in raw) read in full: Defer moves to max(L + s, L + one microstep).
- Updated: Actions and Timers (reactor-c defer exception); Runtime Implementation (open question resolved); Property-Based Testing (min_spacing 0, collision cases).

## [2026-12-02] learn | reactor-uc build and run
- `ulf/gradlew assemble` (needs submodules external/Unity, external/nanopb); compiler at `ulf/build/install/lf-cli/bin/lfc`; needs `REACTOR_UC_PATH`; files must end in `.ulf`; target line is `@platform("native") @fast(true) @timeout(1s)`, not `target uC {...}`; tag in reactions via `env->scheduler->current_tag(env->scheduler)`.

## [2026-12-02] lint | 2 issues found, 2 fixed
- Script: `python3 scripts/wiki-lint.py` (0 errors).
- Fixed missing cross-references: Reactor-C Runtime (defer has no collision check) and Reactor Runtimes now link to Action Collision Semantics.
- Checked: no article still calls the min_spacing collision an open owner decision; no article repeats the old handbook claim that min_spacing 0 + defer equals no min_spacing.

## [2026-12-02] lint | 2 issues found, 2 fixed
- Script: `python3 scripts/wiki-lint.py` → 52 articles, 0 errors.
- Checked 3 upstream commits (enclaves, action collisions): Action Collision Semantics is indexed and linked from 6 articles; its raw sources exist; enclave stop rule matches `raw/runtimes/2026-12-02-reactor-c-enclave-stop.md`; conformance count 86 = 68 + 5 + 13 matches `examples/lf/conformance/*.lf`.
- Fixed contradiction: Runtime Implementation (Scheduler) said actions follow the reactor-c rules without exception; for same-tag collisions the runtime follows the thesis (Action Collision Semantics).
- Fixed outdated: the same bullet said physical actions wake the loop through a `Deferred`; the code now uses a flag plus an `IO.async` callback (`wakeUnsafe`, `awaitSignal`).

## [2026-12-02] learn | modules moved under modules/
- All Mill modules moved to `modules/<name>/`. `Common` overrides `moduleDir` to
  `BuildCtx.workspaceRoot / "modules" / moduleSegments.parts.last`; task names stay short
  (`./mill core.test`), `out/` paths unchanged (`out/cli/launcher.dest/run`).
- Example tests resolve `modules/examples/...` from `REPO_ROOT`. Article code paths updated.

## [2026-12-02] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py` → 52 articles, 0 errors. Checked code paths in articles point to `modules/`.

## [2026-12-02] learn | LF parser behind an interface
- `lfsyntax` keeps AST, formatter, `LfParser` trait (`parse(text): Either[ParseError, Model]`) and
  `LfParser.keywords`; the cats-parse parser moved to module `lfparser-typelevel`.
- Shared parser suites in `lfsyntax/test` are abstract (`ParserUnderTest.parser`); each parser
  module's tests subclass them. The corpus resources are found by classpath
  (`ParserUnderTest.corpusDir`), not `MILL_TEST_RESOURCE_DIR`, which names only the running
  module's resources.
- `LfProgram.parse/load/fromString` take a `using LfParser`.

## [2026-12-02] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py` → 0 errors.

## [2026-12-02] learn | engine split from cats-effect
- `core` has no dependencies now: `Engine.scala` (was `Runtime.scala`) is the scheduler and
  coordinator without `IO`; `Platform` gives it background work and the clock. Module
  `runtime-typelevel` (`reactors.typelevel.Runtime`, `Running`, `LfMain`) is the `IO` driver.
  All 156 runtime and example tests pass unchanged (3 extra runs, no flake).
- Gotcha: in package `reactors` a moved `Runtime` object would resolve to `java.lang.Runtime`;
  tests import `reactors.typelevel.Runtime` explicitly.
- Generated `main` objects call `reactors.typelevel.LfMain.run` (fully qualified, no import);
  `ScalaGenerator.Options.runtime` and `lfs gen-scala --runtime` pick the runtime.

## [2026-12-02] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py` → 0 errors. Checked moved test paths in Property-Based Testing and Runtime Implementation.

## [2026-12-02] lint | 4 issues found, 4 fixed
- Script: `python3 scripts/wiki-lint.py` → 52 articles, 0 errors.
- Checked 3 upstream commits (modules moved under `modules/`, parser split, effect-free engine): every backticked repository path in the wiki checked for existence by script.
- Fixed stale paths: Action Collision Semantics (`scheduleAction` is in `Engine.scala`, not `Runtime.scala`); cats-parse Gotchas (parser is in `modules/lfparser-typelevel/.../typelevel/Parser.scala`).
- Fixed stale symbol: Runtime Implementation said `Runtime.watchdogTimer`; it is `Engine.watchdogTimer`.
- Fixed claim ahead of the code: Runtime Implementation listed a `runtime-zioblocks` module that is not on `main`; now marked as planned.

## [2026-12-02] ingest | ZIO Blocks
- Raw: `raw/scala/zio-blocks-async-reference.md`, `zio-blocks-installation.md`, `zio-blocks-resource-reference.md`.
- Updated: Runtime Implementation (zio-blocks driver, Typelevel driver, RuntimeContract, crosscheck; replaced "zioblocks not on main")
- Updated: LF Tools (two parsers, differential results, intended differences, commit rules, `--parser`, `--runtime`)
- Updated: Scala Project Setup (modules table, versions)
- Updated: Scala Implementation Gotchas (java.lang.Runtime shadowing, heredoc backticks, pkill, jstack)
- Updated: Research Plan (status line), JVM Reactor Landscape (See Also)

## [2026-12-02] lint | 1 issue found, 1 fixed
- Script: `python3 scripts/wiki-lint.py` → 0 errors.
- Fixed outdated claim: Runtime Implementation said `runtime-zioblocks` is not on main (it is, `03355f9`).
- Checked: test counts (contract 6 per runtime, crosscheck 92 = 1 + 86 conformance + 5 examples, CLI 7 + 2), module table matches `build.mill`.

## [2026-12-02] lint | 0 issues found, 0 fixed
- After README rewrite (modules table, two runtimes and parsers, tools with `--parser` / `--runtime`) and AGENTS.md module list. Script: 0 errors.

## [2026-12-02] lint | 2 issues found, 2 fixed
- Script: `python3 scripts/wiki-lint.py` → 53 articles, 0 errors; backticked-path check over wiki/.
- Checked 5 upstream commits (zio-blocks runtime and parser, crosscheck): ZIO Blocks article indexed, linked, raw headers and version 0.0.56 match `build.mill`; the earlier "planned" note on `runtime-zioblocks` was already replaced; conformance count 86 still matches.
- Fixed stale path: LF Tools said `lfsyntax/test`; it is `modules/lfsyntax/test`.
- Fixed incomplete: Scala Project Setup module table did not show that both parser test modules depend on `lfsyntax.test` (the shared abstract suites).

## [2026-12-02] ingest | zio-blocks wake and drive internals
- Raw: `raw/scala/2026-10-05-zio-blocks-async-runner-source.md` (AsyncRunner, PlatformAsync, Completer excerpts; `main` same logic).
- Updated: ZIO Blocks (inline nested wake, three consequences with repro, how it hit us, upstream fix proposal)
- Updated: Runtime Implementation (wake rules, busy-wait fix with measurements, EOT scaling open question)

## [2026-12-02] learn | Enclave livelock root cause
- Root cause: the engine busy-waited (noMoreInput set `net` to None, canProcess set it back and woke every enclave, the caller too). zio-blocks' inline nested wake turned the spin into a livelock. Fixed in the engine (`db8cb1f`); the zio-blocks pool hop stays because inline wakes nest without bound.

## [2026-12-02] lint | 1 issue found, 1 fixed
- Fixed outdated claim: Runtime Implementation and ZIO Blocks said inline completion caused the livelock; the engine busy-wait was the cause.
- Script: 0 errors.

## [2026-12-02] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py` → 53 articles, 0 errors; backticked-path check clean.
- Checked 2 upstream commits (enclave busy-wait fix, zio-blocks wake analysis): new raw `2026-10-05-zio-blocks-async-runner-source.md` supports the claims (`requestDrive` runs inline on `isSchedulerThread`, `catch { case _: Throwable => () }`); `Coordinator.locked`/`others` exist in `Engine.scala`; no article still names inline completion as the root cause of the livelock.

## [2026-12-02] learn | ZIO Blocks
- Filed zio/zio-blocks#2039 (inline nested wake, swallowed StackOverflowError) with a scala-cli repro and a Scastie snippet; opened draft PR zio/zio-blocks#2040 (wake drives inline only outside a driver; `start` unchanged; `NonFatal`).
- New: Skill: Share a Scala Reproducer (Scastie REST API).

## [2026-12-02] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py` → 54 articles, 0 errors.
- Heuristic: no article still calls the upstream fix "not filed"; the new skill links to and from ZIO Blocks; index row added.

## [2026-12-02] learn | ZIO Blocks
- Split the upstream fix: zio/zio-blocks#2041 (catch only `NonFatal` from wakers) and #2040 stacked on it (no nested inline drive). Each PR: a test-only commit, then the fix commit.

## [2026-12-02] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py` → 54 articles, 0 errors.
- Heuristic: ZIO Blocks no longer says #2040 contains the `NonFatal` change alone; index row matches.

## [2026-12-02] lint | 1 issue found, 1 fixed
- Script: `python3 scripts/wiki-lint.py` → 54 articles, 0 errors; backticked-path check clean.
- Checked 2 upstream commits (zio-blocks issue #2039 and PRs #2040/#2041; new Skill: Share a Scala Reproducer): new article indexed and linked from ZIO Blocks; no remaining "not filed yet" claim.
- Fixed format: Skill: Share a Scala Reproducer had no `> Raw:` header line; added `none (first-hand)`. Now every article has one (checked by script).
- Suggestion: `scripts/wiki-lint.py` could check the `> Raw:` header; it does not today.

## [2026-12-02] query | Is there a parser library for ZIO or zio-blocks?
- Answer: zio-blocks has none (only format-specific parsers; `combinators` is type-level). ZIO has zio-parser v0.1.13 (invertible `Syntax`), which depends on `zio` + `zio-streams`.
- Raw: `raw/scala/2026-12-02-zio-parser-and-zio-blocks-parsers.md`. Filed into ZIO Blocks ("Parser options").

## [2026-12-02] lint | 0 issues
- Script: `python3 scripts/wiki-lint.py` clean. Checked ZIO Blocks vs LF Tools: both say zio-blocks has no parser library; consistent.

## [2026-12-02] learn | ZIO Blocks
- CI evidence for zio/zio-blocks#2041 and #2040: test-only commits fail as expected; on JDK 25 + coverage, the unfixed chain test stops the test JVM with a StackOverflowError once `NonFatal` lets it escape. #2041 green.

## [2026-12-02] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py` → 54 articles, 0 errors.

## [2026-12-02] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py` → 54 articles, 0 errors; backticked-path check clean; every article has a `> Raw:` line.
- Checked 2 upstream commits (zio-blocks parser options, PR CI evidence): new raw `2026-12-02-zio-parser-and-zio-blocks-parsers.md` supports the Parser options section (zio-parser depends on `zio` and `zio-streams`; zio-blocks `combinators` is type-level); no contradiction with LF Tools ("zio-blocks has no parser library").

## [2026-12-02] learn | zio-blocks #2040 CI timeouts are flaky
- Updated: zio-blocks (JVM and JS jobs timed out on `96e52dee`; JS code unchanged by the fix; close/reopen does not re-trigger CI)

## [2026-12-02] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py` → clean; no contradictions with the earlier #2040 notes.

## [2026-12-02] learn | zio-blocks #2041 merged; #2040 merged with main
- Updated: zio-blocks (#2041 merged; conflict fixed by a merge commit; Actions outage blocked CI)

## [2026-12-02] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py` → clean; updated the #2041 state, no contradictions.

## [2026-12-02] lint | 1 issue found, 1 fixed
- Script: `python3 scripts/wiki-lint.py` → 54 articles, 0 errors; backticked-path check clean; every article has a `> Raw:` line.
- Fixed outdated: ZIO Blocks heading and its index row still called #2041 a draft PR; it is merged (per the same article). #2040 marked open.

## [2026-12-02] learn | zio-blocks #2040 CI green after re-run
- Updated: zio-blocks (testJS 3.9 timeout was flaky; all checks green on `144f5342`)

## [2026-12-02] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py` → clean.

## [2026-12-03] learn | Rename zioblocks to zio
- Updated: Scala Implementation Gotchas, Project Setup, LF Tools, Runtime Implementation, Research Plan, zio-blocks (modules `runtime-zio`, `lfparser-zio`; packages `reactors.zio`, `reactors.lf.zio`; CLI values `zio`)
- Gotcha: `package reactors.zio` hides the root `zio` package for code in `reactors.zio` and for files that `import reactors.*`; write `import _root_.zio.blocks...` there.

## [2026-12-03] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py` → clean.

## [2026-12-03] learn | Split `cli` into `lfs-common`, `lfs-typelevel`, `lfs-zio`
- Updated: LF Tools, Project Setup, Research Plan, Build Tool Decision (rule: no module depends on both library families except `crosscheck`; no `--parser`/`--runtime` flags; `ScalaGenerator.Options.runtime` is the `LfMain` package; `lf` and CLI tests are abstract, run by `lfs-*`; zio parser differential suite moved to `crosscheck`)

## [2026-12-03] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py` → clean.

## [2026-12-03] learn | Split `examples` into `examples-common`, `examples-typelevel`, `examples-zio`
- Updated: LF Tools, Project Setup (no committed generated Scala; `generatedSources` runs `lfs-*` `gen-scala --tree`; abstract `ExamplesContract`; the zio runtime now runs all 86 conformance programs too; Mill skill: run another module's `main` in a task via `runner().run`)

## [2026-12-03] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py` → clean; no other article mentions golden files or `modules/examples/`.
- Updated: Runtime Implementation (the busy-wait CPU test is flaky under parallel load)

## [2026-12-03] ingest | reactor-c watchdog starvation
- Raw: `raw/runtimes/2026-12-03-reactor-c-watchdog-starvation.md` (`_lf_next_locked` starvation check; keep-alive of the upstream C watchdog tests).

## [2026-12-03] learn | an armed watchdog is no event, in both modes
- Decision: without `keepalive`, armed watchdogs alone do not keep a program alive. Matches reactor-c.
- Fast mode used to queue the unfired expiry and so kept the program alive; real time did not. Now `armedOnly` treats a queue of only expiries as empty. Fast and real time end at the same tag.
- Two fast-mode tests in `WatchdogSuite` got a keep-alive timer, as the C tests have; a new test checks starvation at `(0, 1)` and the `keepalive` case.
- Updated: Runtime Implementation.

## [2026-12-03] lint | 0 issues found
- Script: `python3 scripts/wiki-lint.py` → clean; no other article claims that a watchdog keeps a program alive.

## [2026-12-03] lint | 2 issues found, 2 fixed
- Script: `python3 scripts/wiki-lint.py` → 54 articles, 0 errors; backticked-path check clean (`lf/` in the module table is relative to `examples-common`); every article has a `> Raw:` line.
- Checked 3 upstream commits (zioblocks → zio rename, `lfs-*` and `examples-*` split, build-time generation): no remaining `zioblocks` module or package names; no remaining golden-file claims.
- Fixed stale commands: Skill: Property-Based Testing "How to run" used `core.test`, `lf.test`, `lfsyntax.test`; the suites now run in `runtime-typelevel.test`, `lfs-typelevel.test` (`TypelevelDifferentialPropertySuite`) and `lfparser-typelevel.test` (`reactors.lf.typelevel.*`). All three commands run green.
- Fixed stale command: Scala Project Setup "one suite" example used `core.test` for `RuntimeSuite`; it is in `runtime-typelevel.test`.

## [2026-12-04] learn | zio-blocks follow-up PR #2057
- Opened https://github.com/zio/zio-blocks/pull/2057 from the #2041 review: JVM `driveUntilWait` swallowed a fatal waker error in its outer catch-all. Updated ZIO Blocks article and index row.

## [2026-12-04] lint | 0 issues
- Script: `python3 scripts/wiki-lint.py`. Heuristic: ZIO Blocks article states #2040 as merged (user said so); no new concepts without a page.

## [2026-12-04] lint | ZIO Blocks: #2057 bullet placement, #2040 merge date
- Checked upstream commit 27abd5f. The new #2057 bullet was inserted in the middle of the #2040 story, so #2040's CI history (`96e52dee`, `d502dc8f`, `144f5342`) read as #2057's. Moved the #2057 bullet after the #2040 story.
- #2040 "merged by 2026-12-04" → "merged 2026-12-03, `5f5ce814`" (verified with `gh pr view 2040 --repo zio/zio-blocks`). #2057 is open (verified).
- Script: `python3 scripts/wiki-lint.py` clean; pathcheck, millcheck and `> Raw:` checks clean.

## [2026-12-05] learn | zio-blocks 0.0.57, pool hop removed
- zio-blocks release 0.0.57 contains #2040 and #2041. `build.mill` moved from 0.0.56 to 0.0.57; `later` (pool hop before each `Completer.succeed`) removed from `modules/runtime-zio/src/reactors/zio/Runtime.scala`. Chain of 1000 enclaves: 75 s (0.0.56 + hop) vs 71 s (0.0.57, no hop). Updated ZIO Blocks (release, snapshot repo), Runtime Implementation, Scala Project Setup.

## [2026-12-05] lint | 0 issues
- Script: `python3 scripts/wiki-lint.py`. Heuristic: no remaining claim that the zio driver uses a pool hop; 0.0.56 mentions left only where they describe the old version or the issue repro.

## [2026-12-05] query | remaining workarounds after zio-blocks 0.0.57
- Rechecked on 0.0.57: cancel-from-own-completion hang still reproduces (zio-blocks alone); macro `-Wconf` suppressions still needed. Own code: `examples-*` `-Wconf:msg=unused implicit parameter` still needed (generated `GenericBounds.scala:10`). Updated ZIO Blocks.

## [2026-12-05] lint | 0 issues
- Script: `python3 scripts/wiki-lint.py`; heuristic: ZIO Blocks gotchas now state their 0.0.57 status.

## [2026-12-05] learn | remaining workarounds: tickets and PRs
- Cancel-in-ensuring "bug" was our misuse: eager `ensuring` finalizer. Comment in `Runtime.scala` and ZIO Blocks article corrected; no upstream ticket.
- "Catching Throwable" (Scala 3.10.1 lint) from zio-blocks inline methods: https://github.com/zio/zio-blocks/issues/2064, draft PR https://github.com/zio/zio-blocks/pull/2065.
- "unused explicit parameter" from dotty-cps-async: fixed upstream (PR #146), unreleased; asked for a release on https://github.com/dotty-cps-async/dotty-cps-async/issues/143.
- `examples-*` `-Wconf`: not a bug; `@nowarn` in generated code fails under `-Wunused:all`. Comment in `build.mill`; Scala Implementation Gotchas updated.

## [2026-12-05] lint | 0 issues
- Script: `python3 scripts/wiki-lint.py`; heuristic: ZIO Blocks no longer calls the eager-finalizer hang a bug; index row matches.

## [2026-12-05] lint | ZIO Blocks: warning causes, dotty-cps-async status
- Checked upstream commits 9291753, ac7594a, 6376a7c. The Build bullet in ZIO Blocks (and the `runtime-zio` comment in `build.mill`) still said both warnings come from zio-blocks macros; the Gotchas bullet of 6376a7c says "unused explicit parameter" comes from dotty-cps-async. Rewrote both to match; Build bullet now points to the Gotchas bullet.
- Verified with `gh`: zio-blocks latest release `v0.0.57`; #2064 open, #2065 open draft, #2057 open; dotty-cps-async #143 closed, PR #146 merged 2026-11-11 (`5474f3c7`), not in tags 1.4.0 or next-1.1.2 (compare: diverged). Added "#143 closed" and the tag check.
- Sources-jar path example 0.0.56 → 0.0.57; Sources line gained the 2026-12-05 upstream items.
- Script: `python3 scripts/wiki-lint.py` clean; pathcheck, millcheck and `> Raw:` checks clean.
## [2026-12-06] ingest | Actor dynamism, location transparency, supervision; LF mutations and fault handling
- Raw: 9 actor-side sources in `raw/concurrency/` (Pekko location transparency, supervision, typed fault tolerance, actor systems, what is an actor; OTP supervisor and design principles; Armstrong 2003 excerpts; Hewitt arXiv 1008.1459 excerpts).
- Raw: 10 reactor-side sources (LF/reactor-ts mutation issues, federate-failure and reactor-cpp epics, reactor-ts `canConnect`, reactor-cpp `mutations-dev`, Jerad & Lee 2025 and 2026, Bateni 2023, Asch watchdogs, Lee & Li 2026, Modal Reactors 2023).
- New article: Dynamism, Location Transparency and Supervision. Linked from Actors vs Reactors.

## [2026-12-06] query | Why can't reactors have dynamism, location transparency, supervision?
- Answer filed as the new article above.

## [2026-12-06] lint | new article
- Script: `python3 scripts/wiki-lint.py`. Heuristic: quotes spot-checked against raw files (Lee & Li "node failure is a timing property", Bateni cycle-weight condition, Jerad & Lee serialization, Modal Reactors "statically present"); ICFP mutation remark marked as paraphrase.

## [2026-12-06] lint | Dynamism, Location Transparency and Supervision
- Checked upstream commit 7825392. 29 of 30 quotes match raw/ text (whitespace-normalized search). Fixed the Modal Reactors quote: the source says creating and destroying reactors by mutations "does not account for any previous state" (raw/papers/2023-01-23-schulz-rosengarten-et-al-modal-reactors.md).
- Issue states verified with `gh`: lingua-franca #211, #259, #1191 and reactor-ts #137, #223, #261, #321 open; reactor-cpp #74 is a closed epic. Added "(2024, now closed)" and the exact quote for #74.
- Missing cross-link: Federated Execution now links to the new article.
- Script: `python3 scripts/wiki-lint.py` clean; pathcheck, millcheck and `> Raw:` checks clean.

## [2026-12-06] learn | Deterministic Supervision
- New article: Deterministic Supervision (implementation on branch `feat/supervision`).
- Updated: Runtime Implementation (supervision and maxwait section, buffered state writes)
- Updated: Dynamism, Location Transparency and Supervision (now implemented)
- Updated: LF Tools (`@supervise`, `@deadline_fault`, `@maxwait`)
- Updated: Scala Implementation Gotchas (`SourceText` first-line column)

## [2026-12-06] lint | 0 issues
- Script: `python3 scripts/wiki-lint.py` clean. Heuristic: no article still says the Scala runtime lacks supervision; new article linked from four articles; API example checked against `Model.scala` (`supervise`, `1.sec`, `mode.reset`).

## [2026-12-06] learn | Mutations in the Scala runtime
- New article: Mutations in the Scala Runtime (design, thesis priorities, declaration-rule deviation, incremental levels, gotchas, rejected alternatives).
- Updated: Precedence Graph (Scala port DAG), Runtime Implementation (levels, open questions), LF Advanced Features (link), Dynamism, Location Transparency and Supervision (status).

## [2026-12-06] lint | mutations article
- Script: `python3 scripts/wiki-lint.py`. Heuristic: "No mutations" claims in Runtime Implementation and Dynamism updated; thesis Algorithm 7/9 and Remark 4 checked against the raw thesis; new article linked from four articles.

## [2026-12-06] learn | Mutations: dynamic bank, LF syntax, Savina examples
- Updated: Mutations in the Scala Runtime (DynamicBank, LF syntax, Sieve/ActorCreation, round-trip and name-clash gotchas), LF Tools (mutations supported).

## [2026-12-06] lint | mutations follow-up
- Script: `python3 scripts/wiki-lint.py`. Heuristic: LF Tools no longer claims mutations do not run.

## [2026-12-06] learn | Federation implementation (branch feat/federation)
- New article: project/federation-implementation.md. Raw: reactor-c federate.c (decentralized), rti_common.c (grants).
- Updated: scala/zio-blocks.md (start runs before collectAll), See Also in federated-execution, runtime-implementation, zio-blocks.

## [2026-12-06] lint | federation article
- Script: `python3 scripts/wiki-lint.py`. Heuristic: new article linked from index and three See Also sections; PR #4 alignment stated in one place.

## [2026-12-06] learn | Federates end at the final tag
- Bug found by the cross-family TCP test: a relay federate ended at its last tag + 1 microstep, not at the timeout. Fixed in `Scheduler.next`; contract now checks each federate's final tag. Recorded in project/federation-implementation.md (Gotchas).

## [2026-12-06] lint | federation gotcha
- Script: `python3 scripts/wiki-lint.py`: clean.

## [2026-12-06] learn | RTI in-transit message tags
- Centralized bug found by the TCP suite: a stale NET hid a forwarded message; fixed as in reactor-c (in-transit tags). Recorded in project/federation-implementation.md; regression test `RtiSuite`.

## [2026-12-06] lint | RTI gotcha
- Script: `python3 scripts/wiki-lint.py`: clean.

## [2026-12-06] learn | Decentralized stop tag under load
- Stop consensus in decentralized real time may end later than the twin (LF-faithful). Added stop-bound cap on horizons/NET and a weaker, LF-level contract assertion. Recorded in project/federation-implementation.md.

## [2026-12-06] lint | stop gotcha
- Script: `python3 scripts/wiki-lint.py`: clean.
## [2026-12-06] learn | TCP transports for federations (branch feat/federation-tcp)
- Updated project/federation-implementation.md: TCP transports (fs2-io; zio-blocks + java.net on virtual threads), one wire protocol, cross-family test.

## [2026-12-06] lint | TCP section
- Script: `python3 scripts/wiki-lint.py`: clean. Heuristic: zio-blocks claim limited to the modules used (async, scope, streams).

## [2026-12-06] learn | LF mapping for federations (branch feat/federation-lf)
- Updated project/lf-tools.md (Federations section, open question) and project/federation-implementation.md (LF mapping). Learned: LF grammar needs `;` after `at host` on an instance.

## [2026-12-06] lint | LF mapping
- Script: `python3 scripts/wiki-lint.py`: clean. Heuristic: "federation not executed" claim in lf-tools updated.

## [2026-12-06] learn | TCP transports drain on close
- Updated project/federation-implementation.md: gotcha, a lost `Done` on close hangs the RTI; both TCP transports now drain queued frames (bounded) before closing.

## [2026-12-06] lint | TCP drain gotcha
- Script: `python3 scripts/wiki-lint.py`: clean. Heuristic: no contradictions with the TCP section.

## [2026-12-06] lint | mutations, supervision, federation merges
- Checked upstream merges up to 7414c97 (PRs #2–#6). Backticked code symbols in Mutations, Deterministic Supervision and Federation Implementation all exist in `modules/` (only reactor-ts/Pekko names are external, as the text says).
- Stale: Dynamism, Location Transparency and Supervision and Runtime Implementation still said "No federation"; both now link to Federation Implementation.
- Federation Implementation: test counts 19 → 21 per runtime (a "slow stop consensus, 30 ms per frame" test was added); verified with `./mill runtime-typelevel.test.testOnly reactors.TypelevelFederationSuite reactors.TypelevelTcpFederationSuite` (21 and 6 total, 0 failed) and `./mill runtime-zio.test.testOnly reactors.zio.ZioFederationSuite` (21 total, 0 failed). Glob path `modules/runtime-*/src/.../Runtime.scala` replaced by the two real paths.
- Script: `python3 scripts/wiki-lint.py` clean; pathcheck, millcheck and `> Raw:` checks clean.

## [2026-12-06] lint | code commit 877de0a without wiki update
- 877de0a (core: mutations with enclaves, watchdogs and federates; dynamic supervision; restart restores declared structure; federate faults stop the federation) changed code only. The assembly no longer rejects mutations in programs with enclaves or watchdogs (removed errors in `Assembly.scala`).
- Fixed stale claims: Mutations ("no mutations together with enclaves or watchdogs"), Runtime Implementation open questions. Created reactors still cannot be enclaves; supervised children still cannot be or contain enclaves (verified in `Engine.scala` and `Assembly.scala`).
- Deterministic Supervision: a restart restores the declared structure (`startTree`, `Reactor.restoreDeclared`); mutation-added children are supervised.
- Resolved alignment notes: Federation Implementation (late link messages raise `Fault.Tardy` through the shared `tardy` function) and LF Tools (`Elaborator.maxwaitOf(i, federate)`).
- Script: `python3 scripts/wiki-lint.py` clean; pathcheck, millcheck and `> Raw:` checks clean.
## [2026-12-06] learn | Feature interplay (mutations × supervision × enclaves × watchdogs × federation)
- New: project/feature-interplay.md (matrix with test names, decisions, rejected alternatives, concurrency design, bug in `Coordinator.sendLink`, gotchas).
- Updated: reactors/mutations.md, project/deterministic-supervision.md, project/federation-implementation.md, project/runtime-implementation.md (limitation sections).

## [2026-12-06] lint | feature interplay
- Script: `python3 scripts/wiki-lint.py`. Heuristic: removed stale "no mutations with enclaves/watchdogs" claims in Mutations and Runtime Implementation; "Tardy as a fault" open question in Federation Implementation marked decided; new article linked from all four.

## [2026-12-06] learn | ResilientFederation example and exporter coordination fix
- Updated: project/feature-interplay.md (example section, exporter bug), project/lf-tools.md (examples, exporter writes `coordination` always, formatter and federated round trips), project/deterministic-supervision.md (example link).

## [2026-12-06] lint | ResilientFederation
- Script: `python3 scripts/wiki-lint.py`. Heuristic: new example linked from Feature Interplay, LF Tools and Deterministic Supervision; round-trip claim "5 programs" replaced by "named and federated examples".

## [2026-12-06] learn | Flake fix: the loop claims lagging real-time watchdog expiries
- Flake: "interplay (real time): watchdog handler threads across reassemblies" failed once in three full `./mill __.test` runs (main watchdog lost: handler thread starved past the 60 ms run).
- Fix in `Scheduler.begin(t, now)` / `claimExpired` (generation CAS under the owner's lock). Regression test blocks `Engine.watchdogTimer`; fails without the fix.
- Updated: project/runtime-implementation.md (watchdog real-time paragraph), project/feature-interplay.md (bug, gotcha, matrix row).

## [2026-12-06] lint | watchdog claim
- Script: `python3 scripts/wiki-lint.py`. Heuristic: the "depends on physical lag" gotcha rewritten as history; no other article claims real-time expiry tags depend on thread lag.

## [2026-12-06] learn | Flakiness runs after the watchdog claim fix
- Updated: project/feature-interplay.md (commands and results: 5× targeted TCP/federation/interplay/supervision on both families + crosscheck, 5× full `./mill __.test`, all green).

## [2026-12-06] lint | flakiness runs
- Script: `python3 scripts/wiki-lint.py`. Heuristic: no contradictions; results section linked from the bugs section by context.

## [2026-12-06] lint | Feature Interplay and cascade
- Checked cacf418, 3848c49, 886b64a, 8ea3f21. Upstream rewrote the passages fixed in 681c982 (Mutations, Runtime Implementation, Federation Implementation, LF Tools); no contradiction left.
- Deterministic Supervision had the "restart restores the declared structure" fact twice (681c982 note in Semantics and the new 2026-12-06 bullet). Removed the 681c982 note; the bullet and Feature Interplay cover it.
- Feature Interplay: all backticked code and test names exist in `modules/` (only OTP/JVM names are external); linked from 6 articles.
- Script: `python3 scripts/wiki-lint.py` clean; pathcheck, millcheck and `> Raw:` checks clean.

## [2026-12-06] learn | Tardy test oracle flake
- Independent check of main 8ea3f21: `TypelevelSupervisionSuite` "with maxwait a late message is a Tardy fault" failed once (no output and no Tardy at 50 ms) in 1 of 7 full `./mill __.test` runs; 12 targeted runs under 16-core CPU load and 6 more full runs were green.
- Cause: the oracle inferred "on time" from the receiver's tick lag; a message after the receiver's last tag is dropped without a fault. Test now proves each outcome from `Slow.sent`; new test for the drop case.
- Updated: project/deterministic-supervision.md (Tardy semantics, gotcha), project/feature-interplay.md (flakiness runs).

## [2026-12-06] lint | Tardy oracle
- Script: `python3 scripts/wiki-lint.py`. Heuristic: no other article claims tardy messages are always delivered.

## [2026-12-06] learn | Allium features
- Owner decision: features 1:1:1 as Allium spec, Markdown doc, Gherkin scenarios (scala-allium gate, cucumber-scala on both families). Pilot: 005-timers.
- Created: project/allium-features.md

## [2026-12-06] lint | Allium features
- Script: `python3 scripts/wiki-lint.py`. Heuristic: new article linked from index; no contradiction with runtime-implementation.

## [2026-12-06] lint | Allium Features
- Checked e2e0eff. New article Allium Features was an orphan (linked only from index and log): now linked from Runtime Implementation, LF Tools and Scala Project Setup.
- Scala Project Setup: module table lacked `features`, `features-typelevel`, `features-zio` (added from `build.mill`); versions gained cucumber-scala 9.3.0 and scala-allium 0.1.0.
- Note: Allium Features has `> Raw: none` although it cites the scala-allium README and the Allium language reference; owner decision plus first-hand setup, so left as is.
- Script: `python3 scripts/wiki-lint.py` clean; pathcheck, millcheck and `> Raw:` checks clean.

## [2026-12-06] learn | All 28 features in Allium + Gherkin
- 28 features (001–028): 827 obligations, 528 scenarios per family, all munit suites ported and deleted; `@cross` scenarios of 028 run in `crosscheck` (was `CrossFederationSuite`).
- Bugs fixed on the way: mode reset reaction now runs on the first reset entry; shutdown runs in every mode ever active; four `lfs` CLI fixes.
- Finding: the assembly adds precedence edges to all later reactions of a reactor, lfc only to the next one (same order, more edges).
- Open question: should physical actions keep a program alive without `keepalive`? LF handbook and reactor-c disagree.
- Gotchas: `./mill a.test + b.test` (without `+` Mill passes `b.test` as an argument); Cucumber passes with 0 scenarios (runner now fails); a step text shared by features must live once in `World` (ambiguous step otherwise).
- Updated: project/allium-features.md, project/runtime-implementation.md, project/feature-interplay.md, project/federation-implementation.md, project/lf-tools.md, skills/property-based-testing.md, reactors/mutations.md, scala/project-setup.md

## [2026-12-06] lint | stale suite names
- Rewrote every live reference to deleted munit suites to point at feature scenarios; historical mentions keep a "(was …)" note.
- Script: `python3 scripts/wiki-lint.py`.

## [2026-12-06] query | independent feature review
- Six read-only reviewers compared specs, docs and scenarios of features 001–028 with the papers, the LF handbook, the LF test suite and reactor-c.
- Finding: 9 HIGH issues (tag overflow wraps; defer clamp missing in spec 006/007; port sources counted across modes; weak physical/tardy/stop tests; RTI spec compares times not tags; validator and generator gaps).
- Finding: lfc enables `keepalive` automatically for physical actions (C/Python/TS), which answers the keepalive open question.
- Created: project/feature-review-2026-12.md

## [2026-12-06] lint | feature review
- Script: `python3 scripts/wiki-lint.py`; heuristic: new article linked from index and See Also.

## [2026-12-06] ingest | lfc automatic keepalive
- Raw: `raw/lingua-franca/2026-12-06-lfc-keepalive-accommodation.md` (GeneratorUtils, Target, GeneratorBase at lingua-franca 804bb6f).
- Confirms the Feature Review claim: lfc sets `keepalive: true` with a warning for a physical action unless keepalive is set explicitly; all targets except C++ and Rust. Recorded in Actions and Timers and Allium Features (facts of the open question resolved; adopting it in the Scala generator is still an owner decision).

## [2026-12-06] lint | Feature Review 2026-12
- Checked 030f3a7. New article Feature Review 2026-12 was an orphan (index and log only): now linked from Allium Features and Actions and Timers.
- Script: `python3 scripts/wiki-lint.py` clean; pathcheck, millcheck and `> Raw:` checks clean.

## [2026-12-06] learn | Features 001-004 review fixes
- Time arithmetic saturates as reactor-c (lf_time_add/subtract, lf_delay_tag); NEVER added; overflow scenarios; generators reach the limits (old code fails 11 of 36).
- Raw: raw/runtimes/2026-12-06-reactor-c-tag-arithmetic.md, raw/lingua-franca/2026-12-06-lfvalidator-check-expression-is-time.md.
- 003: ~> scenarios separate physical from logical time (busy sender; fast mode (10 s, 1)); hierarchy pass-through; AfterOverlapped.
- 002: LastWriteWins restated; ReactionRunsAtMostOncePerTag (DoubleTrigger, DoubleReaction, Microsteps).
- 004: ~> breaks loops; random networks nested in composites (2 levels); false/true loops through composites; deviation: lfc drops data edges between modes, Assembly keeps them (open).
- Updated: determinism/logical-time, skills/property-based-testing, reactors/precedence-graph, reactors/lf-advanced-features.

## [2026-12-06] lint | features 001-004 merge
- Script: `python3 scripts/wiki-lint.py`.

## [2026-12-06] learn | Review fixes 005-009, 023 (timers, actions, deadlines, keepalive)
- Defer/replace clamp max((L.t+s,0), L+(0,1)) in specs 006/007 and the property model (edge cases first).
- A physical schedule in a reaction reads physical time at the call; BodyTime.Virtual: bodies take exact virtual time (sleep).
- Deadline 0 is always violated (engine fix); checkDeadline/updateDeadline API; DeadlinePriority tests not ported (deviation).
- Keepalive decided: the DSL stays explicit (reactor-cpp/rs); the LF->Scala generator follows lfc (warning).
- A timer offset after the timeout queues no event (engine fix, reactor-c _lf_initialize_timer); period 0 is one-shot.
- Ports: TimerIsPresent, ActionIsPresent, TimeoutZero, StopZero, DeadlineZero, DeadlineAnytime, DeadlineUpdateDecrease.
- Updated: actions-and-timers, action-collision-semantics, lf-advanced-features, runtime-implementation, lf-tools, allium-features, feature-review-2026-12.

## [2026-12-06] lint | features 005-009 merge
- Script: `python3 scripts/wiki-lint.py`.

## [2026-12-06] learn | Review fixes 010–015
- Modes: one source per port per mode, as LFValidator.checkConnection; 7 LF modal tests ported. Updated: reactors/lf-advanced-features.md.
- Banks: a broadcast whose width is not a multiple warns and repeats partially (lfc ReactorInstance.establishPortConnections); 13 multiport tests ported. Updated: reactors/lf-advanced-features.md.
- Mutations: delete shuts down the whole subtree (thesis Alg. 6); WorkersDoNotChangeTrace over random scripts; the first injected bug is invisible by rule L7. Updated: reactors/mutations.md.
- Supervision: tardy forced with a latch, because a virtual clock cannot make a reaction take time. Updated: project/allium-features.md.
- Enclaves: `~>` is not in the enclave graph; lfc turns keepalive on for every enclave connection; starvation is per enclave; no-spin limit 100 ms. Updated: reactors/lf-advanced-features.md, project/federation-implementation.md.

## [2026-12-06] ingest | lfc sources: modes, broadcast, enclave connections, enclave tests
- Raw: raw/lingua-franca/2026-12-06-lfc-modes-broadcast-enclave-sources.md

## [2026-12-06] lint | features 010-015 merge
- Script: `python3 scripts/wiki-lint.py`.

## [2026-12-06] ingest | reactor-c and lfc deadline priority
- Raw: raw/runtimes/2026-12-06-reactor-c-deadline-priority.md (lf_combine_deadline_and_level, single-threaded _lf_do_step, GEDF_NP, pqueue order, lfc assignInferredDeadlines, LF tests DeadlinePriority/DeadlineInherited/DeadlineWithAfterDelay/DeadlineWithBanks)
- Updated: LF Schedulers, Precedence Graph, LF Advanced Features, reactor-c Runtime

## [2026-12-06] learn | Deadline priority implemented (feature 009)
- Engine `Scheduler.Priority`: order (inferred deadline, rid); batch = run with the head's level; commit in batch order; with mutations only inside a level; federates flush below the lowest triggered level and resolve up to the head's level.
- Ordering only inside a level is not enough: DeadlineInherited.lf and DeadlineWithAfterDelay.lf need a higher level to run first.
- The scenario "slow reaction in another reactor makes a later level late" contradicted upstream; the slow reaction now has a shorter deadline hint.
- 4 LF priority tests ported; all 5 priority scenarios fail when priority is turned off.
- Updated: Runtime Implementation, Feature Review 2026-12

## [2026-12-06] lint | deadline priority merge
- Script: `python3 scripts/wiki-lint.py`.

## [2026-12-06] learn | Exclusive-mode loops (004); enclave keepalive (015, 023)
- 004: Assembly drops the data edge between two reactions of one reactor in different modes of it (lfc addDownstreamReactions; getMode(true) = direct mode). Ports are shared nodes, so Assembly.exclusiveModeEdges replaces port->reader edges of an affected reader by direct writer edges; a mutation then rebuilds the whole DAG. Kept deviation: different bank members (lfc: one ReactorInstance per bank). Updated: reactors/precedence-graph.md.
- 015/023: lfc does NOT turn keepalive on for enclave connections (accommodatePhysicalActionsIfPresent runs before CEnclavedReactorTransformation adds _EnclaveConnection; C ConnectionNoDelay.lf ends without timeout/keepalive). This corrects the 010-015 entry above. reactor-c (LF_ENCLAVES) starves an enclave only at next tag FOREVER, so never before a timeout; the Scala runtime does (open deviation, 015). Raw: raw/lingua-franca/2026-12-06-lfc-generator-order-keepalive-enclaves.md. Updated: reactors/lf-advanced-features.md.

## [2026-12-06] lint | exclusive-mode loops merge
- Script: `python3 scripts/wiki-lint.py`; removed the contradiction on lfc enclave keepalive.

## [2026-12-06] learn | merge breakage: constructor proxy shadowing
- The deadline-priority merge (821b579) broke `features.test.compile`: a local `class Sink` in DeadlineSteps was shadowed by a new top-level `object Sink` in package `reactors` from a parallel branch ("Reference to constructor proxy ... shadows outer reference"; fix: `new Sink(...)`). Each branch was green alone.
- Gotcha: `./mill __.test | tail -2` returns tail's exit code; the failure was hidden. Use `set -o pipefail` (or grep for `FAILED`) when piping build output.

## [2026-12-06] lint | merge fix
- Script: `python3 scripts/wiki-lint.py`.

## [2026-12-06] learn | Review findings 020–028 fixed (validator, generator, exporter, parsers, weak tests)
- 022 Validator follows LFValidator.java (f98cfbe) with upstream messages; new raw: raw/lingua-franca/2026-12-06-lfvalidator-java-checks-part-2.md. Examples fixed: HelloWorld (Greeter child), Modes (t1/t2), Spacing (Spacer child), Generic* (`= {= ??? =}` defaults). State not reset on mode entry is an error, as upstream.
- 023 links: linkPhysical(after); STP/STAA = tardy + absent_after fallback (findMaxSTAA); serializer proto/ros2 is an error; generated programs run in scenarios (examples-common/lf/generator).
- 020: a file needs at least one reactor; `widthof(` is one token (both parsers). Tables: one column per family, each family checked against the other; @lf-corpus skips visibly.
- 024: ExportRoundTrips reads back, validates and regenerates; ExampleExportRoundTrip compares the whole model.
- 028: MissingReferenceFails; CONFORMANCE_REFERENCE_UPDATE=1 regenerates (Typelevel only).
- Updated: project/lf-tools.md, project/federation-implementation.md, project/feature-review-2026-12.md.

## [2026-12-06] lint | features 020-028 merge
- Script: `python3 scripts/wiki-lint.py`.

## [2026-12-06] ingest | Parameters, imports, inheritance upstream
- Raw: raw/lingua-franca/2026-12-06-parameters-imports-inheritance-upstream.md
- Updated: LF Tools

## [2026-12-06] learn | Features 029–032 (determinism, inheritance, parameters, imports)
- 029-determinism: observer (trace) defined; invariants across runs, workers, seeds, families, transports; random body durations and transport jitter; oracle validation with a test-only bad scheduler.
- 030 inheritance, 031 parameters (CLI overrides), 032 imports: new features, LF -> Scala -> run.
- Not covered (argued): lf_async/lf_await, UCLID5/Lean, tracing, logging/single-threaded target properties, clock sync, LET, LF packages.
- Updated: Allium Features, LF Tools, Federation Implementation, Formal Verification of Reactors, Scala Implementation Gotchas.

## [2026-12-06] learn | Merge 029-032 with main: reconciliation
- 029: genNet nests nodes in composites; RandomFederation/RandomEnclaves put every node at the top, so the observer missed every firing (main.g0.n0 vs main.n0). Placement properties use flatNets (nested = false).
- 027: ImportComposition(Local), CommandLineAction: outputs moved into a child (main reactor cannot have outputs).
- 030: upstream "Cannot extend A due to the following conflicts: x."; redeclared parameter override kept (upstream validator accepts it, C emits two fields). DeadlineInherited.lf is 009, not inheritance.
- 031: every parameter needs a default, as upstream (#623); deviation dropped.
- 032: instantiation cycles across files: upstream "Imported reactor 'A' has cyclic instantiation in it."

## [2026-12-06] lint | 029-032 merge
- Script: `python3 scripts/wiki-lint.py`.
## [2026-12-06] lint | review-fix merges (69ae56b..10d7cb0)
- Checked 44 upstream commits (features 001–028 review fixes). All backticked names added to wiki articles exist in `modules/`, `specs/`, `features/`, `docs/` or `raw/`.
- Keepalive is now decided upstream (generator follows lfc, DSL stays explicit); my 88f1d2e "owner decision" note was already replaced. Correction: Actions and Timers and Allium Features said lfc sets keepalive "for C, Python and TS only"; `Target.setsKeepAliveOptionAutomatically` is `this != Rust && this != CPP`, so also CCpp and uC (targets checked in Target.java at 804bb6f).
- Duplicate raw sources for the same lfc code: `2026-12-06-lfc-keepalive-accommodation.md` (804bb6f) and `2026-12-06-lfc-keepalive-physical-actions.md` (f98cfbe). Both kept (raw is immutable); same content.
- pathcheck flag `core/threaded/reactor_threaded.c` (lf-advanced-features) is a reactor-c path, not a repo path: false positive.
- Script: `python3 scripts/wiki-lint.py` clean; millcheck and `> Raw:` checks clean.

## [2026-12-06] lint | features 029–032 merge (8fbf171..0264afa)
- Checked the wiki text added with features 029–032: every named symbol exists in `modules/`, `specs/` or `features/`; `lf/inheritance/`, `lf/parameters/`, `lf/imports/Import.lf` are under `modules/examples-common/` (pathcheck flags are short forms); upstream `CMainFunctionGenerator.findWidthParams` confirmed at lingua-franca f98cfbe.
- Stale: index row of Allium Features said "28 features" and "keepalive open question" (now 32 features, keepalive decided); Runtime Implementation listed runtime scenarios of 001–019 and 027–028 (029 runs on both families too). Fixed.
- Script: `python3 scripts/wiki-lint.py` clean; millcheck and `> Raw:` checks clean.

## [2026-12-06] learn | 015 enclave starvation follows reactor-c; 004 declaration order and modes
- reactor-c LF_ENCLAVES (numEnclaves > 1, main counts): every environment starves only when its next tag is FOREVER; get_next_event_tag clamps to the stop tag, so with a timeout no enclave starves. Engine.next now steps to the final tag when enclaveCount > 1. PhysicalEnclavedConnection and ContainedEnclaveToParent run without keepalive; deviation removed. Side effect (also reactor-c): with a timeout, a program that starves without enclaves runs to the timeout with enclaves. Raw: raw/runtimes/2026-12-06-reactor-c-enclave-starvation.md. Updated: reactors/lf-advanced-features.md.
- lfc addNodesAndEdges: the mode test is always true, so lfc chains all reactions of a reactor, across modes too, against its own comment (lfc 0.13.0: levels 1,2,3,4 for outside/A/B/outside; ModeLoop.lf is a causality loop). This project keeps mode→later-outside edges (determinism) and omits edges between different modes (argued deviation in 004). Raw: raw/lingua-franca/2026-12-06-lfc-declaration-order-across-modes.md. Updated: reactors/precedence-graph.md.

## [2026-12-06] lint | enclave starvation merge
- Script: `python3 scripts/wiki-lint.py`; precedence-graph claim "edges omitted between modes" corrected (data edges only).

## [2026-12-06] learn | federation review fixes 016-019
- Exact stop tags (DistributedStop, DistributedStopZero); specs compare whole tags; tardy at max(current, last known) + 1 microstep; absent_after default 0, no link-delay subtraction (findMaxSTAA), no wait at the start tag.
- PTAG only in a zero-delay cycle with strict EIMT > NET (eimt_strict); merged with 029's lf_delay_strict grant rule in `Rti.grants`.
- Physical federated links: spec, doc, 4 LF ports. Tardy pass-down (schedule_output_reactions).
- Engine races fixed: physical events never below a claimed NET (StpViolation hang); centralized unread links resolve before the tag ends (DisconnectedInput hang). 9 more LF ports.
- Lost connections: Frame.Lost, spec 018 LostConnectionResigns. Raw: raw/distributed/2026-12-06-reactor-c-lost-connection.md.
- Specs: start = max(clocks) + delay, stop = largest reply; 019 rules use event triggers.
- Flaky after merge: 019 UnhandledFederateFaultStopsFederation (real time, decentralized, in memory) ended outside (20 ms,1)..(30 ms,1) once in about 6 runs under load; open.

## [2026-12-06] lint | federation merge
- Script: `python3 scripts/wiki-lint.py`.

## [2026-12-06] lint | federation review fixes, enclave starvation, mode order (14310ff..0417b92)
- Checked the new text in Federation Implementation, LF Advanced Features, Precedence Graph and Allium Features: every named symbol exists in `modules/` (`Rti.inZeroDelayCycle`, `physFloor`, `stampPhysical`, `Scheduler.readLevel`, `tardyDown`, `Frame.Lost`, `crashAfter`, `stoppedLikeTwin`, `enclaveCount`, `linkPhysical`, ...); `ModalCycleBreaker.lf` is an upstream LF test ported in `steps/ModeUpstream.scala`.
- No other article still calls enclave starvation an open deviation or says the enclave ports need keepalive. No contradictions found.
- Script: `python3 scripts/wiki-lint.py` clean; pathcheck flags are known false positives; millcheck and `> Raw:` checks clean.

## [2026-12-06] learn | Obligation tag lint
- ObligationTagLint (features.test): at most 3 @obligation tags per scenario/Examples block; rule-failure.<R>.<n> only where the title head names R; every scenario tagged. Offenders reported as path:line. Fixture tests first (red on a stub).
- Fixed 001–015, 020–032: 33 new scenarios, 2 moved across features (the gate scopes markers by directory), ~110 retitled or newly tagged (60 untagged). No spec changed.
- 016–019 on a temporary allow-list (11 entries) until the federation follow-up merges.
- Real-time scenarios that failed once under load (load average ~20): 013 TardyMessageIsFault (ZIO), 014 "a slow reaction elsewhere" (Typelevel); open.
- Updated: project/allium-features.md, project/feature-review-2026-12.md, project/deterministic-supervision.md.

## [2026-12-06] lint | obligation tag lint merge
- Script: `python3 scripts/wiki-lint.py`.

## [2026-12-06] lint | obligation tag lint merge (2269745..80857c0)
- Checked the new Allium Features sections (tag lint, split skill): `ObligationTagLint.scala` (`MaxTags`, `allowList`), `BankOf`, `TypelevelFeaturesSuite` (in `Glue.scala`) exist.
- Stale: the Status section's "528 scenarios run per family" predates the split that added 33 scenarios; marked as the pre-split count.
- Script: `python3 scripts/wiki-lint.py` clean; pathcheck flags are known false positives; millcheck and `> Raw:` checks clean.

## [2026-12-06] lint | quiet tick (no upstream commits since 224e52c)
- Reactor Model said starvation is "not implemented for federations" without saying whose rule it is. The source is the LF handbook (Termination page); this project's federates do end when the queue is empty and no input can arrive (`Engine.Coordinator.noMoreInput`, `Engine.scala` `Scheduler.next`). Clarified, linked to Federation Implementation.
- Open caveat from the last tick resolved: tag lint for 016–019 is on the allow-list until their branch merges (Feature Review 2026-12 says so; 11 entries in `ObligationTagLint.allowList`).
- Script: `python3 scripts/wiki-lint.py` clean; pathcheck flags are known false positives; millcheck and `> Raw:` checks clean.

## [2026-12-06] learn | Deflake Real-Time Scenarios
- Updated: Deterministic Supervision (Tardy scenario now single-message, double-latched; lag oracle via physicalNow)
- Flakes fixed with latches or derived margins in 003, 007, 013, 014, 015 and 023; 016/019 flake under load (open, owned by the federation branch).
## [2026-12-06] lint | 1 issue found (index row for skills/deflake-real-time-scenarios.md, added on merge), 0 open

## [2026-12-06] lint | deflake merge (c1dd83f..266fbb2)
- New article Deflake Real-Time Scenarios: names checked (`physicalNow`, `Buffer.after`, `BodyTime.Virtual`, `runVirtual`, `CONFORMANCE_REFERENCE_UPDATE`); consistent with Deterministic Supervision's new Tardy text.
- Missing cross-links: its See Also targets did not link back. Added links from Property-Based Testing, Implementation Gotchas and Federation Implementation (open 016/019 flakes).
- Own mistake in c97c10e: a `sed "/(dir/file.md)/s/...//"` address with a slash in the path became an `i` (insert) command and added 7 junk lines to `wiki/index.md`; removed. `scripts/wiki-lint.py` does not flag non-table lines in the index. Lesson: edit index rows with Python, not sed addresses that contain paths.
- Script: `python3 scripts/wiki-lint.py` clean (62 articles); pathcheck flags are known false positives; millcheck and `> Raw:` checks clean.

## [2026-12-06] learn | federation reactor-c parity (branch fix/federation-reactor-c-parity)
- 019 flake root cause: the window step assumed one stop tag from wall-clock arithmetic; replaced by the semantic bound (microstep 1, a multiple of 10 ms, at most the elapsed physical time).
- TAG value as reactor-c `tag_advance_grant_if_safe`: LTC bound via `lf_delay_strict`, else the latest tag before the EIMT (`lf_tag_latest_earlier`), may pass the NET; `notify_tag_advance_grant` sends only above the last TAG and PTAG.
- NET bounded by clock + least delay from a physical source to an output − 1 ns (reactor-c `bounded_NET`; LF generates it for centralized only); spec 017 NetBoundedByPhysicalPath. Watchdog expiries and their logical actions count as physical events under the coordinator lock.
- Decentralized: wait 0 for unknown inputs at a stop tag from a stop request (reactor-c STAA thread); spec 016 InputAbsentAtRequestedStopTag. LF DecentralizedMicrosteps(MW) has the same race (Gather exits on a missing input at the stop tag).
- DisconnectedInput, decentralized: maxwait forever blocks as reactor-c; maxwait 10 ms reaches the timeout. Scenarios restored.
- Federation × deadline priority scenario, both coordinations (ready() waits for links up to headLevel).
- Generator already emits `after` on `~>` (023 PhysicalLinkKeepsAfter); stale deviation removed.
- Lost RTI and MSG_TYPE_FAILED: Frame.Failed, Rti.abort/failed, federate stops at current + 1 µstep with TAG forever; spec 018 FailedFederateResigns, FederateStopsWhenRtiFails; TCP crash scenario. Raw: raw/distributed/2026-12-06-reactor-c-failed-and-lost-rti.md. Gotcha: end the RTI only after it sent Start (timer from the call raced the TCP connects).
- Keepalive: lfc FedGenerator forces keepalive for federates; lfs now too (023 FederatedProgramKeepsAlive), the exporter omits it for a federation (024 FederationExportsNoKeepalive); DSL federations stay explicit, starvation without keepalive is the 016 deviation (reactor-c's centralized FIXME). Raw: raw/lingua-franca/2026-12-06-lfc-federated-keepalive.md.
- Typelevel root-cause fix: a fiber woken from another thread waited in the local queue of a compute worker blocked in a reaction body's `Thread.sleep` (016 SlowAtRequestedStop missed the stop grant). Real-time bodies now run with `IO.blocking`. Found with an in-memory event log; stderr logging hid it.
- 016 DecentralizedMicrosteps real time: Gather may see only some inputs at the stop tag (LF's own race); the step accepts that fault only at the stop tag.
- Tags 016–019: at most 3 per scenario; failure tags on exercising scenarios.
- Load: 014 real-time scenarios and lone cold-JVM runs (023 PhysicalLinkAfter, 017 StpViolation) fail under heavy machine load on main too (measured: base 3/28 vs branch 4/28 with 16 busy loops).

## [2026-12-06] lint | federation reactor-c parity
- Script: `python3 scripts/wiki-lint.py`: 61 articles, 0 errors.
- Heuristic: federation-implementation.md (failed nodes, keepalive, stop-tag race, Typelevel blocking body); scala/implementation-gotchas.md (blocking body strands queued fibers); feature-review-2026-12.md (tag check, load flakes). index.md dates bumped on merge.

## [2026-12-06] learn | Federation parity merged; tag lint allow-list emptied; review resolved
- Merge conflicts: 024 feature (new FederationExportsNoKeepalive scenarios + lint-split tags), PhysicalLinkAfter.lf (1 s timeout from the deflake branch, keepalive dropped: implied for federations), 028 golden regenerated.
- The federation branch predated the "title names the rule" check: 16 scenarios in 016, 017, 019, 023 carried a failure tag of a rule their title did not name; each exercises that rule, so the title head now names both rules. `ObligationTagLint.allowList` is empty.
- Updated: Feature Review 2026-12 (resolution table; all findings resolved), Allium Features (status counts: 32 features, 1229 obligations, 948 tests per family run).
## [2026-12-06] lint | federation merge
- Script: `python3 scripts/wiki-lint.py` clean. Heuristic: the 028-era counts (827/528) in Allium Features were stale, fixed.


## [2026-12-06] query | Archived: Reactor Theory: Gaps, Inconsistencies and Contradictions
- Synthesized from formalization, verification, fixed-point, collision, precedence, federation articles and the "Deviations from upstream" sections of docs/features 001–032.
- Backlinks: Reactor Formalization, Action Collision Semantics, Feature Review 2026-12.
## [2026-12-06] lint | reactor theory gaps
- Script: `python3 scripts/wiki-lint.py`: 63 articles, 0 errors.
- Heuristic: no new contradictions; the new page cites only wiki claims; one unverified row (absent inputs outside reactor-c) dropped from its runtime table. Orphan check: three backlinks added.

## [2026-12-06] lint | federation parity merge and Reactor Theory Gaps (d5448ee..c8ee6e4)
- New article Reactor Theory Gaps had no `> Raw:` line; added (lfc keepalive raw for the keepalive rows, otherwise compiled from wiki articles).
- Reactor Theory Gaps repeated the old "lfc sets keepalive for C/Python/TS only" error and said reactor-uc has no keepalive rule; `Target.setsKeepAliveOptionAutomatically` is `this != Rust && this != CPP` (C, CCpp, Python, TS, uC). Fixed both; noted that lfc `FedGenerator` sets keepalive for every federate.
- Stale own claim: Reactor Model (my c1dd83f) said "this project's federates do starve". Since f5740fc a federated LF program runs with keepalive (023 `FederatedProgramKeepsAlive`); only a DSL federation without keepalive ends on `noMoreInput` (documented deviation). Fixed.
- Deflake Real-Time Scenarios listed 016/019 flakes as open; Feature Review now counts them resolved (9ab32ae stop-bound oracle, 818d291 `IO.blocking`). Added an update note; the two named 016 scenarios were not named in those commits, and 017 `StpViolation` cold start stays open.
- Script: `python3 scripts/wiki-lint.py` clean (63 articles); pathcheck flags are known false positives; millcheck and `> Raw:` checks clean.

## [2026-12-06] learn | Federation keepalive, two-phase start, one federate fails
- Federation Implementation: Keepalive section (016 `FederateKeepsAlive`, every federate keeps alive as lfc FedGenerator; gotcha: send the NET before the keepalive test, else an idle centralized federate hangs the stop consensus; physical-link end markers removed). Cold-start lag fixed: build the program, then hello, then start tag (reactor-c order); 017 `StpViolation` uses a 100 ms start delay (reactor-c `DELAY_START` at 1/10 scale) and a 1 s timeout.
- Feature Interplay: per-federate `onUnhandledFault` (`StopFederation` default = project extension; `FailFederate` = reactor-c `MSG_TYPE_FAILED`, the others run on); runners no longer cancel the other federates; `FederationFailed` holds each error.
- Feature Review 2026-12: keepalive and `StpViolation` marked fixed.
## [2026-12-06] lint | federation open items merge
- Script: `python3 scripts/wiki-lint.py` clean. Heuristic: stale "starve" and "end marker" claims rewritten by the branch; no orphans.

## [2026-12-06] learn | LF attribute @on_unhandled_fault
- LF Tools: `@on_unhandled_fault("fail_federate"|"stop_federation")` on a federate (own extension) carries 019's per-federate `OnUnhandledFault`; validator 022 (`UnhandledFaultPolicyNeedsFederate`, `UnknownUnhandledFaultPolicyIsError`), generator 023 (`FederateKeepsUnhandledFaultPolicy`), exporter 024 (`FailingFederatePolicyIsExported`, `DefaultFederatePolicyIsNotExported`); the exporter dropped it before.
- 023 runs a generated program with it (`examples-common/lf/generator/FailingFederate.lf`); with `"stop_federation"` the scenario fails (mutation check). 028 golden gained one row.
## [2026-12-06] lint | LF attribute merge
- Script: `python3 scripts/wiki-lint.py` clean; no orphans; LF Tools row date already 2026-12-06.

## [2026-12-06] lint | federation keepalive and per-federate failure (f549a30..e8d55ac)
- Stale own claim again: Reactor Model (f549a30) said a DSL federation without keepalive ends a federate on `noMoreInput`. Since b7f6aea every federate keeps alive (`Engine.scala` `keepalive = cfg.keepalive || coord.link.isDefined`, spec 016 `FederateKeepsAlive`). Fixed.
- Deterministic Supervision said an unhandled fault in a federate stops the federation; that is the default policy only. With `OnUnhandledFault.FailFederate` only that federate fails (019 `UnhandledFaultFailsOnlyItsFederate`). Added.
- Feature Interplay, Federation Implementation, LF Tools and Feature Review were updated upstream and agree.
- Script: `python3 scripts/wiki-lint.py` clean (63 articles); pathcheck flags are known false positives; millcheck and `> Raw:` checks clean.

## [2026-12-06] learn | Typelevel benchmark; own worker threads per real-time enclave
- Benchmark: JMH module `bench` (`./mill bench.runJmh`; `ReactionBench`, `BodyBench`). `IO.blocking` per body cost +21–53 % per reaction over plain `IO`; replaced by own worker threads per real-time enclave (`Runtime.onOwnThreads`, as reactor-c workers): +6–14 % over plain `IO`, faster than `IO.blocking` in every shape. 016 SlowAtRequestedStop 0/40 under 64 burners (5/40 with neither fix). Numbers in Runtime Implementation (Benchmarks).
- Gotcha: `evalOn` a pool shut down in `Resource` release lost a fiber and hung 019; the pool now ends idle threads after 1 s instead (Implementation Gotchas).
- Open question: `workers > 1` is slower than 1 for trivial bodies on both runtimes (ZIO 16.8 µs per reaction).
## [2026-12-06] lint | benchmark merge
- Script: `python3 scripts/wiki-lint.py` clean. Heuristic: Feature Review merge conflict resolved (StpViolation fixed, own threads noted).

## [2026-12-06] lint | JMH bench and own threads per real-time enclave (588e9fa..83d9e5f)
- Scala Project Setup's module table and family rule did not list the new `bench` module (JMH 1.37 via `mill-contrib-jmh`, depends on both runtimes, as AGENTS.md now says). Added.
- Deflake Real-Time Scenarios (my f549a30 note) said Typelevel real-time bodies run with `IO.blocking` and 017 `StpViolation` was open; both changed the same day (`Runtime.onOwnThreads`; hello after the build). Updated.
- Runtime Implementation, Federation Implementation, Implementation Gotchas and Feature Review were updated upstream and agree.
- Script: `python3 scripts/wiki-lint.py` clean (63 articles); pathcheck flags are known false positives; millcheck and `> Raw:` checks clean.

## [2026-12-06] query | Why scala-reactors' choices on the theory gaps
- Added "Why these choices" to Reactor Theory: Gaps: five ordered rules (determinism, no silent loss, formal source, reactor-c, lfc-valid programs unchanged) and the weak points (`update`, coordination default, fast-mode enclave stop tag, heartbeat).
## [2026-12-06] lint | theory gaps rationale
- Script clean; heuristic: no contradiction with docs/features deviations.

## [2026-12-06] lint | Reactor Theory Gaps rationale (33b5855..86e1519)
- Checked the new "Why these choices" section: `heartbeatPeriod` is 5 ms (`Engine.scala`), the generator's default coordination is decentralized (023 `CoordinationDefaultsToDecentralized`). The keepalive row omitted that every federate keeps alive since b7f6aea; added.
- Script: `python3 scripts/wiki-lint.py` clean (63 articles); pathcheck flags are known false positives; millcheck and `> Raw:` checks clean.

## [2026-12-06] ingest | reactor-c NP scheduler and reactor-cpp scheduler worker dispatch → raw/runtimes/2026-12-06-reactor-c-cpp-worker-dispatch.md
## [2026-12-06] learn | workers > 1 overhead
- Root cause (JFR): zio `Async.start` = a new OS thread per call (120 010 thread starts for fanW4); Typelevel `parTraverseN` on its own pool (453 584 parks in 4 s, mostly `LinkedBlockingQueue.poll`).
- Fix `LevelPool` (core, both runtimes): the driver runs reactions itself; helpers take reactions from one atomic counter and are woken only for ≥ 20 µs of measured work per thread (project addition; upstream does not estimate cost). Paired JMH: Typelevel fanW4 358 → 67 ms, zio fanW4 1671 → 48 ms; heavyW4 kept (2.5–2.7× over 1 worker). Runtime Implementation (Parallel levels, Benchmarks; open question closed), Implementation Gotchas, ZIO Blocks.
- Open: Typelevel virtual-time (`TestControl`) path still forks a fiber per reaction (tests only).
## [2026-12-06] lint | worker overhead merge
- Script: `python3 scripts/wiki-lint.py` clean; new raw file linked from Runtime Implementation.

## [2026-12-06] lint | index date of ZIO Blocks bumped (updated by the worker overhead fix)

## [2026-12-07] lint | LevelPool merge (72892df..cdde802)
- Runtime Implementation named reactor-c's `_lf_sched_try_advance_tag_and_distribute`; the raw source (`raw/runtimes/2026-12-06-reactor-c-cpp-worker-dispatch.md` line 119) has `_lf_scheduler_try_advance_tag_and_distribute`. Fixed.
- Other names checked: `LevelPool` (core, `LevelPoolSuite`) exists; JFR events (`jdk.ThreadPark`), JDK and zio-blocks internals (`ThreadPoolExecutor.getTask`, `AsyncRunner.startEval`) are external. New raw is linked from Runtime Implementation.
- Script: `python3 scripts/wiki-lint.py` clean (63 articles); pathcheck flags are known false positives; millcheck and `> Raw:` checks clean.

## [2026-12-07] learn | update keeps min_spacing; centralized default coordination
- Owner decisions (interview 2026-12-07) on the weak points of Reactor Theory: Gaps: (1) `update` removes a queued L, then defers against the event before L (P); with L gone, as defer. (2) `coordination` defaults to centralized, as LF, in the generator and the DSL. (3) fast-mode stop window; (4) pull-based horizons: in progress.
- (1): spec 006 rules UpdateRemovesPrevious, UpdateKeepsTag, UpdateDefersFromPrior, UpdateDefersWhenGone; SpacingHolds without exception; engine `priorTag`; models in LogicalActionSteps and PhysicalActionSteps (007 shares the rule). Case F now 0@(20,0), 2@(30,0).
- (2): two 023 STP scenarios needed `coordination: decentralized` (STP fallback is decentralized only), as upstream LF tests write it.
- Updated: Action Collision Semantics, Actions and Timers, LF Tools, Federation Implementation.
## [2026-12-07] lint | update and coordination default
- Script clean. Heuristic: Reactor Theory: Gaps (archive) still lists both points as weak; left as a snapshot, the log records the change. 016 TagStartsAfterMaxwait failed once on ZIO under load (45 ms latency vs 60 ms wait), unrelated (explicit decentralized); known open 016 flakes.

## [2026-12-07] learn | Fast-mode stop window for enclaves
- Owner decision (point 3): fast mode stops at the request tag delayed by `RunConfig.stopLookahead` (default 0), and no enclave starts a tag at or after another live enclave's earliest tag delayed by it. Spec 015 rules FastStopAfterLookahead, EnclaveStartsTag (new requires), StopAllEnclaves now real time only.
- Mutation check: with the window off, 1 of 40 parallel fast runs gave another trace, and lookahead 10 ms ran to the timeout (1 s): the scenarios see the old bug.
- Updated: Runtime Implementation (enclave stop, determinism notes, stale `update` note).
## [2026-12-07] lint | stop window
- Script clean; heuristic: Runtime Implementation no longer claims a fast-mode stop race or an `update` spacing gap.

## [2026-12-07] learn | LevelPool spin-then-park
- Gap of heavyW4 (2.6×, not 4×): the bound for 10 equal reactions on 4 threads is 3.3×. Probe on a quiet machine: 105 µs per level vs ideal 93 µs; helper start 7 µs, end barrier 4.3 µs. Fix: helpers and driver spin 50 µs before they park (`LevelPool.Spin`, project addition; reactor-c/cpp use a semaphore). Probe 96 µs; JMH heavyW4 16.8 → 13.7 (Typelevel), 15.0 → 12.8 ms (zio), 2.8× over 1 worker; trivial shapes unchanged within noise.
- Under load 50 on 16 CPUs levels go serial (a woken helper takes the driver's CPU). Runtime Implementation (Parallel levels, Benchmarks, Open questions).

## [2026-12-07] lint | LevelPool spin-then-park
- Upstream claim checked against `raw/runtimes/2026-12-06-reactor-c-cpp-worker-dispatch.md` (`lf_semaphore_acquire`). Index date updated. Script result below.

## [2026-12-07] learn | Pull-on-demand horizons and NETs
- Owner decision (point 4): no heartbeat. Decentralized receivers send `Frame.Pull(edge, until)`; the RTI sends `Frame.PullNet(until)` when a grant waits. The sender republishes now and arms one republish when its physical floor reaches the tag. Spec 016 HorizonOnDemand, 017 NetOnDemand; `Link.floor_bounded`, `FederateState.floor_bounded`.
- Measured, idle physical sender, 100 ms: heartbeat 24 horizons (decentralized), 23 horizons + 23 NETs (centralized); pulls 6, and 7 + 5. Mutation check (no pullable links, no floor-bounded federates): a 10 ms ticking receiver ran ticks 10-60 ms more than 40 ms late.
- Test gotcha: FedSink ticks still all appear without pulls (they come in a burst at the sender's end), so the scenario checks lag, not only values.
- Updated: Federation Implementation (pull on demand; open question resolved), Feature Interplay (mutations), Reactor Theory: Gaps (status note after the snapshot).
## [2026-12-07] lint | pull on demand
- Script clean. Heuristic: no wiki page or doc still claims a 5 ms heartbeat except as history; index dates updated.

## [2026-12-07] lint | update policy, centralized default, fast stop window, pull horizons (2ce10a6..13a7c5f)
- Reactor Theory Gaps got a status note that all four "not the best" items changed, but two rows still contradicted it: the `update` gap said the defer fallback is "implemented nowhere", and the decision table said "min_spacing not kept; open". Updated both.
- Feature Interplay called decentralized "this generator's default"; it is centralized since dd87151. Fixed.
- No other article still mentions the 5 ms heartbeat as current; Federation Implementation and Runtime Implementation were updated upstream (`stopLookahead`, `Frame.Pull`/`PullNet` exist in core).
- Script: `python3 scripts/wiki-lint.py` clean (63 articles); pathcheck flags are known false positives; millcheck and `> Raw:` checks clean.

## [2026-12-07] ingest | Safe Mode, Capture Checking and Related Safety Features
- New: Safe Scala for scala-reactors (project)
- Updated: Scala 3 Features for a Reactor DSL (pointer: safe mode, cc syntax changes)
- Updated: Scala 3 Reactor Runtime: Design Options (Option B pointer)
- Raw: 16 sources in raw/scala/ (safe mode reference, PRs, SafeRefs, release posts, paper, TACIT, talks, caps source, nightly) and first-hand experiments (raw/scala/2026-12-07-safe-mode-reactor-dsl-experiments.md)

## [2026-12-07] lint | safe-mode ingest: 0 errors, 0 auto-fixed
- Script: `python3 scripts/wiki-lint.py` clean.
- Heuristic: Scala 3 Features for a Reactor DSL still shows the 3.10.1 cc experiment with `ExclusiveCapability`; still valid (rerun not needed), now points to the new article for current syntax. Design Options says cc must stay out of core; the new article agrees (second artifact). No orphans: both new articles are linked from older ones.

## [2026-12-07] learn | Safe DSL implemented (feature 033)
- Raw: raw/scala/2026-12-07-safe-dsl-implementation-experiments.md (E11–E17).
- Updated: Safe Scala for scala-reactors (status, implementation table, decisions), Safe Mode and Capture Checking (gotchas), Scala Project Setup (module `safe`, `-experimental` on features), Allium Features (033).

## [2026-12-07] lint | safe DSL: 0 errors, 0 auto-fixed
- Script: `python3 scripts/wiki-lint.py` clean.
- Heuristic: "Scala Design Options" says experimental flags stay out of `core`: still true (`safe` is separate; `core` gained only `LiveContext` and `CanEqual`). The research article's old "open questions" are now decisions. No orphans.

## [2026-12-07] learn | Safe Scala and capture checking project-wide
- Raw: raw/scala/2026-12-07-project-wide-safety-flags-experiments.md (E18–E24).
- Updated: Safe Scala for scala-reactors (project-wide table, safe DSL scope, typed reads), Safe Mode and Capture Checking (gotchas: `this` of open classes, pure body types, per-file cc, eta-expanded proxies), Scala Project Setup (flags), Allium Features (033).

## [2026-12-07] lint | project-wide safety: 0 errors, 0 auto-fixed
- Script: `python3 scripts/wiki-lint.py` clean.
- Heuristic: "Scala Design Options" and the old research layers said cc must stay out of `core`; superseded by the owner's decision, recorded in Safe Scala for scala-reactors ("Project-wide"). The `-Wvalue-discard` advice in Layer 0 stays as advice for users only (rejected for the build, E19). No orphans: the new raw file is linked from two articles.

## [2026-12-08] learn | Deflake real-time scenarios of 016, 017 and 019
- Method: wiki skill Deflake Real-Time Scenarios; temporary `ReproLoop` munit suites (deleted), machine already at load average 30 to 120 (other Lean builds), plus 32 or 64 `yes` burners.
- Baseline (`./mill features-<family>.test.testOnly reactors.features.<family>.ReproLoop`): Typelevel 1 of 20, ZIO 6 of 40 failed, all on 016 TagStartsAfterMaxwait (1 to 6 tardy messages; the cold first run had all six tardy). 019 TardyMessageIsFault and DistributedCountPhysical did not fail warm; DistributedCountPhysical (centralized) lost its value in a cold loaded JVM.
- Fixes: 016 maxwait scenario: after/absent_after 300 ms, `msgAtTag(150 ms)` (delivery anchored to the tag), oracle on recorded delivery times (`FederationSupport.Delivered`), start delay 100 ms, timeout 600 ms. DistributedCountPhysical: LF's 1 s timeout. HorizonOnDemand/NetOnDemand: no timeout, the receiver (`FedPorts.StoppingSink`) stops at 100 ms. 019 TardyMessageIsFault: `InterplaySteps.GatedGuardedPipeline` (latches).
- Mutation checks: absent_after minus the link delay → "the message for (300 ms, 0) reached the sink at 450 ms, before its deadline, but was tardy"; `pullable` empty or no `PullNet` → TimeoutException (run blocks).
- Proof: cold, 6 fresh JVMs × 3 runs, +32 burners: 18 of 18 pass. Warm, 40 runs per family, all six scenarios, +64 burners (load average 56 to 76): 80 of 80 pass. `./mill __.checkFormat && ./mill __.test` green. Loaded `./mill features-typelevel.test + features-zio.test` (+32 burners): 016/017/019 pass; 031 CommandLineOverride failed once on ZIO (open, recorded in the skill page).
- Updated: Skill: Deflake Real-Time Scenarios (cases, procedure, gotchas; open section closed), Federation Implementation; docs 016, 017, 019.

## [2026-12-08] lint | deflake 016/017/019
- Script: `python3 scripts/wiki-lint.py` clean. Heuristic: no page still states the 40 ms tick bound or the 45 ms/60 ms maxwait scenario as current (Federation Implementation history notes say "since 2026-12-08"); index row of the skill page updated.


## [2026-12-08] learn | Core DSL is the safe DSL; module safe deleted
- Raw: raw/scala/2026-12-08-core-safe-dsl-experiments.md (E25–E33).
- Updated: Safe Scala for scala-reactors (new section "Core Is the Safe DSL", owner decisions), Safe Mode and Capture Checking (making a library safe-callable: top-level defs, companions, Array, Vector quirk, shadowed aliases), Allium Features (033 row).
- Features: 033 rewritten (DynamicEffectsCheckedAtRunTime, SafeSourceAccepted, GeneratedCodeIsSafe); 002 run-time rules are the backstop; 023 PhysicalAttributeGivesPhysicalTime; 024 PhysicalReactionIsExported; notes in 007, 009, 014, 030, 031 docs.

## [2026-12-08] lint | core safe DSL: 0 errors, 0 auto-fixed
- Script: `python3 scripts/wiki-lint.py` clean.
- Heuristic: Safe Scala for scala-reactors still describes module `safe` in its 2026-12-07 sections; kept as history under a status note that points to the new section. Safe Mode and Capture Checking says safe mode is not a determinism check: still true (BodyCheck does that). Scala Design Options and Runtime Implementation do not mention module `safe`: nothing to fix.

## [2026-12-08] learn | connections are untyped
- Probe: a connection from `Output[Int]` to `Input[String]`, and a reversed one, compile; recorded with further candidates in Safe Scala for scala-reactors.

## [2026-12-08] lint | connections note: 0 errors, 0 auto-fixed
- Script: `python3 scripts/wiki-lint.py` clean. Heuristic: no contradiction; the note is in the open list.

## [2026-12-08] ingest | typed connections experiments
- Raw: `raw/scala/2026-12-08-typed-connections-experiments.md` (E34–E37). Updated: Safe Scala for scala-reactors (section Typed Connections, owner decision).
- Code: `connect` typed by `Reactor.Source`/`Target` (value type, direction, level); `connectDynamic` untyped; 033 rules ConnectionTypeMismatchRejected, ConnectionLevelRejected; 003 notes the compile-time check.

## [2026-12-08] lint | typed connections: 0 errors, 0 auto-fixed
- Script: `python3 scripts/wiki-lint.py` clean. Heuristic: the open-question list of Safe Scala for scala-reactors no longer lists typed connections as a candidate; no contradiction with 003.

## [2026-12-08] ingest | opaque physical time
- Raw: `raw/scala/2026-12-08-physical-time-type-experiments.md` (E38). Updated: Safe Scala for scala-reactors. Code: `PhysicalTime` in `Time.scala`, `Dsl.scala` `physicalNow`/`physicalTime`/`physicalElapsed`; 033 rule PhysicalTimeIsNotLogicalTime.

## [2026-12-08] lint | opaque physical time: 0 errors, 0 auto-fixed
- Script clean. Heuristic: 009 and 033 docs name the new type; no article claims `physicalNow` is a `Long`.

## [2026-12-08] ingest | codec derivation
- Raw: `raw/scala/2026-12-08-codec-derivation-experiments.md` (E39). Updated: Safe Scala for scala-reactors. Code: `Codec.scala`; 016 doc and scenario; 033 rule LinkWithoutCodecRejected.

## [2026-12-08] lint | codec derivation: 0 errors, 0 auto-fixed
- Script clean. Heuristic: 016 doc lists the new givens; no article says a case class needs a hand-written codec.

## [2026-12-08] learn | typed mutation effects: Mutation[+A, -N], Needs[-K], scala.Precise (E40-E42)
- Raw: raw/scala/2026-12-08-typed-mutation-effects-experiments.md. Updated: project/safe-scala-for-reactors.md, scala/scala3-features-for-reactor-dsl.md, index.md.

## [2026-12-08] lint | typed mutation effects: 0 errors, 0 auto-fixed
- Script clean. Heuristic: 033 and 012 docs name the new rule; no article says mutation effects are checked only at run time.

## [2026-12-08] learn | immutable messages with separation checking: take, give, Copy (E43-E46)
- Raw: raw/scala/2026-12-08-separation-checking-messages-experiments.md. Updated: project/safe-scala-for-reactors.md, scala/safe-mode-and-capture-checking.md, index.md.

## [2026-12-08] lint | separation checking: 0 errors, 0 auto-fixed
- Script clean. Heuristic: 023 and 033 docs name the new import; the limits (explicit field types, no element read in a pure body, unchecked `set`) are in the 033 doc and the project article.

## [2026-12-08] learn | mutations as a capability (MutCtx) instead of a monad; CanThrow probes (E47-E48)
- Raw: raw/scala/2026-12-08-mutctx-and-canthrow-experiments.md. Updated: reactors/mutations.md, project/safe-scala-for-reactors.md, scala/scala3-features-for-reactor-dsl.md, index.md.

## [2026-12-08] lint | MutCtx: 0 errors, 0 auto-fixed
- Script clean. Heuristic: no article still shows a `for`/`yield` mutation or `Mutation.effects`; 012 and 033 docs show direct style; the Precise lesson is kept as history.

## [2026-12-08] learn | checked exceptions: `.throws[X]` gives `CanThrow[X]`, supervision required (E49-E52)
- Raw: raw/scala/2026-12-08-throws-builder-experiments.md. Updated: project/safe-scala-for-reactors.md, scala/safe-mode-and-capture-checking.md, scala/implementation-gotchas.md, scala/project-setup.md, index.md.

## [2026-12-08] lint | checked exceptions: 0 errors, 0 auto-fixed
- Script clean. Heuristic: 013, 023 and 033 docs name the new rules; the safe-mode article now records that safe mode does not close `unsafeExceptions`; the Mill stale-macro gotcha is in project-setup.

## [2026-12-19] learn | context escape closed at compile time; watchdog handlers get `ClockCtx` (E53-E59)
- Raw: raw/scala/2026-12-19-context-escape-and-watchdog-ctx.md. Updated: project/safe-scala-for-reactors.md, scala/safe-mode-and-capture-checking.md, project/allium-features.md, index.md.

## [2026-12-19] lint | context escape and ClockCtx: 0 errors, 0 auto-fixed
- Script clean. Heuristic: no article still says watchdog handlers get `PhysicalCtx`; 014 and 033 docs name the new rules; the mode-effect deviation of watchdog handlers is now listed in 014 and 033; the old layer-0 note (run-time close) stays as history.

## [2026-12-19] ingest | capture checking sources: reference pages (basics, classes, polymorphism members, advanced, checked exceptions, mutability delta), compiler path tests, Capturing Types (TOPLAS 2023), Degrees of Separation (OOPSLA 2024), What's in the Box (2025), System Capybara (2026)
- Raw: raw/scala/2026-12-19-scala3-ref-cc-*.md, raw/scala/2026-12-19-scala3-tests-path-capabilities.md, raw/scala/2023-11-01-toplas-capturing-types.md, raw/scala/2024-04-29-oopsla-degrees-of-separation.md, raw/scala/2025-09-09-arxiv-whats-in-the-box-capless.md, raw/scala/2026-07-10-arxiv-system-capybara-separation.md. Compiled into scala/ports-as-capabilities.md.

## [2026-12-19] learn | ports as capabilities: research prototype `capports` (E80-E95)
- Raw: raw/scala/2026-12-19-ports-as-capabilities-experiments.md. New: scala/ports-as-capabilities.md. Updated: scala/safe-mode-and-capture-checking.md, project/safe-scala-for-reactors.md (See Also), index.md. Decision: research module, not a feature (no Allium spec).

## [2026-12-19] lint | ports as capabilities: 0 errors, 0 auto-fixed
- Script clean. Heuristic: new article linked from two articles and the index; verdicts cite experiment numbers; no contradiction with E25 (inferred effect sets widen) — E87 repeats it for capture-set parameters.

## [2026-12-19] learn | effect capabilities: `uses[Io]`, `uses[Rng]`, replay of pure reactions (E60-E66)
- Raw: raw/scala/2026-12-19-io-and-rng-capabilities.md. Updated: project/safe-scala-for-reactors.md, scala/safe-mode-and-capture-checking.md, scala/implementation-gotchas.md, project/allium-features.md, index.md. Feature 034 (spec, doc, scenarios).

## [2026-12-19] lint | effect capabilities: 0 errors, 0 auto-fixed
- Script clean. Heuristic: 033 still says safe mode rejects I/O (true; 034 adds the check for every source); Layer 5 now points to the replay complement; no article claims bodies may print. allium-features status counts (2026-12-06) are old; 034 added as a dated note.

## [2026-12-19] lint | merge of context escape (E53-E59) into effect capabilities: 0 errors, 0 auto-fixed
- Script clean. Heuristic: both BodyCheck rule lists are documented (033 and 034); the 034 test that reached a capability through `val c = summon[...]` now uses a helper outside the body (recorded in project/safe-scala-for-reactors.md).

## [2026-12-19] learn | separation checking in the engine: probes, Dag (E70-E73)
- Raw: raw/scala/2026-12-19-engine-separation-checking.md. Created: scala/engine-separation-checking.md. Updated: index.md.

## [2026-12-19] lint | engine separation checking: 0 errors, 0 auto-fixed
- Script clean. Heuristic: the new article links the safe-mode article; it does not contradict the E43 note (separation checking rejects `var` in non-Mutable classes).

## [2026-12-19] learn | LevelPool under separation checking; two compiler gotchas (E74-E75)
- Raw: raw/scala/2026-12-19-engine-separation-checking.md. Updated: scala/engine-separation-checking.md.

## [2026-12-19] lint | LevelPool: 0 errors, 0 auto-fixed
- Script clean. Heuristic: runtime-implementation.md describes LevelPool behaviour only (wake rule, grain), which did not change; no edit needed.

## [2026-12-19] learn | Engine.scala under separation checking (E76-E79)
- Raw: raw/scala/2026-12-19-engine-separation-checking.md (E76 shared-only `Wake` callback, E77 classifier limits and effects as data, E78 lambdas over read-only elements and storing a read-only parameter, E79 result). Updated: scala/engine-separation-checking.md (patterns, gotchas, status, counts), scala/safe-mode-and-capture-checking.md (See Also), index.md.

## [2026-12-19] lint | Engine separation checking: 0 errors, 0 auto-fixed
- Script clean. Heuristic: runtime-implementation.md, deterministic-supervision.md and deflake-real-time-scenarios.md name `Buffer.after` by behaviour (deferred effects); still true (now `After` data). Replay.scala doc says `after` entries are closures: stale, fixed in the next commit.

## [2026-12-19] lint | Engine cast removed, Replay doc fixed: 0 errors, 0 auto-fixed
- Script clean. engine-separation-checking.md counts updated (`asInstanceOf` 11 → 10 in Engine.scala).

## [2026-12-10] learn | zio-blocks snapshot with #2065
- zio/zio-blocks#2065 merged 2026-12-09, after release 0.0.58. Build moved to `0.0.58+6-82201d4f-SNAPSHOT` (`Common.repositories` adds the snapshots repository) and dropped `-Wconf:msg=Catching Throwable:s` from `runtime-zio`. Checks: `__.compile`, `__.checkFormat`, `__.test` green. #2057 still open. dotty-cps-async still 1.4.0, so the unused-parameter `-Wconf` stays.
- Gotcha: the snapshots `maven-metadata.xml` can lag; the CI job log is the source of truth.
- Updated: ZIO Blocks, Scala Project Setup, index.

## [2026-12-10] lint | zio-blocks snapshot
- Script: `python3 scripts/wiki-lint.py`. Heuristic: no page still says the `Catching Throwable` `-Wconf` is needed or that #2065 is a draft; Federation Implementation mentions 0.0.57 only as the version checked for the missing socket API (still true).

## [2026-12-15] learn | dotty-cps-async 1.4.1 crash
- Tried overriding dotty-cps-async to drop the last `-Wconf`: 1.4.2 is not on Maven Central; 1.4.1 crashes the compiler on `runtime-zio` (`InferAsyncArg_this`, pickler). Reverted. zio-blocks #2092 (1.4.1) is red. #2057 still unreviewed; zio-blocks 0.0.59 not released.
- Updated: ZIO Blocks, index.

## [2026-12-15] lint | dotty-cps-async status
- Script: `python3 scripts/wiki-lint.py`. Heuristic: the ZIO Blocks Build section still says the unused-parameter `-Wconf` is needed (true); no page claims 1.4.1 is usable.

## [2026-12-15] learn | dotty-cps-async 1.4.2 on GitHub Pages
- 1.4.2 is not missing from Maven Central by mistake: the release notes say the Central monthly limit delays it; it is in https://dotty-cps-async.github.io/maven-repo/ now. Pinned 1.4.2 from there: compile clean without the unused-parameter `-Wconf`, zio tests green; pin reverted. Comment posted on DCA PR #250.
- Updated: ZIO Blocks.

## [2026-12-15] lint | dotty-cps-async 1.4.2
- Script: `python3 scripts/wiki-lint.py`. Heuristic: the earlier "not on Maven Central yet" now states the reason; no contradiction with the log.

## [2026-12-15] lint | dotty-cps-async index summary
- Script: `python3 scripts/wiki-lint.py`. Heuristic: the ZIO Blocks index summary said "wait for 1.4.2", but 1.4.2 is out and verified; it now says to wait for zio-blocks to use it. No other page mentions dotty-cps-async; the `-Wconf` notes in Scala Implementation Gotchas are about other warnings.

## [2026-12-15] learn | dotty-cps-async 1.4.2 on Maven Central
- DCA #250: the maintainer got approval from Maven Central support and published 1.4.2. `runtime-zio` pins `dotty-cps-async` 1.4.2 (`Versions.dottyCpsAsync`) and drops the unused-parameter `-Wconf`. Checks pass. Updated [ZIO Blocks](scala/zio-blocks.md).

## [2026-12-15] lint | dotty-cps-async pin
- Script: `python3 scripts/wiki-lint.py`. Heuristic: the "not on Maven Central yet" text is kept as history, with the later status after it; the index summary no longer says to wait.

## [2026-12-19] learn | zio-blocks snapshot 0.0.58+20-8bbf3635
- zio-blocks #2057 (approved, merged 2026-12-16) and #2095 (dotty-cps-async 1.4.2, merged 2026-12-15) are in snapshot `0.0.58+20-8bbf3635`. `build.mill` uses it and drops the own dotty-cps-async pin. The snapshot list again lacked the version; the CI log showed it published and Mill resolved it. Checks pass. Updated [ZIO Blocks](scala/zio-blocks.md), [Scala Project Setup](scala/project-setup.md).

## [2026-12-19] lint | zio-blocks snapshot
- Script: `python3 scripts/wiki-lint.py`. Heuristic: no page still names `82201d4f` as current or `dottyCpsAsync`; #2057 is no longer "open" in the index.

## [2026-12-19] ingest | LF playground and lfc examples
- Fetched 10 LF playground programs (ReflexGame, CarBrake, TrainDoor, Deadlines, Watchdog, Simultaneity, zero-delay cycles, CAL, HeartbeatBully, Furuta pendulum) and lfc test ModalActions into `raw/lingua-franca/2026-12-19-*.md`. Compiled into [Literature Examples](project/literature-examples.md).

## [2026-12-19] learn | literature-zio examples
- New module `literature-zio`: 13 hand-written DSL examples with READMEs (Mermaid) and munit suites. Decisions: not a feature (1:1:1 rule is for runtime behaviour), ZIO family only, `log` ports, `<name>Main`. Findings: the watchdog follows Asch et al. Fig. 3 (the playground order breaks with expiry at `(expiration, 0)`); bully is a plain bank (`link` lacks banks); Microsteps ends at (0, 5); cold JVM lags the first tag 31 ms (3 ms warm), so timing suites warm up and scale times; a stdin reader must stop at -1. Updated [Literature Examples](project/literature-examples.md), [Scala Implementation Gotchas](scala/implementation-gotchas.md), [Scala Project Setup](scala/project-setup.md).

## [2026-12-19] lint | literature examples
- Script: `python3 scripts/wiki-lint.py`. Heuristic: the new article links the raw sources, the gotchas page and the project setup; `DeadlinesSuite` cites the "JVM warm-up" section, which now exists; the Deflake skill and the gotcha agree (keep the cold first run in race loops, warm up only to measure a deadline).

## [2026-12-19] learn | assembly warnings in examples
- Width mismatch is a warning in `Assembly` and lfc: deterministic, extra channels unconnected, a silent logic bug. Added `AssemblySuite` to `literature-zio`: every example assembles with no warnings; a check that a mismatch does warn. The LF `Validator` adds only LF-text checks over the same assembly, so it is not run on DSL examples. Updated [Literature Examples](project/literature-examples.md).

## [2026-12-19] lint | assembly warnings
- Script: `python3 scripts/wiki-lint.py`. Heuristic: consistent with the width notes in [LF Tools](project/lf-tools.md) (validator warns on width mismatch, as upstream).

## [2026-12-19] learn | literature-zio ported to the safe DSL
- Merge of `main` into the safe-DSL branch: the 13 literature examples needed `withPhysicalTime` for `sleep`, `physicalElapsed`, typed helper contexts (`Ctx[log.type]`, `Ctx[out.Key]`), `derives CanEqual` on enums, `uses[Rng]` (reflex seed moved to `RunConfig.seed`), `uses[Io]` + `Io.println`, and `physicalSource` instead of threads in startup reactions. Test expectations unchanged. CarBrake presses came about 60 ms late when timed from the source thread's start (federated startup lags the start time); added `PhysicalHandle.startTime` (LF `lf_time_start()`). Incremental core compile gave stale capture-checking errors; `./mill clean core` fixed them. Updated [Literature Examples](project/literature-examples.md).

## [2026-12-19] lint | literature-zio port
- Script: `python3 scripts/wiki-lint.py`. Heuristic: the article's old claim "a write to an undeclared effect fails only when it runs" is now marked as before the port; the 007 document names `h.startTime`; the index row mentions the port.

## [2026-12-19] learn | no warnings in LF examples
- `lfs check` on all 131 files of `modules/examples-common/lf`: all `ok`, no warnings (`check` prints warnings to stderr and exits 0; a 2 → 3 width test file shows two warnings, from the validator and from assembly). Feature 027 `EveryLfFileValidates` now requires no warnings either: spec field `has_warnings`, scenario and step "without error or warning", doc. Feature scenario fixtures (e.g. `BankSteps`) build programs that warn on purpose, so a global ban would need a strict mode. `LevelPoolSuite` "back-to-back heavy levels" failed once in a full `./mill __.test` (helpers joined 70 of 200 levels, needs > 100): a CPU-load race; 5 of 5 passed alone and the full rerun passed. Updated [Literature Examples](project/literature-examples.md).

## [2026-12-19] lint | LF example warnings
- Script: `python3 scripts/wiki-lint.py`. Heuristic: [Allium Features](project/allium-features.md) needs no change (obligation id unchanged).

## [2026-12-19] learn | fail on warning (owner decision)
- Owner: a warning fails by default; ignoring it is opt-in per warning. Answers on scope (all tools), per-site granularity, `@allow` attribute, kebab ids, attributes on import/target, keepalive notice as info, unevaluated time as error. Inventory of ~25 warning sites. New [Fail on Warning, Allow per Site](project/fail-on-warning.md).

## [2026-12-19] lint | fail on warning
- Script: `python3 scripts/wiki-lint.py`. Heuristic: [LF Tools](project/lf-tools.md) and the 022 doc still describe warnings as non-fatal; they change with the implementation commit.

## [2026-12-19] learn | warning kinds and severities (fail on warning, stage A)
- `reactors.Warning` (16 kebab ids), `AssemblyWarning`, `Diagnostic.kind`, `Severity.Info`; render `warning[id]: ...`. Keepalive notice is info; unevaluated time (also target code) is an error. Warnings sit at their statement's position (interleaved and unspecified transition moved). Width dedupe: elaborator maps connections to LF statements, validator keeps the first per (kind, file, pos). New feature 033-warnings; 022 `UnevaluatedTimeIsError`, `WidthWarningReportedOnce`; 023 info. gen-scala stderr has no final newline (`show(errs).trim`), so scenarios use "contains". 019 `UnhandledFederateFaultStopsFederation` (ZIO, decentralized, real time) failed once in a full run and 1 of 3 alone ("final tag (100 ms, 0)"); still flaky, unrelated; the full rerun passed. Updated [Fail on Warning](project/fail-on-warning.md), [LF Tools](project/lf-tools.md), [Allium Features](project/allium-features.md).

## [2026-12-19] lint | warning kinds
- Script: `python3 scripts/wiki-lint.py`. Heuristic: [LF Tools](project/lf-tools.md) no longer calls the keepalive notice a warning; the fail-on-warning inventory matches the 16 ids; warnings still do not fail (stage C).

## [2026-12-19] learn | attributes on target and import (fail on warning, stage B)
- Grammar extension: `@attr` before `target` and `import`, as a soft prefix in both parsers (back off to the reactor when no keyword follows). New AST fields change `toString`, so the 020 and 028 reference hashes were regenerated (both families agree). Full runs failed twice in literature-zio real-time suites (`CarBrakeSuite` consistent wiring, `DeadlinesSuite` PeriodicDeadline) under machine load (load average 6–8 from other JVMs); each passed alone and the third full run passed. Updated [LF Tools](project/lf-tools.md), [Fail on Warning](project/fail-on-warning.md).

## [2026-12-19] lint | grammar extension
- Script: `python3 scripts/wiki-lint.py`. Heuristic: [LF Tools](project/lf-tools.md) "Upstream strictness" still true (the extension accepts more, rejects nothing upstream accepts).

## [2026-12-19] learn | fail by default, @allow (fail on warning, stage C)
- `Assembly.of` strict, `Assembly.lenient` reports; `Connection.allow`; LF `Allows` per tool kind set; `lfs check` and `gen-scala` exit 1 on a warning; generator writes `allow = Set(Warning.X)`, exporter writes `@allow`. Refinements: a DSL site is class + declaration index (instances share it); unused allow only for kinds the tool checks and only without other errors; `gen-scala` fails on the validator's warnings too (not on its errors). Fallout: test programs in 022 and 025 had real width mismatches (now `@allow`), literature `AssemblySuite`. New example `generator/AllowedMismatch.lf`. Updated [Fail on Warning](project/fail-on-warning.md), [LF Tools](project/lf-tools.md).

## [2026-12-19] lint | stage C
- Script: `python3 scripts/wiki-lint.py`. Heuristic: [LF Tools](project/lf-tools.md) no longer says `gen-scala` hides warnings; [Fail on Warning](project/fail-on-warning.md) status matches the code.

## [2026-12-19] lint | merge of main (fail-on-warning) into the safe-DSL branch
- Script: `python3 scripts/wiki-lint.py`: 69 articles, 0 errors. Heuristic: index conflict only (adjacent rows); kept both rows.

## [2026-12-19] learn | feature 007 covers PhysicalHandle.startTime
- New rule `OutsideReadsStartTime` in `specs/007-physical-actions.allium`, document section "Start time for source threads", scenario in `features/007-physical-actions/` (step `StartTimeSource` in `PhysicalActionSteps.scala`). Updated [Literature Examples](project/literature-examples.md): the handle's start time is epoch ns, compare with `System.currentTimeMillis`, not `System.nanoTime`.

## [2026-12-19] lint | feature 007 startTime
- Script: `python3 scripts/wiki-lint.py`. Heuristic: no other article claims that `startTime` lacks a spec.

## [2026-12-19] ingest | nightly capture-checking reference, System Capybara paper (full)
- Raw: `raw/scala/2026-12-19-arxiv-2607-09383-system-capybara.md` (full paper text; the 2026-07-10 file is an excerpt), `raw/scala/2026-12-19-nightly-cc-*.md` (pages and sections not saved before, changes since 3.10.1, nightly version `3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY`), `raw/scala/2026-12-19-nightly-relaxed-null-checks.md`, `raw/scala/2026-12-19-project-capybara-scala3-pr-22218.md`. Compiled into the redesign article in the next commit.

## [2026-12-19] lint | raw ingest
- Script: `python3 scripts/wiki-lint.py`. Heuristic: raw only; no article changed yet.

## [2026-12-19] learn | capability redesign decided
- New [Capability Redesign](project/capability-redesign.md): owner interview answers (pinned nightly, replace the DSL, per-reaction state, split views, `par`, run-time checks only for dynamic code) and the 5-phase plan.

## [2026-12-19] lint | capability redesign
- Script: `python3 scripts/wiki-lint.py`. Heuristic: [Safe Scala for scala-reactors](project/safe-scala-for-reactors.md) still describes the `Ctx[E]` DSL as current; it stays true until phase 2 lands, then it gets a superseded note.

## [2026-12-19] ingest | nightly compiler probes
- Raw: `raw/scala/2026-12-19-nightly-compiler-probes.md` (N1–N9). Scala 3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY vs 3.10.1 on branch `cc/nightly-probes`; probes in `modules/capports/probes/`. Updated [Ports as Capabilities](scala/ports-as-capabilities.md), [Separation Checking in the Engine](scala/engine-separation-checking.md), [Safe Scala for scala-reactors](project/safe-scala-for-reactors.md).

## [2026-12-19] lint | nightly compiler probes
- Script: `python3 scripts/wiki-lint.py`. Heuristic: the old "Open: update classes or self type" question in Ports as Capabilities is now answered (no); no other article claims the 3.10.1 limits are fixed.

## [2026-12-19] learn | phase 1: the project on the Scala nightly
- Raw: `raw/scala/2026-12-19-nightly-port-of-core.md` (P1–P10): the 88 `core` errors by class and fix; curried context-function literal regression (minimal repro R2), match-type context closure (R5, also on 3.10.1), checked `inline` arguments, `StoreReporter` API change; FederateLink tried and reverted. Updated [Separation Checking in the Engine](scala/engine-separation-checking.md), [Scala Implementation Gotchas](scala/implementation-gotchas.md), [Scala Project Setup](scala/project-setup.md) (pinned nightly, how to bump), [Capability Redesign](project/capability-redesign.md), [Safe Scala for scala-reactors](project/safe-scala-for-reactors.md) (body type).

## [2026-12-19] lint | phase 1 nightly port
- Script: `python3 scripts/wiki-lint.py`. Heuristic: [Ports as Capabilities](scala/ports-as-capabilities.md) and [Capability Redesign](project/capability-redesign.md) no longer imply that `core` fails on the nightly; [Safe Scala for scala-reactors](project/safe-scala-for-reactors.md) names the new body type; the `literature-zio` real-time suites are flaky under machine load on both compilers (P9), as [Deflake Real-Time Scenarios](skills/deflake-real-time-scenarios.md) expects.

## [2026-12-19] learn | phase 2a: the capability DSL `reactors.cap`
- Raw: `raw/scala/2026-12-19-phase2a-cap-dsl.md`: probes Q1–Q8 (uses as classifiers / global objects / inline fail; `Ctx & Io` lets the context escape; a capability-typed type argument makes every body capture `any`; `Context[K]` with markers works), S-snippets (escape per context kind, safe mode allows Random and `Instant.now`, `give` needs separation checking), `inMode` closure sees fields `.rd`, state owner refinement, `setMode` name clash with generated LF code, Zinc enum glitch. New [The Capability DSL](scala/capability-dsl.md); updated [Capability Redesign](project/capability-redesign.md) (2a done, 2b open, new compiler limits).

## [2026-12-19] lint | phase 2a cap DSL
- Script: `python3 scripts/wiki-lint.py`. Heuristic: [Capability Redesign](project/capability-redesign.md) design item 2 says `Ctx ?->{C} Unit`; the implemented body is `(Context[K], Uses[U], CanThrow[X]) ?->{C} Unit` (noted in the 2a status and the new article). The old-DSL body type is not open to the intersection escape (probe), so [Safe Scala for scala-reactors](project/safe-scala-for-reactors.md) needs no change.

## [2026-12-19] learn | merge of main (warnings stages A–C) into the capability branch
- Merged origin/main (d213831, 156e856, 40f170c). Feature numbers clashed: main has 033-warnings. Renumbered ours: 033-safe-dsl → 034-safe-dsl, 034-effect-capabilities → 035-effect-capabilities (specs, docs, features, steps, wiki links).
- Typed `connect`/`broadcast`/`connectPhysical` and `MutCtx` mutations now take main's `allow: Set[Warning]`. `Warning` enum and companion need `@caps.assumeSafe` (generated `AllowedMismatch` references `Warning.WidthMismatch` from safe code). Golden `parsers.tsv` regenerated.
- Checks: `./mill clean`, `./mill __.checkFormat && ./mill __.test`: 245 suites; flaky on load: literature-zio DeadlinesSuite, CarBrakeSuite (pass alone), features 016 PhysicalLink (passes on rerun).

## [2026-12-19] lint | merge
- Script: `python3 scripts/wiki-lint.py`: 71 articles, 0 errors. Heuristic: feature numbers in [Safe Scala](project/safe-scala-for-reactors.md), [Capability Redesign](project/capability-redesign.md), [Allium Features](project/allium-features.md) updated; old log entries keep their numbers (history).

## [2026-12-19] learn | phase 2b: split views, banks, par, level-parallel assembly, mutations, freeze
- Raw: `raw/scala/2026-12-19-phase2b-cap-dsl.md`: probes b2–b12, compiler findings F1–F7 with minimal repros and upstream search (F2 → scala/scala3#26586 open, F3 related #26665 open, F6 → #22613 open item, F7 → #27533 open; F1, F4, F5 no issue found), engine results, perf smoke (3.9x on 4 workers).
- New [Level-Parallel Assembly](scheduling/level-parallel-footprints.md). Updated [The Capability DSL](scala/capability-dsl.md) (2b API, misuse rows, tests, limits), [Capability Redesign](project/capability-redesign.md) (2b done, limits), [Separation Checking in the Engine](scala/engine-separation-checking.md) (pointer).
- Checks: `./mill clean`, `./mill __.reformat`, `./mill __.checkFormat && ./mill __.test`: 1894/1894 tasks, 0 failed. `LevelPoolSuite` timing test failed once under load in an earlier `core.test` run, passed 3/3 alone.

## [2026-12-19] lint | phase 2b
- Script: `python3 scripts/wiki-lint.py`. Heuristic: [The Capability DSL](scala/capability-dsl.md) overview no longer names `Reactor.toCore` (now `private[cap]`; `Program.of(main).root`); its "Limits (phase 2a)" list no longer lists 2b as open; [Capability Redesign](project/capability-redesign.md) 2b status matches the code; new article linked from index, DSL, redesign and engine articles.

## [2026-12-19] ingest | upstream status of capture-checking bugs and gaps
- Raw: `raw/scala/2026-12-19-upstream-cc-issue-search.md`: probes Q6, P7a, P7b, P7fix, P8, I10, I10b, A3 re-run on 3.10.1 and the pinned nightly (plus a nightly-date bisect), scala/scala3 issue and PR matches for 12 items.
- New [Capture-Checking Compiler Issues and Upstream Status](scala/capture-checking-compiler-issues.md): one register for phases 1, 2a and 2b (F1–F7). Owner rule: document and link upstream; owner chose "document only" (no new upstream issues).
- Findings: Q6 (intersection escape) is a soundness regression since 3.10.2-RC3 / nightly 2026-11-19, no upstream issue; by-name block read-only (I10) is a nightly 12-18 regression, no issue; A3 is intended (#27643); P7a probably intended (#27775).

## [2026-12-19] lint | compiler issues register
- Script: `python3 scripts/wiki-lint.py`. Heuristic: new article linked from index, [Capability Redesign](project/capability-redesign.md) (known limits), [The Capability DSL](scala/capability-dsl.md), [Separation Checking in the Engine](scala/engine-separation-checking.md), [Scala Implementation Gotchas](scala/implementation-gotchas.md), [Safe Mode](scala/safe-mode-and-capture-checking.md); no contradictions with the limits lists (they keep the repros, the register keeps upstream state).

## [2026-12-19] learn | phase 3 step 1: the LF generator emits the capability DSL
- Raw: `raw/scala/2026-12-19-phase3-port.md`: what changed in the generator and the LF examples, golden changes and why (028 parsers.tsv; WatchdogAction trace: level-parallel assembly reorders two independent reactions), probe P1 (read-only channel views), compiler findings P3-F8 (lambda over a reactor type argument, related scala/scala3#27566), P3-F9 (Vector of fields to a capset-variable parameter, related #26586), P3-F10 (public val of `Federate[R]`, related #27566), separation notes.
- Updated [Capture-Checking Compiler Issues](scala/capture-checking-compiler-issues.md) (rows P3-F8–P3-F10), index.
- Checks: `./mill clean`, `./mill __.reformat`, `./mill __.checkFormat && ./mill __.test`: 1894/1894 tasks, munit 276 tests 0 failed, 2283 scenario lines (as the baseline), 0 failed.

## [2026-12-19] lint | phase 3 step 1
- Script: `python3 scripts/wiki-lint.py`. Heuristic: new raw file linked from the compiler-issues article; capability-DSL and redesign articles get the phase 3 status at the end of the phase (step 6).

## [2026-12-19] learn | phase 3 step 2: examples, bench, library module
- `ResilientDsl` and the bench reactors are cap code. New module `library` (after `core`) holds `reactors.cap.DynamicBank`: compiler issue P3-F13 (a capture-set parameter leaks when the builder class is compiled in the same run). Static cap reactions need a capture-checked file (`BodyCheck.inspectStatic`).
- Compiler findings P3-F11 (cats-effect `Resource.use` crashes cc), P3-F12 (fresh-reactor factory lambda), P3-F13: raw `raw/scala/2026-12-19-phase3-port.md`, rows in `wiki/scala/capture-checking-compiler-issues.md`.
- Checks: `./mill clean`, `./mill __.reformat`, `./mill __.checkFormat`, `./mill -k __.test`: munit 277 tests, 1 failed (DeadlinesSuite, known flaky; 2 of 2 passes alone; CalSuite failed once under load, 2 of 2 passes alone), 2283 scenario lines, 0 failed.

## [2026-12-19] lint | phase 3 step 2
- Script: `python3 scripts/wiki-lint.py`: 73 articles, 0 errors. Heuristic: new rows link the raw file; `library` module goes into `wiki/scala/project-setup.md` in step 6 with the other module changes.

## [2026-12-19] learn | phase 3 step 3a: literature-zio on the capability DSL
- All literature programs and tests are cap code. New `Program.actionOf` (driver access to a physical action); `physicalSource` takes a read-only action; bank selectors accept multiports.
- Semantic fix: relaxed priority edges (level-parallel assembly) still count for causality loops (`Contribution.relaxed`); the handbook's causality loop is rejected again, as by lfc. `wiki/scheduling/level-parallel-footprints.md` updated.
- Checks: `./mill clean`, `./mill __.reformat`, `./mill __.checkFormat`, `./mill -k __.test`: munit 277 tests, 1 failed (CarBrakeSuite, known flaky; 2 of 2 passes alone), 2283 scenario lines, 0 failed.

## [2026-12-19] lint | phase 3 step 3a
- Script: `python3 scripts/wiki-lint.py`: 73 articles, 0 errors. Heuristic: level-parallel article links the phase 3 raw file; no contradiction with the capability-DSL article.

## [2026-12-19] learn | phase 3 step 3b/4 part 1: fixtures, random networks, 13 features on the capability DSL
- Programs of features 002-008, 010, 011, 029, 033-035, `Fixtures` and `RandomNetworks` are cap code. Step traits stay non-CC; programs go to CC `<X>Programs.scala` files; data-built programs use `dynamicReaction`.
- Four scenarios now prove the static form with a compile error (`Steps.rejected`) and run the dynamic form at run time; see the [phase 3 raw file](../raw/scala/2026-12-19-phase3-port.md).
- Finding: cap reactions without state declarations share a level (relaxed edges); new `Assembly.priorityOrder` keeps the full LF order for 004. Phase 4 specs it.
- Checks: `./mill clean`, `./mill __.reformat`, `./mill __.checkFormat`, `./mill -k __.test`: munit 277 tests, 0 failed, 2283 scenario lines, 0 failed.

## [2026-12-19] lint | phase 3 step 3b/4 part 1
- Script: `python3 scripts/wiki-lint.py`: 73 articles, 0 errors. Heuristic: level-parallel article now names `Assembly.priorityOrder`; no other article describes the feature-step layout.

## [2026-12-19] learn | phase 3 step 3b/4 part 2
- Ported mutation, supervision, federation and interplay programs and the steps of 012, 013, 016–019, 028 and `crosscheck` to the capability DSL; new `Mut.supervise`, `Mut.connect(..., after)`, `MutationBuilder.named`.
- Compile-time proof for 012 (undeclared connection in a mutation). Finding P3-F14 (export of an opaque companion hides its extension methods) with repro and upstream search.
- Checks: munit 277 tests, 1 failed (known flaky `DeadlinesSuite`; alone 2 of 2 passed); 2283 scenario lines, 0 failed.

## [2026-12-19] lint | phase 3 step 3b/4 part 2
- Script: `python3 scripts/wiki-lint.py`: 73 articles, 0 errors. Heuristic: compiler-issues table has P3-F14; raw link label updated to P3-F8–P3-F14.

## [2026-12-19] learn | phase 3 step 3b/4 part 3
- Ported the steps of 014, 015 and 024 to the capability DSL. Compile-time proof for 014 (undeclared watchdog start/stop). Only old-DSL compile checks remain on the old DSL.
- Checks: munit 277 tests, 1 failed (known flaky `CarBrakeSuite`; alone 3 of 3 passed); 2283 scenario lines, 0 failed.

## [2026-12-19] lint | phase 3 step 3b/4 part 3
- Script: `python3 scripts/wiki-lint.py`: 73 articles, 0 errors. Heuristic: no article change (raw only).

## [2026-12-19] learn | phase 3 step 5: old DSL deleted
- Deleted the old `Ctx[E]` DSL and `modules/capports`; `reactors.cap` is the only DSL (package kept: engine names clash). Raw: step 5 section of `raw/scala/2026-12-19-phase3-port.md`.
- New compiler finding P3-F16 (export of an opaque companion forwards the underlying type; cause of P3-F15 and of the opaque part of P3-F14); fixed with type aliases in `cap/Dsl.scala`. Rows in capture-checking-compiler-issues.
- 034 `ConnectionLevelRejected` moved from compile time to the assembly. Watchdog handler run-time checks for undeclared actions and foreign state removed.
- Updated: capability-dsl (phase 3 section), capability-redesign (phase 3 done), project-setup (module table: `library`, no `safe`, no `capports`), mutations (`Mut`), allium-features (034 row), safe-scala-for-reactors and ports-as-capabilities (marked historical), implementation-gotchas, scala3-features-for-reactor-dsl, index.
- Checks: munit 241 tests, 0 failed; 2283 scenario lines, 0 failed.

## [2026-12-19] lint | phase 3 step 5
- Script: `python3 scripts/wiki-lint.py`: 73 articles, 0 errors. Heuristic: searched `Ctx[E]`, `CtxOf`, `MutCtx`, `capports`, `dynamicEffects`; each remaining mention is marked historical. Index dates updated for mutations and scala3-features.
## [2026-12-19] lint | warnings stages, literature-zio, dotty-cps-async pin
- Script: `python3 scripts/wiki-lint.py`. Heuristic on the 11 commits after bb6e98b: ZIO Blocks Gotchas still said `runtime-zio` pins dotty-cps-async 1.4.2; fixed (pin removed 2026-12-19, snapshot `0.0.58+20-8bbf3635` brings it via #2095). Literature Examples table: all 13 packages and main symbols exist. Fail on Warning: all rule names are in `specs/`. New raw files are all cited; Fail on Warning and Literature Examples have inbound links.

## [2026-12-20] learn | phase 4: features 1:1:1 for the capability DSL
- Raw: `raw/scala/2026-12-19-phase4-features.md` (where each concept went, static and dynamic rule forms, Driver vs `typeCheckErrors`, DocExamplesSuite and DocGeneratedExamplesSuite, compiler notes N1 and N2).
- New compiler findings: P4-F1 (named argument lifted to a `val` loses the lower bound; same as scala/scala3#27565, open) and P4-F2 (class-body `match` statement takes the first arm's capture-set type argument; none found upstream). Rows in capture-checking-compiler-issues.
- Updated: capability-redesign (phase 4 done), allium-features (phase 4 status and counts), capability-dsl (context-kind message), capture-checking-compiler-issues, index.
- Checks: `./mill clean`, reformat, checkFormat, `./mill -k __.test`: munit 244 tests, 2 failed (CarBrakeSuite, DeadlinesSuite; known flaky, both pass alone 2/2); 2399 scenario runs, 0 failed.

## [2026-12-20] lint | phase 4
- Script: `python3 scripts/wiki-lint.py`. Heuristic: searched `setMode`, `watchdog(d, a)`, `State[Int]^ = state`, "pure `Mutation` value" in wiki and docs; phase-4 rules named in wiki exist in `specs/`; the new raw file is cited by three articles.

## [2026-12-20] learn | phase 5: JMH before/after of the capability redesign
- Raw: `raw/scala/2026-12-20-phase5-jmh-before-after.md` (trees, machine, load log, commands, full JMH tables of 24 runs).
- New: scheduling/capability-redesign-benchmarks (before/after/delta table, `QuadBench`, attribution with midpoints 74e2bcf and 1447c2a, causes, typelevelVirtual verdict, caveats).
- Code: `modules/bench/src/reactors/bench/QuadBench.scala`, `QuadReactor.scala` (level parallelism inside one reactor).
- Updated: capability-redesign (phase 5 done, all phases done), level-parallel-footprints (JMH evidence), runtime-implementation (link), index.
- Checks: `./mill clean`, reformat, checkFormat, `./mill __.test`: 244 munit tests, 0 failed.

## [2026-12-20] lint | phase 5
- Script: `python3 scripts/wiki-lint.py`. Heuristic: the 2026-12-19 "typelevelVirtual 0–15 % slower" note (engine-separation raw) is answered by the new article (refuted); no wiki page repeated it as a fact. "LiveContext wrapper removed" is true only against M1/M2, not against origin/main (which never had it); the article says so. New article has inbound links from three articles and the index.
## [2026-12-22] learn | Functional DSL and Model: Review and Proposal
- Owner rule "functional core, no magic" added to `AGENTS.md`/`CLAUDE.md` (Scala rules).
- Review of `Model.scala` (registration side effects, mutable builders, `inMode`, 12 `var`s in `Reactor`, undo machinery), `Engine.scala` (mutable kernel, 67 `var`s), usage counts (531 `reaction(`, 6 `.pure`).
- Proposal: immutable definitions with abstract members, pure bodies, elaboration to an immutable instance tree, mutations return new structure, mutable kernel only; migration stack; open decisions D1–D5.
- Updated: [Runtime Implementation](project/runtime-implementation.md) links the proposal.

## [2026-12-22] lint | functional DSL proposal
- Script: `python3 scripts/wiki-lint.py`: 0 errors. Heuristic: new article has inbound links (index, Runtime Implementation, Literature Examples); claims checked against code at 3199e11 (`Reactor.addReaction`, 12 `var`s, `Effects.stop`, 132 `.lf` files, Scala 3.10.1 has `-Wsafe-init`); no contradiction with [Design Options](project/scala-design-options.md) (it already named the pure form primary).

## [2026-12-22] ingest | Scala 3 Reference: Programmatic Structural Types
- Raw: `raw/scala/scala3-ref-structural-types.md`. Compiled into [Scala 3 Features for a Reactor DSL](scala/scala3-features-for-reactor-dsl.md) (type member gotchas, `Selectable` vs `reflectiveSelectable`).

## [2026-12-22] learn | Functional DSL: owner interview
- Owner decisions D1–D9 in [Functional DSL and Model](project/functional-dsl-proposal.md): explicit element lists; `Child` wrapper, `x(_.dbl)`; pure bodies everywhere incl. LF (explicit lambda), no escape hatch, physical sources as data, `sleep` dropped; one state `S` per reactor as an abstract bounded type member over a `Selectable` record; `Rec.of` macro; mode `onReset: S => S`; run-time effect check; big-bang migration; kernel: header comments, no mutable public types.
- Experiments: overriding a concrete type member fails; diamond with structural bounds works; JMH (`scala-cli --power run --jmh Bench.scala`, JMH 1.37, JDK 17): nominal 7.0, `Selectable` 31.4, `reflectiveSelectable` 1277.6 ns/op.

## [2026-12-22] lint | functional DSL decisions
- Script: `python3 scripts/wiki-lint.py`. Heuristic: proposal status and index row match the decisions; open-decision list replaced by a decision table; Literature Examples and Runtime Implementation still describe today's DSL, which is correct until the migration lands; new raw file is cited.

## [2026-12-22] learn | Reactor state: type parameter vs type member
- Prototypes (Scala 3.10.1, `-Werror -Wsafe-init`): `Reactor[S]` with bounded parameters works for the diamond with a nominal case-class state; with the `Selectable` record the final class has no legal concrete `S` (cyclic alias; self reference in refinement deprecated). Recorded in [Functional DSL and Model](project/functional-dsl-proposal.md) P2 and [Scala 3 Features for a Reactor DSL](scala/scala3-features-for-reactor-dsl.md).

## [2026-12-22] lint | type parameter vs type member
- Script: `python3 scripts/wiki-lint.py`. Heuristic: P2 and the decision table agree (D4 still says type member; the new subsection says a parameter means switching to nominal state).

## [2026-12-22] learn | D4c: keep the type member
- Owner keeps `type S` (abstract member) with the `Selectable` record; type parameter rejected. Recorded in [Functional DSL and Model](project/functional-dsl-proposal.md).

## [2026-12-22] lint | D4c
- Script: `python3 scripts/wiki-lint.py`. Heuristic: decision table, P2 subsection and index row agree.

## [2026-12-29] learn | functional DSL implemented in core
- `core` migrated to the functional model (branch `feat/functional-dsl`): new [Functional DSL: Migration Guide](project/functional-dsl-migration.md); proposal status updated; Scala gotchas (expected type through `.named`, `-Wsafe-init` fixes, F-bounded `S`) in [Scala Implementation Gotchas](scala/implementation-gotchas.md). Smoke runs: interplay values equal feature 019; 150 random networks equal the reference simulator.

## [2026-12-29] lint | functional DSL migration guide
- Script: `python3 scripts/wiki-lint.py` (0 errors). Heuristic: index row added; proposal links the guide; Runtime Implementation and Literature Examples still describe the old DSL, correct until the other modules migrate (stated in the proposal's See Also).

## [2026-12-29] learn | literature-zio on the functional DSL
- `literature-zio` migrated (src and test; `./mill literature-zio.test`: 56 tests pass). [Literature Examples](project/literature-examples.md): `spend(d)` replaces `sleep` (zio runtime has no `BodyTime.Virtual`), pure SplitMix64 random source, pedal and keyboard as `Source` values, `reactors.Source` name clash, `-Wsafe-init` in munit suites. Core: `PhysicalHandle.startTime` added ([Migration Guide](project/functional-dsl-migration.md)).

## [2026-12-29] lint | literature-zio migration
- Script: `python3 scripts/wiki-lint.py`. Heuristic: index row date updated; literature article states the open owner decision (`spend` vs public `BodyTime` costs in `runtime-zio`); migration guide documents `PhysicalHandle.startTime`.

## [2026-12-29] learn | feature steps M–Z on the functional DSL
- Migrated `modules/features/test/src` files M–Z. [Migration Guide](project/functional-dsl-migration.md) gains "Lessons from the feature steps": own writes are invisible to a body, physical schedule at the body's end, state ownership as a `typeChecks` test, mutation properties on the `Instance` tree, a core message fix. Features 002 and 007 changed spec comments, document and scenario text (pure bodies, no `sleep`).

## [2026-12-29] lint | feature steps M–Z
- Script: `python3 scripts/wiki-lint.py`. Heuristic: the migration guide links the code it describes; no contradiction with the `sleep` replacement section.

## [2026-12-29] learn | LF tools and examples on the functional DSL
- Migrated `modules/lf` (generator, exporter, validator, elaborator, diagrams), `lfs-*` and every LF program in `modules/examples-common/lf` to pure bodies `(s, v) => (s, effects)`. [LF Tools](project/lf-tools.md) records the new Scala target conventions and the exporter fix (`LfExporter.body` keeps the code text: a lambda head follows `{=`). [Mutations](reactors/mutations.md): mutation bodies return `(state, Mutation)`. `@pure` is ignored now.

## [2026-12-29] lint | LF tools and examples
- Script: `python3 scripts/wiki-lint.py`. Heuristic: lf-tools no longer describes imperative bodies or `outputNamed`; mutations no longer refers to `@pure`.

## [2026-12-29] learn | functional DSL integration: whole repository green
- Integrated the parallel module migrations: `./mill __.checkFormat` and `./mill __.test` pass. `crosscheck.test` needed the Cucumber `-Wsafe-init` `-Wconf` too ([Scala Implementation Gotchas](scala/implementation-gotchas.md)). Old-API leftovers removed from `docs/features/*` samples and code rows, spec header comments and inline LF bodies of scenarios (now pure lambdas). Kernel-only mutability: reason comments added (`Coordinator`, `Rti`, `Dag`, parser `Cursor`, tools, bench), three `Validator` walks made pure, a `null` removed from `TrainDoor`. Status updated in [Functional DSL and Model](project/functional-dsl-proposal.md), [Migration Guide](project/functional-dsl-migration.md), [Runtime Implementation](project/runtime-implementation.md), [Allium Features](project/allium-features.md).
- 019 `UnhandledFederateFaultStopsFederation`: fast-mode race (a live source at the timeout answers the stop query with the timeout's next tag); scenario now runs in real time, doc 019 explains why ([Deflake Real-Time Scenarios](skills/deflake-real-time-scenarios.md)).

## [2026-12-29] lint | functional DSL integration
- Script: `python3 scripts/wiki-lint.py` (0 errors). Heuristic: proposal status, See Also and Migration section no longer say "old DSL"/"not migrated"; Runtime Implementation DSL section rewritten (no `sleep`, `inMode`, `ReactionContext` as current API); historical mentions in Scala Features and Gotchas marked as removed; index rows dated 2026-12-29.

## [2026-12-29] learn | kernel API closed
- `Engine.Program`/`Scheduler`/`Buffer`, `FederateLink`, `Rti`, `InMemoryTransport` are `private[reactors]`; zio `TcpTransport` is `private[zio]` (its `resource` gives a `Transport`). New public entry points: `Transport.inMemory(...)`, zio `Runtime.rti(...)` (a `Resource[Async[Unit]]`). `Elaborator` is `private[tools]`; pure `Elaborator.linearize`/`instantiate` return `(result, Vector[Diagnostic])`. `Reactor.modes` is `Vector[Mode[S]]` (generator emits `Vector[reactors.Mode[S]]`; conformance digests of Modes, PrimaryBackup, ResilientFederation regenerated). `Assembly.build` checks return errors and warnings as values. Updated [Migration Guide](project/functional-dsl-migration.md), [Federation Implementation](project/federation-implementation.md).

## [2026-12-29] lint | kernel API closed
- Script: `python3 scripts/wiki-lint.py`. Heuristic: removed claims that `Program.schedule` is for outside code and that `modes` must be `Vector[Mode[?]]`; `startRti` no longer named as public.

## [2026-12-29] learn | feature 002 cleanup and fast-mode federated loop
- Feature 002: removed the vacuous invariant `PureReactionsEqualImperativeOnes` (spec, doc, scenario; every body is pure since D6); `StateDeclared` scenario checks type name and initial source again through the generated `HelloWorld.lf` reactor ([Migration Guide](project/functional-dsl-migration.md)).
- `FedPrograms.Loop(Decentralized, maxwait = Some(1.ms))` fast mode: hangs on the old engine (`origin/main` e51f844) too, so not a regression; evidence in [Federation Implementation](project/federation-implementation.md) Gotchas; cancel-time "reports an error" lines in [Scala Implementation Gotchas](scala/implementation-gotchas.md).

## [2026-12-29] lint | feature 002 cleanup and fast-mode federated loop
- Script: `python3 scripts/wiki-lint.py`. Heuristic: the migration guide's open point is closed and links the evidence; federation gotcha and Scala gotcha cross-reference each other; index dates updated.

## [2026-12-29] learn | body cost on the real clock: runtime-zio, literature, LF `@wcet`
- runtime-zio got the public `BodyTime` option (run, start, federation) and `Runtime.Watch`; literature-zio lost `spend` and the `println` in `ReflexGame` bodies; LF programs lost `Thread.sleep` and a busy wait for `@wcet` ([Migration Guide](project/functional-dsl-migration.md), "`sleep` replacement").

## [2026-12-29] lint | body cost
- Script: `python3 scripts/wiki-lint.py`. Heuristic: the migration guide links the code paths; index row date unchanged (same day).

## [2026-12-29] learn | integrate round 1: no sleep in bodies, watchdog handler cost
- The last `Thread.sleep` calls in reaction and handler bodies are gone: federation ports (`SlowStopSender`, `BusySink`, `Delay`, `SlowWatchdog`) and `WatchdogSteps.Exclusive` take platform costs (`FedPorts.Port.bodyTime`, `World.programBodyTime`, `Family.runFederation(..., bodyTime)`). New core rule: a real-time watchdog handler takes the cost of the watchdog's fqn, waited under the owner's lock (`Engine` `handlerCost`). Deviation notes in docs 014, 016, 017 rewritten. 023 `@wcet` scenario titles name both rules (tag lint). Remaining test devices (latches, semaphore, park jitter) listed in the [Migration Guide](project/functional-dsl-migration.md); D6 row of [Functional DSL and Model](project/functional-dsl-proposal.md) records the implementation; cost-fqn gotcha in [Scala Implementation Gotchas](scala/implementation-gotchas.md).

## [2026-12-29] lint | integrate round 1
- Script: `python3 scripts/wiki-lint.py`. Heuristic: the migration guide no longer allows `Thread.sleep` in test bodies; proposal P3 and D6 agree with the guide; gotcha links Allium Features.

## [2026-12-29] learn | review round 2: no impure test devices, LF bodies, stale names
- Test bodies are pure now: latches in 013/014/015/019 programs → a sender body cost on the real clock with both physical times checked (`OnceHost`, `SlowGuardedPipeline`, `SlowElsewhere`); the 007 driver thread learns "handled" from the driver's watch (runtime-typelevel got `Runtime.start(main, cfg, bodyTime, watch)`, `Family.startSync(main, cfg, watch)`); 029 jitter is a random `BodyTime.Virtual` (`DeterminismSteps.jitter`), `RNode` lost `delay`. Gotcha: the test virtual clock does not see the maxwait wake (`Engine.watchdogTimer`). See [Migration Guide](project/functional-dsl-migration.md).
- LF scenarios 022/023/025/033: bodies `{= () =}`, `println`, `a.schedule`, `w.start()` → pure lambdas (D3).
- 019: fast-mode default-policy example back ("one tag no later than the timeout"); spec 019 states that in fast mode the stop tag follows the free-running federates.
- Stale generator and restart names fixed in [LF Tools](project/lf-tools.md), [Deterministic Supervision](project/deterministic-supervision.md), [Feature Interplay](project/feature-interplay.md), [Runtime Implementation](project/runtime-implementation.md); [Literature Examples](project/literature-examples.md) body-time bullet rewritten; [Functional DSL and Model](project/functional-dsl-proposal.md) lists the changed features exactly and the D6 row has no exception.

## [2026-12-29] lint | review round 2
- Script: `python3 scripts/wiki-lint.py` (67 articles, 0 errors). Heuristic: no wiki claim of `literature.spend`, body latches or `realDelay` left outside historical notes; the deflake skill says latches are no longer allowed in bodies; index rows of Deterministic Supervision, Feature Interplay, Literature Examples and the Migration Guide updated.

## [2026-12-29] learn | integrate round 2: warm-up per program, last impure LF bodies
- Full `./mill __.test` failed twice in `literature-zio` `DeadlinesSuite` PeriodicDeadline (tag 600 late). Measured: the first PeriodicDeadline run began tag (0, 0) 74 ms late idle, 247 ms under load, even after the `DeadlineTest` warm-up. Fix: `beforeAll` warms up PeriodicDeadline too; 5/5 passed under 16 busy loops (before 1/3 failed). See [Scala Implementation Gotchas](scala/implementation-gotchas.md) "JVM warm-up" and [Migration Guide](project/functional-dsl-migration.md) "Verification done".
- 022 and 023 `@supervise` scenarios: `{= wd.start() =}` → `{= (s, _) => (s, wd.started()) =}` (D3); [Deterministic Supervision](project/deterministic-supervision.md) names `wd.started()`.

## [2026-12-29] lint | integrate round 2
- Script: `python3 scripts/wiki-lint.py`. Heuristic: the gotcha and the migration guide give the same numbers and link each other; the 2026-12-15 log entry on the same flake stays as history; index row of Scala Implementation Gotchas updated.

## [2026-12-29] learn | review round 3: removed API names in wiki and docs
- Deadlines: `View.deadlineMissed` (implemented by `Engine.Ctx`) is LF `lf_check_deadline`; for `invoke = true` the body calls the handler itself. `Effects.updateDeadline(d)` is `lf_update_deadline`. LF `lf_sleep` has no counterpart; body time is `BodyTime.Virtual(cost)` in tests. Fixed in [Runtime Implementation](project/runtime-implementation.md) and [LF Advanced Features](reactors/lf-advanced-features.md); note in [Feature Review 2026-12](project/feature-review-2026-12.md).
- [Functional DSL and Model](project/functional-dsl-proposal.md): 033 moved to "spec semantics changed" (`GeneratorPassesAllow` ensures `.allowing(`).
- Old-DSL snippets rewritten in the functional DSL: [Deterministic Supervision](project/deterministic-supervision.md) (`Controller`, `Reaction.deadlineFault`, LF `(s, v)` body), [Federation Implementation](project/federation-implementation.md) (`Federate(...)` in `children`, `link` in `connections`, `.tardy((s, v) => ...)`), [Mutations in the Scala Runtime](reactors/mutations.md) (`Reaction.mutation[S]`, `(S, View) => (S, Mutation[Any])`), [Fail on Warning](project/fail-on-warning.md) (`Connection.allowing`; the generator emits `.allowing(`), [LF Tools](project/lf-tools.md) (`Body.Mutate[S]`). [Scala Design Options](project/scala-design-options.md) sketch marked superseded; [Allium Features](project/allium-features.md) `Thread.sleep` bullet made historical.
- docs: 012 LF mutation example uses a `(s, _) =>` body; 007 names `PhysicalAction(source = Some(Source.callback(...)))` instead of the removed `a.handle`.

## [2026-12-29] lint | review round 3
- Script: `python3 scripts/wiki-lint.py`. Heuristic: grep of wiki/, docs/ and specs/ for `sleep(`, `checkDeadline`, `ReactionContext`, `inMode`, `.effects(`, `.pure`, `addReaction`, `ReactionBuilder`, `Thread.sleep`, `federate(`, `child(`, `timer(`, `state(`, `allow = Set(`, `a.handle`: remaining hits are LF/C/TS code, other runtimes (reactor-ts `addReaction`, xronos `ReactionContext`), historical notes, the migration guide's old→new table and the proposal's review of the old DSL. Index Updated dates and the Fail on Warning row updated.

## [2026-12-29] learn | generator: no var scope, empty body is the identity
- `ScalaGenerator.Gen`: the federation context is `Scope.federates: Option[Map[...]]`, passed to `instance`, `connection`, `link`, `absentAfter`; the vars `inFederation` and `federates` are gone. `Elaborator.instantiate` takes `depth` as an argument (limit 64 unchanged); the `var depth` is gone.
- Empty LF body `{= =}` generates the identity body (spec/doc/scenario 023 `EmptyBodyIsIdentity`; example `modules/examples-common/lf/generator/EmptyBody.lf`; one new row in `features/028-cross-family-conformance/golden/parsers.tsv`, no other row changed). Updated [LF Tools](project/lf-tools.md), [Functional DSL: Migration Guide](project/functional-dsl-migration.md).

## [2026-12-29] lint | generator empty body
- `python3 scripts/wiki-lint.py`; heuristic: grep wiki/ and docs/ for `Pure[S]({ })`, `inFederation`, `var depth`: no stale claims left.

## [2026-12-29] learn | maxwait wakes on the platform clock; 013/015 Tardy on virtual time
- `Platform.wakeAfter(ns)(f)` (default `Engine.watchdogTimer`): `Coordinator.maxwaitPassed`, `Coordinator.arm` and the link wait of `Scheduler.ready` use it. Typelevel: `IO.sleep` through the run's `Dispatcher`; test `VirtualClock`: timed queue, earliest time joins the clock jump. Real-time watchdogs stay on `Engine.watchdogTimer`. See [Migration Guide](project/functional-dsl-migration.md), [Scala Implementation Gotchas](scala/implementation-gotchas.md).
- 013 TardyMessageIsFault (supervised) and 015 MessageCrosses run under the virtual clock now: fault at exactly (300 ms, 1). 013 TardyMessageIsFault.1 (unsupervised) now proves the late delivery: messages of 50 and 100 ms reach the sink at (100 ms, 1) and (100 ms, 2), no fault value in the trace (before, only "counts in order").
- 019 fast-mode stop race: reactor-c `handle_stop_request_message` counteroffers current tag + 1 microstep and the RTI grants the largest reply, so the race is upstream semantics. Rule `StopTagFollowsSourceProgress` (spec 019), two fast-mode scenarios with platform costs fix each case; doc 019 "Deviations from upstream" explains why the enclave stop lookahead (015) is not extended. See [Skill: Deflake Real-Time Scenarios](skills/deflake-real-time-scenarios.md), [Functional DSL and Model](project/functional-dsl-proposal.md).

## [2026-12-29] learn | deflake loop 013/014/015/019
- Setup: Cucumber CLI on `features-<family>.test.runClasspath`, 13 scenario targets per JVM (013:207,218; 014:76,83; 015:155; 019:181,182,215,216,231,232,246,257), one cold JVM per run, 8 `yes` burners, load average 10 to 35 on 16 CPUs (other agents built too).
- Round 1 (old 019 real-time timeout 100 ms): ZIO run 7 failed 019 real-time stop (both coordinations) with final tag (100 ms, 0): 70 ms of slack. Fix: timeout 1 s (970 ms).
- Round 2 (50 runs each): Typelevel 50/50; ZIO 48/50: 014 WatchdogExpires.1 fired at 320 ms (300 ms watchdog, 280 ms slack) → 1000 ms watchdog, timeout 1100 ms; 019 TardyMessageIsFault.2 "no tardy message" (100 ms latency) → 300 ms latency, timeout 1 s.
- Round 3 (final texts, 50 runs each): Typelevel 50/50, ZIO 50/50. The four StopTagFollowsSourceProgress examples passed 100 of 100 runs per family (rounds 2 and 3).

## [2026-12-29] lint | maxwait wakes, 019 stop rule, deflake loop
- `python3 scripts/wiki-lint.py` (67 articles, 0 errors). Heuristic: no wiki claim left that the virtual clock misses maxwait wakes (migration guide, gotchas, deflake skill, deterministic supervision updated); proposal names `StopTagFollowsSourceProgress`, which exists now, and lists 019 under "spec semantics changed"; index rows of the migration guide, gotchas and deflake skill updated.

## [2026-12-29] lint | integrate round 3 (generator, scenarios 013-019, wiki)
- Integrated the three fix reports. Checks: `./mill __.reformat`; `./mill __.checkFormat && ./mill __.test` (pipefail) green at load average 4.5 to 8; `allium check` specs 019 and 023: no findings; `python3 scripts/wiki-lint.py` clean. Heuristic: [Feature Interplay](project/feature-interplay.md) stop gotcha now names rule `StopTagFollowsSourceProgress` and the reactor-c reason.

## [2026-12-29] learn | determinism jitter: real pre-body park (`BodyTime.Jitter`)
- Review finding: WorkerCountIrrelevant and RepeatedRunsAgree (029) were weaker than on origin/main. A random `BodyTime.Virtual` cost is waited only after the body; typelevel then skips `LevelPool` and runs `parTraverseN`, zio sleeps once for the level's longest cost. So the interleaving of parallel bodies was not perturbed.
- Fix: new `BodyTime.Jitter(park)` (`modules/core/src/reactors/Engine.scala`). `Scheduler.runOne` parks the worker for `park(fqn, tag)` before the body, outside the owner's lock, also in fast mode; it counts as real bodies, so both families use `LevelPool`. `DeterminismSteps.jitter()` uses it (a quarter of the bodies, up to 200 µs, fresh seed per run), as `realDelay` did on origin/main. Spec 029 unchanged (`body_delays` stays abstract); doc 029 rows and feature texts say "random real body delays" again. See [Migration Guide](project/functional-dsl-migration.md), [Functional DSL and Model](project/functional-dsl-proposal.md).

## [2026-12-29] lint | determinism jitter
- `python3 scripts/wiki-lint.py` (67 articles, 0 errors). Heuristic: grep of wiki/, docs/ and specs/ for `jitter()`, `random cost`, `random body cost`, `realDelay`: the migration guide, the proposal (029 row, D6) and the index row now name `BodyTime.Jitter`; the old "random cost" claim stays only as the recorded dead end.

## [2026-12-29] learn | tpolecat scalac options in Mill
- Read sbt-tpolecat (`TpolecatPlugin`) and scalac-options v0.1.11; ported to `tpolecat.mill` (`TpolecatModule`), mixed into `Common`. New article [Tpolecat Scalac Options](scala/tpolecat-scalac-options.md); updated [Scala Project Setup](scala/project-setup.md) and AGENTS.md (flags).
- Warnings after PR #10: about 100, all fixed in code, no `-Wconf`. Idioms from the Scala 3 `Linter`/`Typer` source: `this.type` results and `: Unit` ascriptions are exempt.

## [2026-12-29] lint | tpolecat
- `python3 scripts/wiki-lint.py`. Heuristic: grep of wiki/ for `-Wunused:all -Werror` flag lists: project-setup updated; implementation-gotchas keeps it as the historical flag set of its findings.

## [2026-12-29] learn | Publishing to Maven Central
- Owner decision: publish libraries to Central as `com.github.sideeffffect`, set up like dapr4s; 0.1.0 waits for a zio-blocks release. New article [Publishing to Maven Central](project/publishing.md); See Also in [Build Tool Decision](project/build-tool-decision.md).

## [2026-12-29] lint | publishing
- `python3 scripts/wiki-lint.py`. Heuristic: grep of wiki/ for `publish`: build-tool-decision now links the new article; no contradictions.

## [2026-12-29] lint | monitor review of PR #10, #11, #12 (e51f844..6f08606)
- `python3 scripts/wiki-lint.py` (69 articles, 0 errors); every article has a `> Raw:` line; path and `./mill <module>` checks: only the known relative `lf/...` and C-source false positives (line numbers moved).
- Heuristic: the 4 new articles each have inbound links and an index row; the new raw file has its metadata header and is cited. Old side-effect DSL sketches remain only in design-record articles, which now say "superseded 2026-12-29"; other `reaction(...)` hits are LF syntax. No contradictions found.
- Open: [Tpolecat Scalac Options](scala/tpolecat-scalac-options.md) has `Raw: none` although its sources are public code (sbt-tpolecat `TpolecatPlugin`, scalac-options v0.1.11); AGENTS rule 4 wants them in `raw/` first.

## [2026-12-29] learn | Release 0.1.0 now
- Owner overrode the wait: 0.1.0 on the zio-blocks snapshot, published locally. Added the `REACTORS_ALLOW_SNAPSHOT_DEPS` override and the local publish procedure (personal credentials from `liquibase-doobie` Actions variables) to [Publishing to Maven Central](project/publishing.md).

## [2026-12-29] lint | release 0.1.0
- `python3 scripts/wiki-lint.py`. Heuristic: the article's "waits" decision is now marked as overridden; no other article claims a release date.

## [2026-12-29] learn | Central rejects snapshot dependencies
- First 0.1.0 upload FAILED on Central: "Dependencies to SNAPSHOT versions not allowed" (`reactors-runtime-zio_3`); nothing published. Owner: ship 0.1.0 without `runtime-zio`. Removed the `REACTORS_ALLOW_SNAPSHOT_DEPS` override; documented the Portal status API in [Publishing to Maven Central](project/publishing.md).

## [2026-12-29] lint | central snapshot rejection
- `python3 scripts/wiki-lint.py`. Heuristic: README says "Libraries are published", still true; `runtime-zio` caveat is in the article and in `build.mill`.

## [2026-12-29] learn | CI publishing readiness
- Set the four `PUBLISH_*` secrets on this repo; CI publish step skips release versions on push and fails on a rejected Central deployment (`scripts/central-await.py`). Updated [Publishing to Maven Central](project/publishing.md).

## [2026-12-29] lint | CI publishing
- `python3 scripts/wiki-lint.py`. Heuristic: "secrets not set" blocker removed; release steps match the workflow.

## [2026-12-29] learn | merge of main (functional DSL) into PR #8; capability layer design
- Merged `origin/main` (bb44d1c: functional DSL #10, tpolecat #11, publishing #12) into PR #8. Code, specs, docs and features: `main`'s; `reactors.cap`, features 034/035 and their rules dropped (history at 74d3e2c). Kept: pinned nightly (build.mill), wiki research, compiler-issues register.
- Probes: `main`'s `core` compiles on the nightly; with capture checking on, 31 errors. Pure bodies with a capture set built by an immutable builder reject undeclared ports, captured `var`s and reactor methods; safe mode rejects `println` and casts. Gaps G1–G6.
- Owner decisions E1–E8: new article [Functional DSL with a Capability Layer](project/functional-capability-layer.md). Status banners on the `reactors.cap` articles.

## [2026-12-29] lint | merge of main
- `scripts/wiki-lint.py`: 0 errors. Fixed links to the removed 034/035 docs (literature-examples, safe-scala-for-reactors); auto-merged text in literature-examples that claimed safe-DSL checks rewritten to the current state.

## [2026-12-30] learn | capture checking on in core (step 2a)
- `core` compiles with `-language:experimental.captureChecking`, without `-experimental` (it would spread). The 31 errors were impure function values in fields; fixed with pure arrows in signatures. Recorded in [Functional DSL with a Capability Layer](project/functional-capability-layer.md) ("Implementation status"). `./mill __.test` green (1780 tasks).

## [2026-12-30] lint | capture checking in core
- `python3 scripts/wiki-lint.py`. Heuristic: the design article's Plan step 2 is now partly done; the status section says what. No contradiction with [Safe Mode and Capture Checking](scala/safe-mode-and-capture-checking.md) except its "`-experimental` spreads" note, which holds for `@assumeSafe` only on older compilers; noted in the status section.

## [2026-12-30] learn | elements as capabilities, builder (step 2b)
- Per-file capture checking in `core` (kernel excluded); elements are `SharedCapability`; immutable builder `Reaction[S].on(..).effects(..)` with `.state[F]` footprints, `.throws[E]`, deadline/tardy handlers; old API kept. Recorded in [Functional DSL with a Capability Layer](project/functional-capability-layer.md) ("Step 2b", deviations). New register rows S2-1–S2-8 in [Capture-Checking Compiler Issues](scala/capture-checking-compiler-issues.md), linked to related open issues (#27561, #27579, #27557, #27574, #26586); none filed (owner rule). Key workaround: `R^{caps.fresh}` for factories of capability instances. `./mill __.test` green (1779 tasks).

## [2026-12-30] lint | step 2b
- `python3 scripts/wiki-lint.py`. Heuristic: the step 2a bullet said capture checking is on for all of `core`; rewritten to the per-file state. Register date in the index updated.

## [2026-12-30] learn | core test reactors on the builder (step 2c)
- Core test reactors migrated to the builder, capture-checked and in safe mode; federations, factory tables, `DynamicBank` users and some mutations stay on the old API (reasons in [Functional DSL with a Capability Layer](project/functional-capability-layer.md), "Step 2c"). New register rows S2-9 (fresh results in collections / `flatMap`), S2-10 (builder needs capture checking: `CapSet` is experimental). Builder body parameters made `inline` so `SourceText` keeps the body text. `./mill __.test` green (1779 tasks).

## [2026-12-30] lint | step 2c
- `python3 scripts/wiki-lint.py`. Heuristic: no contradictions; register rows S2-9/S2-10 linked from the design article.

## [2026-12-30] learn | builder tests and compile-fail snippets (step 2d)
- `BuilderSuite` (13 tests): positive records and 8 compile-fail cases with their exact messages; `Compile.scala` back (scala3-compiler on the core test classpath). Learned: `saferExceptions` tracks checked exceptions only; `.throws` body needs `CanThrow` inside the result (`(F, View) ->{C} (CanThrow[X] ?->{C} ...)`). Recorded in [Functional DSL with a Capability Layer](project/functional-capability-layer.md), "Step 2d". `./mill __.test` green (1781 tasks).

## [2026-12-30] lint | step 2d
- `python3 scripts/wiki-lint.py`. Heuristic: the design's `.throws[E]` text says "CanThrow faults"; the status section now states the checked-only limit.

## [2026-12-30] learn | Kernel capture-checked (step 3a, agent K)

Assembly, Engine, Instance, MutationKernel under capture checking: pure views `X^{}` in kernel collections (S2-2 solved), lookups take `X^`, stored closures became data (`After`, `HandlerOp`), `Engine.Wake`. DynamicBank still blocked by P3-F13. See [Functional DSL with a Capability Layer](project/functional-capability-layer.md).

## [2026-12-30] lint | after step 3a

`python3 scripts/wiki-lint.py`: 0 errors. Heuristic: the S2-2 register row still says "not capture-checked"; updated with the solution.

## [2026-12-30] ingest | S3-1 Array signatures and file order

Raw [S3-1 probes](../raw/scala/2026-12-30-separation-checking-array-order.md): minimal repros (sep enum then cc enum; generic array writer then cc enum), upstream search (#24649, #26527; none for the order effect). Compiled into the [register](scala/capture-checking-compiler-issues.md) row S3-1.

## [2026-12-30] learn | Kernel separation-checked (step 3a, E5, agent K)

All capture-checked files of `core` are separation-checked; `Program`, `Coordinator`, `Scheduler`, `LevelPool`, `StructureLog` are `caps.Mutable`; `update def`s chosen by the compiler (strip all, re-add where asked: 117 to 63). Rti and FederateLink checked with untracked lock-guarded fields. See [Functional DSL with a Capability Layer](project/functional-capability-layer.md) and [Separation Checking in the Engine](scala/engine-separation-checking.md).

## [2026-12-30] lint | after step 3a separation checking

`python3 scripts/wiki-lint.py`: 79 articles, 0 errors. Heuristic: the engine article's status said FederateLink unchecked; updated. The Zinc tooling row now points to S3-1 as the probable cause.

## [2026-12-30] learn | LF tools emit the capability-typed DSL (step 5)
- Generator: builder reactions with LF text (`withCode`), typed element fields, children as fields (`c.p`), companion helpers, main object in `X.main.scala` (not safe), footprint inference (118 reactions in 78 files). LF examples: `x.reactor.p` → `x.p`, `AssertionError` → `IllegalStateException` (safe mode), `Spacing.lf` declared `late` (real bug), `Sieve.lf` mutation restructured. Feature 023: rules `GeneratedCodeIsCaptureChecked`, `FootprintIsInferred`, `NoFootprintWhenUnknown`, `UndeclaredEffectDoesNotCompile` (compiles generated code). Recorded in [LF Tools](project/lf-tools.md), [Functional DSL with a Capability Layer](project/functional-capability-layer.md) "Step 5", register rows S5-1–S5-5 in [Capture-Checking Compiler Issues](scala/capture-checking-compiler-issues.md). `gh search issues` found no exact upstream issue for S5-1 (document only).

## [2026-12-30] lint | step 5
- `python3 scripts/wiki-lint.py`. Heuristic: `lf-tools.md` still described `Body.Pure` and `.withTardy`; fixed. Docs 027/028 said `throw AssertionError`; fixed. Doc 012 still shows `sink.reactor.in` in a hand-written example (agent H's scope, left as is).

## [2026-12-30] learn | Footprint parallelism (step 3a, E4, agent K)

`Access` (reads/writes from declarations and `.state[F]`), relaxed priority edges, loop check on the full LF order, level proof, `Rec.merge` in `Scheduler.runOne`. `FootprintParallelSuite`: parallel = serial (property, 60 random reactors), mutation checks of the tests. See [Level-Parallel Assembly from Declared Footprints](scheduling/level-parallel-footprints.md).


## [2026-12-30] learn | E4: writes outside the footprint (chained `withX`)
- `withX` of a footprint type returns the whole state, so chained updaters write outside `.state[F]`; `Rec.merge` dropped them. Fix: run-time `Rec.stray` check (`ReactorError`) and generator over-approximation (any `.withX(`). 028 golden regenerated (10 files). See [level-parallel-footprints](scheduling/level-parallel-footprints.md).

## [2026-12-30] lint | wiki-lint 0 errors; heuristic: no contradictions (the "run time does not check it again" claim was corrected)

## [2026-12-30] ingest | step 6 compiler notes
- [Step 6 migration](../raw/scala/2026-12-30-step6-handwritten-migration.md) (raw): probes S6-1–S6-8 and the upstream search log.

## [2026-12-30] learn | hand-written reactors on the typed builder (step 6)
- All hand-written reactors (features steps, core tests, literature-zio, bench, examples-common test) are capture-checked and in safe mode; only `DynamicBank` stays (P3-F13). Literature drivers in `XMain.scala`. Bank parents migrate with `Bank.ports` plus the new `Bank.views` (S6-1); a written bank port is a `BankPorts` field. Compile-fail scenarios for 002, 010, 012, 014, 011 (011: only a write through a named member is static, S6-2; deviation in doc and spec 011). Footprints for `StateReset`, `RandomSource`, `HeartbeatBully.Node`. Recorded in [Functional DSL with a Capability Layer](project/functional-capability-layer.md) "Step 6", register rows S6-1–S6-7 and three tooling rows in [Capture-Checking Compiler Issues](scala/capture-checking-compiler-issues.md), [Literature Examples](project/literature-examples.md). `gh search issues` found no exact upstream issue (document only).

## [2026-12-30] lint | step 6
- `python3 scripts/wiki-lint.py`. Heuristic: the step 2c list of old-API files was outdated (now marked "until step 6"); S5-3 workaround updated for `Bank.views`; doc 012 `sink.reactor.in` fixed (9d32500).


## [2026-12-30] ingest | E4 QuadBench JMH
- [E4 QuadBench](../raw/scala/2026-12-30-e4-quadbench-jmh.md) (raw): footprints on 4 workers 2.9× (Typelevel) and 3.2× (zio) faster than serial; numbers in [level-parallel-footprints](scheduling/level-parallel-footprints.md).

## [2026-12-30] lint | E4 QuadBench
- `python3 scripts/wiki-lint.py` 0 errors. Heuristic: no contradictions with the 2026-12-20 numbers (same 3×).

## [2026-12-30] ingest | E7 consume probes
- [E7 consume probes](../raw/scala/2026-12-30-e7-consume-children-probes.md) (raw): `consume` on a `Reactor` (SharedCapability) is a no-op; exclusive reactor fields are rejected. Register row S3-2; [design article](project/functional-capability-layer.md) step 3a E7: run-time check kept, `ChildConsumeSuite`.

## [2026-12-30] lint | E7
- `python3 scripts/wiki-lint.py` 0 errors. Heuristic: the step 2 "E7 skipped" note now points to the step 3a result.

## [2026-12-30] learn | DynamicBank on the typed builder, module `library`
- In `core`, the builder version compiles incrementally but fails from a clean build (P3-F13); moved to the new module `library` (cc, sep, safe), `make: I -> Responder[O]^{caps.fresh}`. `core` has no old-API reactor left. Updated: [design article](project/functional-capability-layer.md), [register](scala/capture-checking-compiler-issues.md) P3-F13, [project setup](scala/project-setup.md), [mutations](reactors/mutations.md); AGENTS.md module list.

## [2026-12-30] lint | DynamicBank move
- `python3 scripts/wiki-lint.py` 0 errors. Heuristic: the stale `reactors.cap.DynamicBank` row in project setup was fixed.

## [2026-12-30] learn | Old reaction API removed
- `Reaction(on = ...)(body)`, `Reaction.mutation`, `Reaction.declared` and `Watchdog.onExpiry` removed from `Model.scala`; the two last `onExpiry` users (feature steps) use `.handler[S]`. `Reaction.of` is `private[reactors]` (LF `Elaborator` only, unchecked). Clean `./mill __.test` green. Updated: [design article](project/functional-capability-layer.md).

## [2026-12-30] lint | Old API removal
- `python3 scripts/wiki-lint.py` 0 errors. Heuristic: the "Old API stays" line was false; replaced.

## [2026-12-30] ingest | E2 static holes
- [E2 static-hole probes](../raw/scala/2026-12-30-static-holes-runtime-checks.md) (raw): `.connects(out)` of an own output compiles and `MutationKernel.checkDeclared` rejects it; a `Reaction.of` body writing an undeclared port is rejected by `Engine` `Ctx.write`. Register rows S7-1 (`Rec.stray`), S7-2 (`.connects`), S7-3 (`Reaction.of`).

## [2026-12-30] learn | E2: run-time effect checks stay; snippets on the builder
- The `Engine` `Ctx` checks and `MutationKernel.checkDeclared` stay: the static check has holes (S5-3, S6-2, S7-1–S7-3). Comment above `Ctx`; core `RuntimeCheckSuite`. Design article: "Cleanup and E2 status". Also removed `Reaction#deadline(d)(h)` and `Reaction#tardy(h)` (unchecked; four uses in `DeadlineReactors` moved to the builder).
- Every old-API snippet moved to the builder: feature docs 002, 005, 006, 007, 009, 010, 012, 014, 016, 024; specs 009, 012, 014 (comments); bully README; wiki [mutations](reactors/mutations.md) (API section was still direct style, `cap/` paths), [runtime implementation](project/runtime-implementation.md), [federation](project/federation-implementation.md), [supervision](project/deterministic-supervision.md), [gotchas](scala/implementation-gotchas.md). Historical [proposal](project/functional-dsl-proposal.md) and [migration guide](project/functional-dsl-migration.md): status note; the guide has an arguments-form-to-builder table. `docs/features/013-supervision.md` line 43 left for the 013 branch.

## [2026-12-30] lint | Cleanup heuristic lint
- `python3 scripts/wiki-lint.py` 0 errors. Heuristic fixes: [publishing](project/publishing.md) listed 9 published modules (now 10 with `library`, `./mill resolve __.publishArtifacts`); [design article](project/functional-capability-layer.md) said `DynamicBank` is in core/on the old API (now `library`, builder); register S2-10 workaround and [footprints](scheduling/level-parallel-footprints.md) table named the old API; the index row of [capability DSL](scala/capability-dsl.md) said "the only DSL" (historical since 2026-12-29). E7 is recorded as not done (run-time check kept) everywhere.

## [2026-12-30] ingest | E6 typed-fault probes
- [E6 typed-fault probes](../raw/scala/2026-12-30-e6-typed-faults-probes.md) (raw): `onCrash[X]` with a `ClassTag` compiles in safe mode; safe code cannot construct `java.io` exceptions; a `.throws` file makes every referrer experimental; an undeclared checked exception fails "The capability to throw exception Overheated is missing". Register rows S8-1, S8-2 (numbered S7 on the branch; renumbered at the merge with the cleanup branch, which took S7-1–S7-3).

## [2026-12-30] learn | E6 typed faults
- `Fault.Crashed.error: Thrown(text, types)`, `Strategy.onCrash[X]`/`onCrashOf`, nearest type wins before the kind rule. Feature 013: rules `BodyThrowsCheckedException`, `CrashRuleDecides`, 7 scenarios. Updated: [design article](project/functional-capability-layer.md) step 7 E6, [Deterministic Supervision](project/deterministic-supervision.md), [register](scala/capture-checking-compiler-issues.md).

## [2026-12-30] learn | Features 034 and 035 (step 7)
- New features 1:1:1: 034 capability-typed reactions (rules BodyCapturesOnlyDeclaredElements, EffectsWithinDeclaredEffects, ReactorCodeIsSafe, UndeclaredWriteFailsAtRunTime, ReactorAtOnePlace) and 035 footprint parallelism (FootprintIsChecked, SeparateFootprintsShareLevel, LoopCheckKeepsPriority, StrayWriteFails, invariant ParallelEqualsSerial); both families. Ported and deleted `FootprintParallelSuite`, the compile-fail cases of `BuilderSuite` and the run-time case of `ChildConsumeSuite`. Updated: [design article](project/functional-capability-layer.md) step 7, [Allium features](project/allium-features.md) (034/035 rows replaced the `reactors.cap` ones), [footprints](scheduling/level-parallel-footprints.md) evidence, [register](scala/capture-checking-compiler-issues.md) S7-1 test.

## [2026-12-30] lint | Step 7 features
- `python3 scripts/wiki-lint.py` 0 errors. Heuristic: register ids clashed with the cleanup branch (both used S7); E6 rows renumbered S8-1, S8-2 in the merge. Stale feature-list rows 034/035 (`reactors.cap`) replaced. No orphan: 034/035 docs link the wiki; wiki links the features.

## [2026-12-30] learn | CI: safe-mode race in parallel compiles (S9-1)
- First CI run of PR #8 (billing fixed) failed: `features.test.compile` reported `extends Stateless` in `DeadlineReactors.scala` as "neither compiled in safe mode nor tagged with @assumedSafe". A fresh local checkout compiled. Cause: [scala/scala3#27737](https://github.com/scala/scala3/issues/27737) (shared flag in `SafeRefs` between parallel compiler runs), fixed by [#27883](https://github.com/scala/scala3/pull/27883) on 2026-12-29, after our pinned nightly 12-18; no published nightly has it yet. Workaround: `./mill -j 1 __.compile` in CI (both jobs). Rejected: `@caps.assumeSafe` on `Reactor`/`Stateless` (the race can hit any type). Updated: [register](scala/capture-checking-compiler-issues.md) S9-1, [project setup](scala/project-setup.md) next bump.

## [2026-12-30] lint | S9-1
- `python3 scripts/wiki-lint.py` 0 errors. Heuristic: the tooling row "assumeSafe is marked @experimental" may be the same race; noted there.


## [2026-12-30] learn | JMH of the capability layer vs main (step 8)
- New [Capability Layer Benchmarks](scheduling/capability-layer-benchmarks.md), raw [JMH vs main](../raw/scala/2026-12-30-capability-layer-jmh-vs-main.md): main bb44d1c vs PR 84e7530, plus main on the nightly for attribution. Typelevel and `BodyBench` unchanged; zio trivial reactions +5 % to +11 %, about half from the nightly compiler. Updated: [design article](project/functional-capability-layer.md) step 8, [old benchmarks](scheduling/capability-redesign-benchmarks.md) status.

## [2026-12-30] lint | Step 8
- `python3 scripts/wiki-lint.py` 0 errors. Heuristic: the old benchmark article now points to the new one; no orphan (index row, design article and old article link it).

## [2026-12-30] ingest | Capability review probes
- [Review of the capability layer](../raw/scala/2026-12-30-capability-review-probes.md) (raw): 15 hostile programs before and after, what `Rec.of` accepts as a state field, how a macro sees capability types, compiler messages, upstream search (#27877, #27947 found).

## [2026-12-30] learn | Review of PR 8: capture checking to its limits
- Closed in the types: the view escaped a body, chained footprint writes (S7-1), `c.reactor.p` and `b(i).p` (S5-3), undeclared `Mutation.effects`, public `Effects`/`Rec.unsafe`, capability state fields. New run-time guard: a view read after its body (S9-3, `LazyList`). Also fixed: a footprint of a field with a capital name (`withN`/`N`).
- Updated: [design article](project/functional-capability-layer.md) section "Review", [footprints](scheduling/level-parallel-footprints.md), [register](scala/capture-checking-compiler-issues.md) (S5-3, S6-1, S6-2, S7-1, S9-1; new S9-2–S9-7), [project setup](scala/project-setup.md) (nightly 20261230), [migration](project/functional-dsl-migration.md), [LF tools](project/lf-tools.md). Features 011, 012, 023, 034, 035.

## [2026-12-30] lint | Capability review
- `python3 scripts/wiki-lint.py` 0 errors. Heuristic: the E2 hole list in the design article is marked out of date and points to "Review"; `.state[F]` in the footprint article takes a type constructor; the register rows of closed holes say so.

## [2026-12-30] learn | JMH after the capability review
- [Capability Layer Benchmarks](scheduling/capability-layer-benchmarks.md), raw [before and after](../raw/scala/2026-12-30-capability-review-jmh.md): `fan`, `quad`, `quadW4` within error; `chain` too noisy to decide.

## [2026-12-30] lint | JMH after the capability review
- `python3 scripts/wiki-lint.py` 0 errors.

## [2026-12-30] ingest | Recheck of workarounds, unused Scala 3 features
- [Recheck on nightly 20261230](../raw/scala/2026-12-30-nightly-recheck-and-missed-features.md) (raw): old against new nightly per register row, what safe mode accepts, flags, tool modules.

## [2026-12-30] learn | Only S9-1 is fixed; gaps S9-2 to S9-4 closed by macros
- New `SafeGaps.scala`: mutable or lazy port, action and state types, and clock or random calls in a body, do not compile. Restored `strictEquality` (lost in a merge), new `-Yexplicit-nulls`. `lfsyntax` in safe mode, `lfparser-zio` capture-checked.
- Updated: [register](scala/capture-checking-compiler-issues.md), [design article](project/functional-capability-layer.md), [safe mode](scala/safe-mode-and-capture-checking.md), [Safe Scala](project/safe-scala-for-reactors.md), [project setup](scala/project-setup.md), [LF tools](project/lf-tools.md). Feature 034.

## [2026-12-30] lint | Recheck and unused features
- `python3 scripts/wiki-lint.py` 0 errors. Heuristic: the "no check exists" statement in the design article is replaced; the register rows S9-2 to S9-4 agree with feature 034.

## [2026-12-30] ingest | User code in safe mode
- [Can users write their whole program in safe mode?](../raw/scala/2026-12-30-user-code-in-safe-mode.md) (raw): probes before and after, how `assumeSafe` works for libraries.

## [2026-12-30] learn | Whole programs in safe mode
- Safe code could write reactors but not configure, assemble or run them; fixed for both runtimes. Updated: [design article](project/functional-capability-layer.md), [safe mode](scala/safe-mode-and-capture-checking.md) (procedure for libraries). Feature 034 `SafeCodeRunsPrograms`.

## [2026-12-30] lint | User code in safe mode
- `python3 scripts/wiki-lint.py` 0 errors. Heuristic: the E3 statement on entry points is replaced in the design article and in feature 034.

## [2026-12-30] learn | Load-proof LevelPool test
- CI failed in `LevelPoolSuite` on `eecd330`. The old and new `LevelPool` gave the same counts under load, so the test was at fault; it now waits for a helper instead of counting. Updated: [Runtime Implementation](project/runtime-implementation.md).

## [2026-12-30] lint | Load-proof LevelPool test
- `python3 scripts/wiki-lint.py` 0 errors.

## [2026-12-30] lint | monitor review of PR #8 (bb44d1c..a822fbe)
- `python3 scripts/wiki-lint.py` (80 articles, 0 errors); every article has a `> Raw:` line; `./mill <module>` check clean.
- Path check: 19 new hits, all to deleted code (`reactors.cap`, `modules/capports`, `modules/safe`, `Footprint.scala`) in sections marked historical or "status 2026-12-29"; no fix needed.
- The 11 new articles each have inbound links and an index row.
- Fixed [Capability Redesign](project/capability-redesign.md): "draft PR #8 waits for review" (merged 2026-12-30) and the compiler pin row (now `20261230-043d705`, per `build.mill` and [Project Setup](scala/project-setup.md)).
- Open: [Tpolecat Scalac Options](scala/tpolecat-scalac-options.md) lists the flags for Scala 3.10.1; the build now uses the 3.11 nightly, so the list may differ (not checked).

## [2026-12-30] learn | One directory per feature
- Owner decision: spec, document and scenarios of a feature are together in `features/NNN-name/` (before: `specs/`, `docs/features/`, `features/`); the out-of-scope file is `features/out-of-scope.json`. Older entries of this log keep the old paths. Updated: [Allium Features](project/allium-features.md) (layout, gate over many spec directories), paths in the other articles.

## [2026-12-30] lint | One directory per feature
- `python3 scripts/wiki-lint.py` 0 errors. Heuristic: no other article states the old layout as current; [Feature Review 2026-12](project/feature-review-2026-12.md) keeps it as history.

## [2026-12-30] learn | scala-allium PR #31 (a directory per spec)
- Review with probe tests at `096fb69`. Updated: [Allium Features](project/allium-features.md).

## [2026-12-30] lint | scala-allium PR #31
- `python3 scripts/wiki-lint.py` 0 errors.

## [2026-12-30] learn | Coverage gate of scala-allium 0.2.0
- scala-allium 0.2.0 has `SpecFiles.PerDirectory` ([PR 31](https://github.com/Chili-Piper/scala-allium/pull/31)); `CoverageGateSuite` uses `ObligationGate.run` and `lint` again. The CLI is 3.10.0. Updated: [Allium Features](project/allium-features.md), [Project Setup](scala/project-setup.md), [Capture Checking: Compiler Issues](scala/capture-checking-compiler-issues.md) (`assumeSafe` error also after a dependency change).

## [2026-12-30] lint | Coverage gate of scala-allium 0.2.0
- `python3 scripts/wiki-lint.py` 0 errors. Heuristic: replaced the notes that said 0.1.0 and PR 31 "open, not used".

## [2026-12-30] lint | monitor review of PR #13, one directory per feature (a3228f3..4f6039a)
- `python3 scripts/wiki-lint.py` (80 articles, 0 errors); every article has a `> Raw:` line; path and `./mill <module>` checks: only known hits.
- No article outside `log.md` still names `specs/NNN-*.allium` or `docs/features/` as current. AGENTS.md matches the tree (`features/NNN-name/`, `features/out-of-scope.json`).
- Fixed [Feature Review 2026-12](project/feature-review-2026-12.md): the old `specs/plan/out-of-scope.json` path now also names its new place.

## [2026-12-30] learn | CLAUDE.md is a symlink again
- `CLAUDE.md` was a drifted copy of `AGENTS.md` since 5b4aebc; now a symlink. Updated: [Project Setup](scala/project-setup.md) (gotcha).
- Checks: checkFormat clean; `./mill -k __.test`: 1 failed (known flaky `CarBrakeSuite`; passes alone).

## [2026-12-30] lint | CLAUDE.md symlink
- `python3 scripts/wiki-lint.py` 0 errors.

## [2026-12-30] ingest | Architecture Decision Records
- Five sources in `raw/software-architecture/`. New: [Architecture Decision Records](project/architecture-decision-records.md). Six ADRs in `docs/adr/`, written from decisions that the wiki had recorded.
- Updated (link to the ADR): [Build Tool Decision](project/build-tool-decision.md), [Runtime Implementation](project/runtime-implementation.md), [LF Tools](project/lf-tools.md), [Deterministic Supervision](project/deterministic-supervision.md), [Functional DSL and Model](project/functional-dsl-proposal.md), [Functional DSL with a Capability Layer](project/functional-capability-layer.md), [Capability Redesign](project/capability-redesign.md), [Level-Parallel Assembly](scheduling/level-parallel-footprints.md), [Allium Features](project/allium-features.md).

## [2026-12-30] lint | Architecture Decision Records
- `python3 scripts/wiki-lint.py` 0 errors. Heuristic: no contradiction found; open: no recorded reason for two library families.

## [2026-12-30] learn | Why two library families
- Owner: support both ecosystems (broader user base, integration with their libraries). Updated: ADR 0002, [Runtime Implementation](project/runtime-implementation.md), [Architecture Decision Records](project/architecture-decision-records.md). Closes the open point of the entry above.

## [2026-12-30] lint | Why two library families
- `python3 scripts/wiki-lint.py` 0 errors.

## [2026-12-30] learn | A global gitignore hid an ADR
- CI failed on a broken link: `*-build-*` in the global gitignore hid ADR 0001. Renamed to `0001-use-mill.md`. Updated: [Architecture Decision Records](project/architecture-decision-records.md) (gotcha), [Build Tool Decision](project/build-tool-decision.md) (link).

## [2026-12-30] lint | A global gitignore hid an ADR
- `python3 scripts/wiki-lint.py` 0 errors, also in a clean clone.

## [2026-12-30] learn | Load-proof LevelPool failure test
- CI failed in `LevelPoolSuite` on `514b66a` (7 reactions ran, limit 4): a race in the test, not in `LevelPool`. The test now waits for the recorded failure. Updated: [Runtime Implementation](project/runtime-implementation.md).

## [2026-12-30] lint | Load-proof LevelPool failure test
- `python3 scripts/wiki-lint.py` 0 errors.

## [2027-01-01] learn | `Async` overuse in the zio-blocks driver
- Review of `runtime-zio`: no recorded reason for `Async` in the whole driver, 3 of 8 `Driver` methods are primitive waits, all callers `.block`. Open question added to [Runtime Implementation](project/runtime-implementation.md).

## [2027-01-01] lint | `Async` overuse note
- `python3 scripts/wiki-lint.py`; checked that the note agrees with ZIO Blocks and with the driver bullets.

## [2027-01-01] learn | Direct-style zio driver
- Owner decision: no `Async` in `runtime-zio`; one blocking loop per enclave on its own thread. JMH 1.13–1.19 x faster on trivial reactions, equal on heavy ones. Found and fixed: the old driver did not stop physical sources after a failure or a cancel. Updated: [Runtime Implementation](project/runtime-implementation.md), [ZIO Blocks](scala/zio-blocks.md), [Federation Implementation](project/federation-implementation.md), [Scala Project Setup](scala/project-setup.md), [Functional Capability Layer](project/functional-capability-layer.md).
- `CarBrakeSuite` under load: old and new driver fail alike (paired runs: 4 of 5 each with up to 16 busy loops, 0 of 9 each with 8).

## [2027-01-01] lint | Direct-style zio driver
- `python3 scripts/wiki-lint.py` 0 errors. Heuristic: outdated `Async` driver claims replaced; zio-blocks history kept as history.

## [2027-01-02] learn | Lifetime of running work
- Owner decision: the `Resource` owns running work, handles expose only its end (ADR 0007). `Async` is back in `runtime-zio`, for handles only. New: `startFederate`, `RtiEnd`, `RunCancelled`. Found and fixed: a wait for an RTI that closed early hung; `--rti` did not fail on a failed federate; `IO.async_` made the wait for the start time uncancelable; the ZIO release did not wait for its threads. Updated: [Runtime Implementation](project/runtime-implementation.md), [ZIO Blocks](scala/zio-blocks.md), [Federation Implementation](project/federation-implementation.md).

## [2027-01-02] learn | A closing `Dispatcher` drops tasks
- The full test run found a hang in the new RTI handle on Typelevel. Cause, fix and stress numbers: [Federation Implementation](project/federation-implementation.md).

## [2027-01-02] lint | Lifetime of running work
- `python3 scripts/wiki-lint.py` 0 errors. Heuristic: the claims "no `Async` in `runtime-zio`" and `Running.cancel()` replaced; the history entries stay.

## [2027-01-02] lint | monitor review of PR #15, blocking ZIO driver (4a2d284..efaba10)
- `python3 scripts/wiki-lint.py` 0 errors; path and `./mill` checks clean; every article has `> Raw:`.
- Checked the new driver text against `modules/runtime-zio/src/reactors/zio/Runtime.scala` (`rti: Resource[Async[RtiEnd]]`, Typelevel `Resource[IO, IO[RtiEnd]]`).
- Fixed: [Functional DSL Migration](project/functional-dsl-migration.md) still named `Resource[Async[Unit]]` for the zio `rti`.
- Fixed: [Architecture Decision Records](project/architecture-decision-records.md) did not link ADR 0007; added, with the index summary.
