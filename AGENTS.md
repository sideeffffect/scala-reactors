# AGENTS.md

Rules for AI agents (and humans) in this repository. Keep this file short and true.

## What this is

Research into **concurrency with the Reactor model** and **deterministic systems**, implemented
in **Scala 3**.

Seed sources (talks):

- <https://www.youtube.com/watch?v=25x0UuSCKuU>
- <https://www.youtube.com/watch?v=SebmjYDu86U>

The repository has four parts:

1. **Scala 3 code**: Mill build (`build.mill`), modules under `modules/`. Shared, no third-party
   dependencies: `core` (DSL, effect-free engine), `library` (`DynamicBank` on the typed builder;
   after `core` because of compiler issue P3-F13), `lfsyntax` (LF AST, formatter, `LfParser`),
   `lf` (validator, generators, diagrams), `lfs-common` (`lfs` commands), `examples-common` (LF
   example programs). Typelevel family: `runtime-typelevel`, `lfparser-typelevel`,
   `lfs-typelevel`, `examples-typelevel`. ZIO family (zio-blocks only): `runtime-zio`,
   `lfparser-zio`, `lfs-zio`, `examples-zio`. A module depends on one family or none; only
   `crosscheck` (tests that both families agree) and `bench` (JMH, compares them) use both.
   Sources in `modules/<module>/src/`, tests in `modules/<module>/test/src/`.
   Shared behaviour goes in shared modules; tests for it are abstract suites that each family
   extends.
2. **Features**: `features/NNN-name/`: spec (Allium), document (Markdown), scenarios (Gherkin);
   see below.
3. **Decision records**: `docs/adr/`: one ADR per architecturally significant decision; see below.
4. **LLM wiki**: `raw/` + `wiki/`, in the Karpathy LLM wiki format. It is the long-term memory of
   this project.

## Features: spec, document, scenarios (STRICT)

Every feature of this project has one directory, `features/NNN-name/`. In it the feature must
be, **1:1:1**:

