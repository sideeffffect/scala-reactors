# Allium Features: Spec, Document, Scenarios

> Sources: Project owner, 2026-12-06; scala-allium 0.1.0 README and docs/testing-strategy.md (github.com/Chili-Piper/scala-allium); Allium language reference 3 (juxt/allium); first-hand setup, 2026-12-06; features 026–032, 2026-12-06; review fixes for 010–015, 2026-12-06; obligation tag lint, 2026-12-06
> Raw: none (owner decision and first-hand setup)

## Overview

Decision (project owner, 2026-12-06): every feature of the project is **specified in Allium**
(`features/NNN-name/NNN-name.allium`), **described for humans** (`features/NNN-name/NNN-name.md`, with Mermaid
diagrams) and **tested via Gherkin** (`features/NNN-name/*.feature`), 1:1:1. The Gherkin
scenarios run with cucumber-scala on both library families. The coverage gate of scala-allium
fails the build when an obligation of `allium plan` has no scenario. Old munit suites whose cases
became scenarios are deleted. Semantics come from the reactor papers, theses and upstream
implementations; a deviation needs an argument in the document and the spec.

## Owner answers (2026-12-06)

| Question | Answer |
|---|---|
| Granularity | ~28 fine features, one per concept (list below) |
| Layout | One directory per feature, `features/NNN-name/` (owner, 2026-12-30; before: `specs/` + `features/` + `docs/features/`, the scala-allium defaults) |
| Runtimes | Both families: each scenario runs on Typelevel and on ZIO |
| Git | Push to `main` often (AGENTS.md) |
| Property, fuzz, differential suites | Become "for any" scenarios: a step runs the ScalaCheck property with `PropertyCheck.run` |
| Shape obligations (`entity_fields`, `entity_optional`, `entity_relationship`, …) | Out of scope by category in `features/out-of-scope.json` |
| Gate in CI | Hard gate in `./mill __.test`, no pending baseline |

## Feature list

| # | Feature | Scope |
|---|---|---|
| 001 | logical-time | tags, microsteps, durations, tag order, delay |
| 002 | reactions | reactors, reactions, triggers/sources/effects, state, order in a reactor, pure reactions, failing reactions |
| 003 | connections | ports, connections, `after` delays, physical connections, fan-out, presence |
| 004 | precedence-and-levels | precedence graph, levels, causality loops, parallel workers |
| 005 | timers | offset, period, one-shot, timeout, microstep 0 |
| 006 | logical-actions | min_delay, min_spacing, policies, microstep scheduling, collisions |
| 007 | physical-actions | external scheduling, keepalive, physical tags |
| 008 | startup-shutdown-stop | startup, shutdown, timeout, request stop, keepalive, fast vs real time, target options |
| 009 | deadlines | deadline handlers, violations |
| 010 | modes | reset/history transitions, mode-local time and state |
| 011 | banks-and-multiports | banks, multiports, widths, interleaving |
| 012 | mutations | create/delete/connect/disconnect, priorities, incremental levels, DynamicBank |
| 013 | supervision | faults as events, restart/stop/escalate, strategies, intensity |
| 014 | watchdogs | start, stop, expiry handler |
| 015 | enclaves | enclaves, coordination, no busy wait |
| 016 | federation-decentralized | federates, links, codecs, after, maxwait, absent_after, tardy |
| 017 | federation-centralized | RTI, TAG/PTAG, stop consensus |
| 018 | transports | in-memory and TCP transports, frames |
| 019 | feature-interplay | mutations × supervision × enclaves × watchdogs × federation |
| 020 | lf-parser | both LF parsers, corpus, fuzz, agreement |
| 021 | lf-formatter | formatter, round trip |
| 022 | lf-validator | elaboration and validation |
| 023 | lf-scala-generator | LF → Scala |
| 024 | lf-exporter | Scala → LF |
| 025 | lf-diagrams | Graphviz and Mermaid diagrams |
| 026 | lfs-cli | the `lfs` commands |
| 027 | examples | the example programs |
| 028 | cross-family-conformance | both runtimes and both parsers agree |
| 029 | determinism | one observable trace per program: schedule explorer, random networks, enclaves, transports, LET example |
| 030 | inheritance | `extends`: chain order, inherited members and reactions, diamond once, cycles and conflicts |
| 031 | parameters | defaults, arguments, derived values, `--name value [unit]` on generated mains, validation |
| 032 | imports | relative paths, aliases, missing file/class, import cycles, name conflicts, imported preambles |
| 033 | warnings | warning kinds with kebab ids, `warning[id]` rendering, info severity; fail by default and allow per site (added 2026-12-19, [Fail on Warning](fail-on-warning.md)) |
| 034 | capability-typed-reactions | the builder makes the declared elements the capture set of a body: captured `var`, reactor method, undeclared port (also through a helper), `++` with an undeclared effect do not compile; safe mode for reactor code; the view stays in the body, the state is pure; the run-time check for untracked views (`Elements`) and for a view read after its body; one reactor object at one place (E7). Replaced the `reactors.cap` feature 034 (removed 2026-12-29); added 2026-12-30 |
| 035 | footprint-parallelism | `.state[F]` footprints: checked reads and writes, separate footprints share a level (LF deviation), loop check keeps priority, a hidden field fails, parallel = serial on both families. Replaced the `reactors.cap` feature 035; added 2026-12-30 |

