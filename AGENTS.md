# AGENTS.md

Rules for AI agents (and humans) in this repository. Keep this file short and true.

## What this is

Research into **concurrency with the Reactor model** and **deterministic systems**, implemented
in **Scala 3**.

Seed sources (talks):

- <https://www.youtube.com/watch?v=25x0UuSCKuU>
- <https://www.youtube.com/watch?v=SebmjYDu86U>

The repository has two parts:

1. **Scala 3 code**: Scala CLI project (`project.scala`), sources in `src/main/scala/reactors/`,
   tests in `src/test/scala/`.
2. **LLM wiki**: `raw/` + `wiki/`, in the Karpathy LLM wiki format. It is the long-term memory of
   this project.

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
   - design decisions and their reasons; alternatives rejected and why;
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
7. **Commit wiki changes together with the code** that they describe.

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
`src/main/scala/reactors/<File>.scala` plus the symbol name.

## Scala rules

- Scala 3, **Scala CLI**. All build config is in `project.scala` (`//> using` directives).
  Prefer Metals MCP for code intelligence (`scala-cli setup-ide .` creates the BSP config).
- **Build tool rule:** stay on Scala CLI while it is enough. If it is not enough (first case:
  a second module, for example a separate `-experimental` checker module, or any need for
  multi-module builds, custom tasks or publishing several artifacts), switch to **Mill**, not
  sbt. See `wiki/project/build-tool-decision.md`.
- Follow <https://nrinaudo.github.io/scala-best-practices/>. Pure functional style is preferred.
- Compiler flags include `-Werror`: warnings fail the build.
- Make small changes. After each change run, in this order: format, compile, test.
  Do not continue with a red build.
- Keep comments terse.

## Git workflow

- Work directly on `main`. Do not open PRs.
- Commit and push to upstream `origin/main` after each finished change. Never leave local
  commits unpushed.
- Run `git pull --rebase origin main` before you push. Never force-push.
- Push only after the checks below pass.

## Checks (run before each commit; CI runs the same)

```sh
scala-cli fmt .
scala-cli fmt --check . && scala-cli test .
python3 scripts/wiki-lint.py
```
