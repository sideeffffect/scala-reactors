# scala-reactors

Research into concurrency with the **Reactor model** and **deterministic systems**, in Scala 3.
Reactors as in [Lingua Franca](https://www.lf-lang.org/): reactions fire at logical time tags, in
a fixed order, so the same inputs give the same outputs.

Seed talks:

- <https://www.youtube.com/watch?v=25x0UuSCKuU>
- <https://www.youtube.com/watch?v=SebmjYDu86U>

## What is here

- A reactor DSL and runtime: reactors, ports, timers, logical and physical actions, modes,
  deadlines, enclaves, parallel workers.
- **Two runtimes** on one shared engine: one on the Typelevel stack, one on
  [zio-blocks](https://github.com/zio/zio-blocks).
- **Two Lingua Franca parsers**: cats-parse, and a hand-written one without dependencies.
- LF tools (`lfs`): validate, format, diagrams, LF → Scala, Scala → LF.
- 86 conformance programs ported from the LF C target. Both runtimes run them; traces must agree.
- An LLM wiki (`raw/` + `wiki/`): the long-term memory of the project. Start at
  [`wiki/index.md`](wiki/index.md).

## Modules

All modules are under `modules/`. Build: [Mill](https://mill-build.org/) (`build.mill`).

| Module               | Stack      | Contents                                                          |
| -------------------- | ---------- | ----------------------------------------------------------------- |
| `core`               | shared     | DSL, assembly, effect-free `Engine`, `Platform` SPI               |
| `runtime-typelevel`  | Typelevel  | driver on cats-effect `IO` + fs2; `TestControl` virtual time      |
| `runtime-zioblocks`  | zio-blocks | driver on zio-blocks `Async`, `Scope` / `Resource`, `Stream`      |
| `lfsyntax`           | shared     | LF AST, formatter, `LfParser` interface                           |
| `lfparser-typelevel` | Typelevel  | LF parser on cats-parse                                           |
| `lfparser-zioblocks` | none       | hand-written recursive-descent LF parser (zio-blocks has none)    |
| `lf`                 | shared     | validator, generators, diagrams                                   |
| `cli`                | both       | `lfs` tool; `--parser` and `--runtime` choose the stack           |
| `examples`           | Typelevel  | example and conformance LF programs, generated Scala (golden)     |
| `crosscheck`         | both       | tests only: both runtimes and both parsers must agree             |

Shared modules have no third-party dependencies. Test suites for shared behaviour are abstract
(`RuntimeContract` in `core` tests, parser suites in `lfsyntax` tests); each stack extends them.

## Use a runtime

Typelevel (`IO`):

```scala
import reactors.*
import cats.effect.IO
import reactors.typelevel.Runtime

val result: IO[RunResult] = Runtime.run(MyMain(), RunConfig(fast = true))
```

zio-blocks (`Async`):

```scala
import reactors.*
import reactors.zioblocks.Runtime

val result: RunResult = Runtime.run(MyMain(), RunConfig(fast = true)).block
```

Both also have `Runtime.start(...)`: a resource that gives a `Running` handle (schedule physical
actions from outside, feed a stream, stop, join).

## Tools

```sh
./mill cli.launcher                       # builds out/cli/launcher.dest/run
L=out/cli/launcher.dest/run
$L check modules/examples/lf/Pipeline.lf          # validate (names, widths, causality)
$L levels modules/examples/lf/Pipeline.lf         # reactions with their levels
$L diagram --mermaid modules/examples/lf/Modes.lf # Graphviz (default) or Mermaid
$L fmt --write modules/examples/lf/*.lf           # format LF
$L gen-scala modules/examples/lf/Pipeline.lf --package my.pkg --out gen/
$L gen-scala modules/examples/lf/Pipeline.lf --runtime zio-blocks --out gen/
$L gen-lf examples.gen.PipelineMain       # Scala reactor program -> LF
$L --parser zio-blocks check modules/examples/lf/Pipeline.lf  # other LF parser
```

`--parser` is `typelevel` (default) or `zio-blocks`. `gen-scala --runtime` is `typelevel`
(default) or `zioblocks`; it selects the `LfMain` that the generated `main` calls.

## Checks

CI runs the same:

```sh
./mill __.reformat
./mill __.checkFormat && ./mill __.test
python3 scripts/wiki-lint.py
```

Regenerate the golden Scala files of `examples`: `UPDATE_GOLDEN=1 ./mill examples.test`.

## Known limits

- Enclave and physical-action programs depend on thread timing, so `crosscheck` does not compare
  their traces across runtimes (it checks that they run).
- Only the Typelevel runtime has virtual time (`TestControl`).
- The hand-written parser stops at nesting depth 256.

## For agents

Read [`AGENTS.md`](AGENTS.md) (`CLAUDE.md` is a symlink to it). The wiki rules there are strict.