## Not covered (deliberately, 2026-12-06)

These LF concepts have no feature. The argument for each is also in
`features/029-determinism/029-determinism.md` ("Not covered").

| Concept | Why not |
|---|---|
| `lf_async` / `lf_await` | Suspends a reaction across tags, so reactions stop being atomic. A Scala body is a plain function; suspension needs a fiber per reaction and a rule for triggers that arrive meanwhile (C drops them). A feedback connection `after d` gives the same effect deterministically (the handbook's own explanation). |
| UCLID5 verifier, Lean proofs | The model checker reads a C subset of reaction bodies; Scala bodies do not apply. The Lean lemmas are tested instead: independent reaction swap (029 `AnyTopologicalOrder`), observer equality (Theorem 2). |
| Tracing (`tracing`, `trace_to_csv`, Chrome trace) | The runtime always records a logical trace (`RunResult.trace`), the observer of 029. Binary trace files and physical-time trace points are tooling, not semantics. |
| Target properties `scheduler`, `single-threaded`, `logging` | They choose how reactor-c runs a level: speed only (`workers` is the Scala counterpart). GEDF deadline priority is in the engine (009 `DeadlinePriority`); it orders independent reactions, which no port observes. `logging` is diagnostics. The validator accepts and ignores them. |
| Clock synchronization (`clock-sync`, PTP/NTP) | Test federates share one host clock. Clock error is one term of the CAL latency (`L = O + X + N + E`), already covered by `maxwait` and the transport tests. |
| LET / generalized LET | `after` gives logical execution time (029 `LetOutputAtFixedDelay`, `LogicalExecutionTime.lf`). Generalized LET (a worker skips barriers until `t + LET`) is a speed-up, not semantics. |
| LF packages (`import A from <pkg/A.lf>`, Lingo) | No package manager in this project; the import is a warning (032 `PackageImportUnsupported`). |

## How it is built

```mermaid
flowchart LR
  spec["features/NNN-x/NNN-x.allium"] -->|allium plan| obl["obligations"]
  feat["features/NNN-x/*.feature<br/>@obligation:id"] --> gate["CoverageGateSuite<br/>(features.test)"]
  obl --> gate
  doc["features/NNN-x/NNN-x.md"] --> gate
  feat --> tl["features-typelevel.test<br/>Glue extends AllSteps"]
  feat --> zio["features-zio.test<br/>Glue extends AllSteps"]
  steps["steps/*Steps.scala<br/>(traits over Family)"] --> tl
  steps --> zio
  feat -->|"@cross only"| cross["crosscheck.test<br/>CrossGlue: both families"]
```

- `modules/features/test/src/reactors/features/`: `Family` (runtime, parser, `lfs` of one
  family), `World` (scenario state, shared `When` steps, `{duration}` parameter type),
  `steps/*Steps.scala` (one trait per feature), `AllSteps` (mixes them),
  `FeatureRunner` (one munit test per feature directory, runs Cucumber's `Main`),
  `CoverageGateSuite` (1:1:1 files per directory, coverage gate, `allium check` lint),
  `ObligationTagLint` + `ObligationTagLintSuite` (the tag lint below, with tests on fixture
  texts).

### Obligation tag lint (2026-12-06)

The coverage gate counts `@obligation` tags; it cannot see whether the steps of a scenario prove
them. The review found scenarios with 7–8 tags and failure obligations of one rule on the success
scenario of another. `ObligationTagLint` (`modules/features/test/src/reactors/features/ObligationTagLint.scala`,
run by `ObligationTagLintSuite` in `features.test`) checks every `features/**/*.feature` with
Cucumber's own Gherkin parser:

| Check | Rule |
|---|---|
| tag count | at most `ObligationTagLint.MaxTags` (3) `@obligation` tags per scenario; for an outline, per `Examples:` block (outline tags + block tags); `Feature:`/`Rule:` tags count |
| failure tag | `@obligation:rule-failure.<Rule>.<n>` only on a scenario whose title head (the words before the first ` — `) names `<Rule>`, or on an `Examples:` block whose name does |
| no tag | every scenario (every `Examples:` block) has at least one `@obligation` tag |

It reports every offender as `path:line: title: message`. `ObligationTagLint.allowList`
(`path:line`) silences known offenders; a stale entry fails the suite. Title convention for a
scenario that proves the failure of another rule: name both in the head,
`rule StopChildren, RestartChildren — stop ends a child for good`.
- `features-typelevel` / `features-zio`: the `Family` object and `class Glue extends AllSteps`.
  Cucumber makes one glue instance per scenario, so trait `var`s are per scenario.
- The gate downloads the pinned `allium` CLI (3.7.2, `Release.latest` of scala-allium 0.1.0) to
  `out/allium-cli`. The local `allium` may be older; use `out/allium-cli/3.7.2/allium` for the
  same diagnostics as CI.

## Status (2026-12-06)

All 32 features exist 1:1:1. `allium plan` (per spec, summed) gives 1229 obligations: 302
`rule_success`, 335 `rule_failure`, 113 `rule_entity_creation`, 120 `invariant`, 22
`config_default`, 11 `derived`, 3 `projection` (all covered by scenarios) and 323 shape
obligations (`entity_fields`, `entity_optional`, `entity_relationship`; out of scope).
`features-typelevel.test` runs 948 tests (scenarios and Outline rows); 5 scenarios are `@cross`. Every old munit suite is ported and deleted; `./mill __.test`
runs only `CoverageGateSuite`, `ObligationTagLintSuite`, the two family runners and
`CrossFeaturesSuite` (about 90 s per family). Counted 2026-12-06 after the federation parity
merge; `ObligationTagLint.allowList` is empty.

2026-12-19: feature 034 (effect capabilities) adds 38 obligations (9 shape, out of scope) and
28 scenarios per family.

2026-12-20 (phase 4 of the [capability redesign](capability-redesign.md)): the specs follow the
capability DSL. Obligations 1444 (1090 in scope) → 1519 (1151 in scope); scenario runs of
`__.test` 2283 → 2399 (both families); scenario headers 988 → 1040. New rules: 002 (3), 004 (3
and invariant `LevelsAreSeparate`), 011 (5), 012 (2), 014 (1), 034 (3), 035 (1). Each rule
whose proof moved to compile time keeps its run-time form for dynamic code, beside a static rule
`when: Compiled(source)`. Compile-time scenarios compile a source in the step with
`reactors.Compile.errors` (the dotty Driver; `typeCheckErrors` stops after the typer and misses
capture errors). Every Scala example of the feature documents compiles (`features.test`
`DocExamplesSuite`); generated-code examples equal the generator's output
(`DocGeneratedExamplesSuite`, one subclass per family). Details:
[raw](../../raw/scala/2026-12-19-phase4-features.md).

2026-12-30 (step 7 of the [capability layer](functional-capability-layer.md)): features 034
(capability-typed reactions, 11 obligations in scope) and 035 (footprint parallelism, 13 in
scope) are new; 013 got 5 obligations for typed faults (E6). `.throws` reactors make the step
traits experimental: `AllSteps`, `TypedFaultSteps` and the Typelevel `Glue` carry
`@experimental` (register S8-1).

Found while specifying (each with a scenario):

- Federations (029): with `after d > 0` two sender tags can map to one receiver tag; the second
  message was tardy. Now it piles up one microstep later, and safe-to-process is strict
  ([Federation Implementation](federation-implementation.md)).
- Imports (032): `importedClasses` overflowed the stack on files that import each other; a
  missing imported class was dropped silently; package `import` (from `Import.lf`) was not valid
  Scala; an imported file's preamble was not visible to the importer.

- Modes (reactor-c `modes.c`): `reaction(reset)` did not run on the first reset entry; shutdown
  ran only in the active mode (now: every mode that was ever active). Fixed in `Engine.scala`.
- `lfs`: missing file/directory threw (now code 1 with a message); `fmt --check` printed an empty
  stderr line; `gen-lf` took a generated class's companion for a `Main` object; `gen-lf` of a
  non-`Reactor` class threw `ClassCastException`. Fixed in `Lfs.scala`.
- The precedence graph has an edge from each reaction to every later reaction of its reactor
  (lfc: only to the next one); order and levels are the same ([Precedence Graph](../reactors/precedence-graph.md)).

Decided (2026-12-06): keepalive with physical actions. The handbook's "does not starve" is an
lfc rule, not a runtime rule: lfc sets `keepalive` (with a warning) when the property is not set
and the program has a physical action, for every target except C++ and Rust: C, CCpp, Python, TS, uC ([lfc keepalive source](../../raw/lingua-franca/2026-12-06-lfc-keepalive-physical-actions.md)). The runtime DSL stays
explicit, as reactor-cpp and reactor-rs. The LF to Scala generator follows lfc (feature 023,
rule PhysicalActionImpliesKeepalive). See [Actions and Timers](../reactors/actions-and-timers.md).

## How the specs were written (skill)

1. Infrastructure and one pilot feature first (005-timers): it fixed the file shapes, the step
   conventions and the gate.
2. Then one agent per group of 3–4 related features, each in its own git worktree, with one brief:
   read the wiki and raw sources, write spec → `allium plan` → scenarios → steps, port the old
   tests named in the brief, delete them, run all checks, commit, report.
3. Merge the branches one by one. Conflicts were only in shared files: `AllSteps.scala`
   (regenerate the `with` list from `trait *Steps` in `steps/`), old suites that two agents cut
   (both sides deleted cases: drop both sides), wiki articles (combine by hand).
4. After merging: compile (trait member clashes between step traits: rename), run both family
   runners (cross-feature ambiguous step texts: keep one shared step in `World`), then the gate.

### Skill: split a stacked scenario (2026-12-06)

1. Read the spec rule of each tag (`features/NNN-*/NNN-*.allium`): `rule-failure.R.n` is the `n`-th
   `requires` of `R` being false. Find the step that shows `R` did not fire (an exit code, an
   absent value, a value at another tag, no warning).
2. If the scenario's steps prove it, keep the tag and name `R` in the title head. If not, write a
   new scenario (often the same `Given`/`When`) whose `Then` asserts exactly that, with a title
   `rule R — <the precondition that fails> ...`.
3. A tag that the steps do not prove moves to a scenario that does (024: the
   `FederationExportsAsFederatedReactor` failure was on a federation export; it belongs on the
   plain reactor export). A duplicate invariant tag already proven elsewhere can go.
4. A scenario that proves an obligation of another spec moves to that feature directory: the
   gate scopes markers by directory (`GherkinCoverage.specOf`), so a foreign tag is an unknown
   marker (013 → 015 dropped message, 015 → 008 starvation without enclaves).
5. Run one feature on one family: `./mill features-typelevel.test.testOnly
   reactors.features.typelevel.TypelevelFeaturesSuite -- '*013*'` (munit glob on the directory
   name; several globs allowed).
6. Keep the branch green while burning down: start the allow-list with every offender (generated
   from the suite's failure output) and delete a feature's entries when it is fixed.

Split counts (2026-12-06): 33 new scenarios (001: 3, 003: 1, 006: 3, 007: 2, 008: 4, 012: 3,
013: 6, 014: 2, 020–023: 6, 026: 1, 027: 1, 032: 1), 2 moved, about 110 scenarios retitled
(heads that name every rule whose failure they prove) or newly tagged (60 had no tag). No spec rule changed: every failure obligation had an observable
outcome. New steps: `BankOf` (parametrized dynamic bank, `the dynamic bank starts N responders`),
a controller whose supervisor resumes on a watchdog expiry, `loading reports no warning that
mentions ...`.

## Gotchas

- `ObligationGate` of scala-allium 0.1.0 plans only specs directly in one directory; a spec in a
  subdirectory is a `Problem.NestedSpec`. With a directory per feature, `CoverageGateSuite` makes
  the steps itself: `cli.plan`/`cli.parse` per spec, one `Coverage.reconcile` over all specs,
  `cli.check` over all specs. One gate per directory does not work: a category in
  `out-of-scope.json` that a spec does not have is reported as `EntryIssue.NoMatch`.
  `SpecRef` has no public constructor: use `Layout(specsDir = dir).spec(name)`.
- A Gherkin doc string has no final newline; a step that writes it as a file should add one
  (the formatter's output ends with `\n`, so `fmt --check` fails otherwise).
- Generated programs (`examples-*`) are invisible to `features.test` at compile time but on the
  class path of `features-*` at run time: load them by reflection (`examples.Examples.mainOf`,
  `Class.forName`). Each `features-*` module has exactly one `examples-*`, so no `Family` method
  is needed (decision for 027/028, 2026-12-06).
- Agreement of the two families is stated against a stored reference (feature 028:
  `features/028-cross-family-conformance/golden/`): a missing reference is written from the run
  and the scenario fails, so new references show up in review. Non-`.feature` files in a feature
  directory do not disturb the gate.
- `allium check` warns `entity.unused` / `definition.unused` when an external entity or enum is
  used only through untyped trigger parameters; a black-box function (`is_program(name)`) or a
  boolean trigger parameter avoids the warning. `config` entries give `config_default`
  obligations; cover them with a scenario that uses the default.
- Cucumber expressions: `worker(s)` is optional text, so a literal parenthesis needs `\(`
  (`the tag \({duration}, {int})`); `{durations}` takes a bare list, not a
  quoted string.

- Two step traits that define the same step text (or member name) work alone and fail once
  mixed into `AllSteps`: Cucumber reports "matches more than one step definition"; Scala reports
  an override clash. Shared steps (`the run ends at the tag (d, m)`) live in `World`.
- `@cross` scenarios need both families in one JVM; `FeatureRunner.tags` is `not @cross` and
  `crosscheck.CrossFeaturesSuite` runs only `@cross` (glue `CrossGlue extends CrossSteps`).
- `./mill a.test b.test` runs only `a.test` (b is an argument); use `./mill a.test + b.test`.
- Cucumber passes with 0 scenarios (wrong glue package or path): `FeatureRunner` fails on
  `0 scenarios`.
- `ZIO`: `Resource.use` returning `RunResult` needs `given Unscoped[RunResult]` from package
  `reactors.zio`; outside that package `import reactors.zio.given`.
- Reactors built from step data cannot use `Timer(...)` etc. (names come from `val`s through
  `ValName`): use `Timer.named`, `Input.named`, `Action.named`, `Child.named`.
- Obligation ids embed `requires` indexes (`rule-failure.TimerFires.2`): reordering `requires`
  renumbers them; the gate then reports unknown markers.
- A scenario may carry up to 3 `@obligation:` tags when one run proves each of them (the tag
  lint above). A title head names every rule whose failure tag it carries.
- `Scenario Outline` with an `Examples` table works (cucumber-scala and the gate); a tag on the
  outline covers its obligations when it has rows.
- A regex step (`"""^the logical action delivers (.+)$"""`) matches any suffix: a second step
  with the same prefix is ambiguous for Cucumber. Make the prefixes distinct.
- Physical-time scenarios use `Family.runVirtual` (virtual clock: Typelevel `TestControl`, ZIO
  `VirtualClock` over the shared engine) and the steps of `VirtualClockSteps`
  ("the program runs under a virtual clock in real time with ... timeout ...", outside script).
- The virtual clock cannot make a reaction take time: a body's `Thread.sleep` did not move it.
  Since 2026-12-29 bodies are pure; body time is a platform cost (`BodyTime.Virtual(cost)`).
  To force a physical-time outcome in real time, gate it on the other side's progress. The
  `TardyMessageIsFault` scenario (013, `SupervisionSteps.GatedTardyHost`) makes the sender enclave
  wait on a `CountDownLatch` at 50 ms that the receiver enclave opens when `maxwait` lets it begin
  50 ms; the engine then marks the message late (`deliverRemote`: `begun && t0 == current`), on
  any machine. 014 does the same with a task that blocks the watchdog timer thread. Check that the
  step can fail: with the engine's `tardy(...)` call disabled, the scenario fails (no fault).
- Gherkin table cells are trimmed and Gherkin itself turns `\n` in a cell into a newline; a
  `{string}` keeps `\n` literally. `LfParserSteps.unescape` handles `\n`, `\t` and `\s` (a space,
  for the edges of a cell). Docstrings keep relative indentation and drop the last newline.
- A comparison of the two families (differential) cannot run in one feature module (one family
  each): a golden table written by the reference family replaces it, over fixed samples
  (`Gen.pureApply(params, Seed(i))`) so both families see the same inputs
  (`features/020-lf-parser/reference-results.tsv`, see [LF Tools](lf-tools.md)).

- A new LF file under `modules/examples-common/lf/` adds a row to
  `features/028-cross-family-conformance/golden/parsers.tsv`: the first 028 run writes it and
  fails, the second passes. When the generated Scala of existing files changes (031 mains with
  parameters), delete their rows and run 028 twice.
- LF programs for one feature go to `lf/<feature>/`; steps load them with
  `LfPrograms.mainOf("dir/File")` (`steps/LfProgramSteps.scala`).
- **`becomes true` plus the same `requires` is unreachable.** A rule `when: x: E.f becomes true`
  with `requires: x.f` has a failure obligation no scenario can reach (the trigger implies it).
  Use an event trigger instead (`when: MutationEnds(change)`, `when: LinkMessageArrives(m)`); then
  the failure obligations mean "not failed" and "no supervisor" (spec 019, review 2026-12, fixed
  2026-12-06).

## See Also

- [Runtime Implementation](runtime-implementation.md)
- [LF Tools](lf-tools.md)
- [Federation Implementation](federation-implementation.md): the determinism bug that 029 found
- [Logical Execution Time](../concurrency/logical-execution-time.md)
- [Formal Verification of Reactors](../determinism/formal-verification-of-reactors.md): how 029 tests the Lean results
- [Skill: Property-Based Testing](../skills/property-based-testing.md)
- [Feature Review 2026-12](feature-review-2026-12.md): open HIGH/MEDIUM findings against literature and upstream