- **specified in Allium**: `NNN-name.allium` (language 3; `allium check` clean);
- **described for humans**: `NNN-name.md`, with Mermaid charts and diagrams;
- **tested via Gherkin**: `*.feature`, run with cucumber-scala on both library
  families (`features-typelevel`, `features-zio`). Each scenario carries the
  `@obligation:<id>` tag of the obligation it proves; the coverage gate
  ([scala-allium](https://github.com/Chili-Piper/scala-allium/), `features.test`
  `CoverageGateSuite`) fails when an obligation has no scenario or a directory lacks one of the
  three.

One feature = one spec = one document = one directory, with the same `NNN-name`. Step
definitions are traits in `modules/features/test/src/reactors/features/steps/`, mixed into
`AllSteps`. Shape-only obligations are out of scope in `features/out-of-scope.json`.
The source of truth for semantics is the reactor papers, theses and upstream implementations
(Lingua Franca, reactor-c/cpp/ts/rs/uc). Deviate only with an argument, written in the
"Deviations from upstream" section of the document and in a comment in the spec.
A change to a feature changes its spec, its document and its scenarios in the same commit.
See `wiki/project/allium-features.md`.

## Architecture decision records

`docs/adr/NNNN-title.md` holds the decisions that shape the whole system, are costly to reverse, or
change the reactor model. Rules and template: `docs/adr/README.md`. In short: one decision per
file, about one page. Never change the content of an accepted ADR: write a new one that supersedes
it and change only the status of the old one. The ADR owns the reason; feature documents and the
wiki link to it. Details of one feature stay in "Deviations from upstream" of its document.

## The wiki is mandatory (STRICT)

The wiki is not optional documentation. It is how this project remembers. Obey all rules below
in every session. No exceptions.

1. **Read before you work.** At the start of each task, read `wiki/index.md`. Then read every
   article that relates to the task. Prefer wiki knowledge to your own memory. If the wiki and
   your memory disagree, check the source, then fix the wiki.
2. **Learn from the wiki continuously.** Before each design decision, each new approach, and each
   fix attempt, search the wiki (`grep -ri <term> wiki/`) for related knowledge: earlier
   decisions, dead ends, known gotchas. Do not repeat a failed approach that the wiki records.
3. **Save everything you learn, immediately.** Each time you learn something, write it to the
   wiki in the same session. Do not wait for the end of the task. This includes:
   - concepts: reactors, actors, Lingua Franca, logical time, determinism, causality,
     schedulers, deadlines, discrete-event semantics, and all related theory;
   - papers, talks, blog posts, specs and code that you read (save the source in `raw/`);
   - design decisions and their reasons; alternatives rejected and why (significant ones: an ADR,
     and a link to it from the wiki);
   - experiments, benchmarks and their results (with the exact command and setup);
   - Scala 3 skills: language features, library APIs (cats-effect, fs2, ...), idioms, compiler
     errors and their fixes, performance tricks;
   - tooling and workflow knowledge (Scala CLI, Mill, Metals, scalafmt, CI);
   - reusable **skills**: step-by-step procedures that worked and that a future agent can repeat;
   - open questions, conjectures, dead ends and why they are dead.
4. **Sources go to `raw/` first.** Fetch an external source (transcript, paper, page) into
   `raw/<topic>/`, then compile it into `wiki/`. Never edit files in `raw/`.
5. **Lint after every change.** After each change to `wiki/` or `raw/`:
   - run `python3 scripts/wiki-lint.py` and fix every error it reports;
   - do the heuristic lint of the `karpathy-llm-wiki` skill (contradictions, outdated claims,
     orphans, missing cross-references, concepts without a page) and fix or report what you find;
   - append a `lint` entry to `wiki/log.md`.
6. **A task is not done** until the wiki contains what the task taught, `wiki/index.md` and
   `wiki/log.md` are updated, and the lint is clean.
7. **Commit and push wiki changes at once.** When the wiki lint is clean, commit and push to
   `origin/main` immediately. Do not collect wiki edits until the end of the task. Small wiki-only
   commits are good. If a wiki change describes code that you are still writing, commit it with
   that code.

Use the **`karpathy-llm-wiki` skill** for all wiki operations (ingest, query, lint, archive).
It defines the exact file formats.

### Wiki layout

- `raw/<topic>/<YYYY-MM-DD-slug>.md`: immutable source material, with a metadata header
  (source URL, collected date, published date).
- `wiki/<topic>/<concept>.md`: compiled articles. One level of topic directories only.
  Suggested topics (create a directory when the first article needs it):
  - `reactors`: the Reactor model, Lingua Franca, reactions, ports, actions, timers
  - `determinism`: deterministic concurrency, logical vs physical time, causality, superdense time
  - `concurrency`: actors, CSP, Kahn process networks, other models and their comparison
  - `scheduling`: runtime schedulers, deadlines, real-time, distributed execution
  - `scala`: Scala 3 skills, library APIs, idioms, gotchas
  - `skills`: repeatable procedures (how to ingest a talk, how to benchmark, ...)
  - `project`: research plan, decisions, open questions, status
- `wiki/index.md`: one row per article (link, summary, Updated date). Must match the files.
- `wiki/log.md`: append-only operation log (`ingest`, `query`, `learn`, `lint`).

Each article that has an implementation links to the Scala code, as
`modules/<module>/src/reactors/<File>.scala` plus the symbol name.

## Scala rules

- Scala 3, **Mill** (`./mill`, version pinned in `build.mill`). Never sbt.
  See `wiki/project/build-tool-decision.md` and `wiki/scala/project-setup.md`.
  Do not commit generated code: `examples-*` generate Scala from `modules/examples-common/lf/` at
  build time (`generatedSources`, with their `lfs-*` tool).
- Follow <https://nrinaudo.github.io/scala-best-practices/>. Pure functional style is preferred.
- **Functional core, no magic (STRICT).** Build the model and the DSL from plain Scala building
  blocks: immutable values (case classes, enums, `Vector`, `Map`), pattern matching, classes,
  traits, objects, aggregation, inheritance, abstract members and their overrides. A declaration
  is a value that code returns, not a call whose side effect registers it. Do not use
  statement-position calls that register something, builders that mutate and return `this`, or
  dynamic scopes kept in a `var` (like `inMode { ... }`). `var`, mutable collections, `null` and
  other side effects are allowed only in a small, well-scoped place, for example the
  performance-critical scheduler kernel. Such a place states its reason in a comment (with a
  benchmark if the reason is speed), and no mutable state escapes its API. The DSL follows this
  rule since 2026-12-29; see `wiki/project/functional-dsl-proposal.md`.
- Compiler flags are sbt-tpolecat's (`tpolecat.mill`, on typelevel/scalac-options) and include
  `-Werror`: warnings fail the build. `MILL_TPOLECAT_DEV=1` turns `-Werror` off locally.
- Make small changes. After each change run, in this order: format, compile, test.
  Do not continue with a red build.
- Keep comments terse.

## Git workflow

- Work directly on `main`. Do not open PRs.
- Commit and push to upstream `origin/main` often and continually: after each small, finished
  change that passes the checks. Do not wait for the end of the task. Many small commits are
  better than one large commit.
- Wiki changes: commit and push each one as soon as the wiki lint is clean (see wiki rule 7).
- Never leave local commits unpushed. Never end a session with uncommitted changes.
- Run `git pull --rebase origin main` before you push. Never force-push.
- Push only after the checks below pass.

## Checks (run before each commit; CI runs the same)

```sh
./mill __.reformat
./mill __.checkFormat && ./mill __.test
python3 scripts/wiki-lint.py
```
