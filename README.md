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
- Architecture decision records: [`docs/adr/`](docs/adr/README.md).
- An LLM wiki (`raw/` + `wiki/`): the long-term memory of the project. Start at
  [`wiki/index.md`](wiki/index.md).

## Modules

All modules are under `modules/`. Build: [Mill](https://mill-build.org/) (`build.mill`).

| Module               | Family    | Contents                                                       |
| -------------------- | --------- | -------------------------------------------------------------- |
| `core`               | shared    | DSL, assembly, effect-free `Engine`, `Platform` SPI            |
| `lfsyntax`           | shared    | LF AST, formatter, `LfParser` interface                        |
| `lf`                 | shared    | validator, generators, diagrams                                |
| `lfs-common`         | shared    | the `lfs` commands, for any parser and runtime                 |
| `examples-common`    | shared    | example and conformance LF programs; abstract example suites   |
| `runtime-typelevel`  | Typelevel | driver on cats-effect `IO` + fs2; `TestControl` virtual time   |
| `lfparser-typelevel` | Typelevel | LF parser on cats-parse                                        |
| `lfs-typelevel`      | Typelevel | tool `lfs-typelevel`                                           |
| `examples-typelevel` | Typelevel | the examples, generated at build time, on `runtime-typelevel`  |
| `runtime-zio`        | ZIO       | blocking driver, zio-blocks `Resource`, `Stream`, `Async`      |
| `lfparser-zio`       | ZIO       | hand-written recursive-descent LF parser (zio-blocks has none) |
| `lfs-zio`            | ZIO       | tool `lfs-zio`                                                 |
| `examples-zio`       | ZIO       | the examples, generated at build time, on `runtime-zio`        |
| `crosscheck`         | both      | tests only: both runtimes and both parsers must agree          |

The two library families are Typelevel (cats-effect, fs2, cats-parse) and ZIO (zio-blocks only).
A module depends on one family or on none; only the test module `crosscheck` uses both.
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

zio-blocks (direct style, `run` blocks):

```scala
import reactors.*
import reactors.zio.Runtime

val result: RunResult = Runtime.run(MyMain(), RunConfig(fast = true))
```

You can write whole programs in safe mode (`import language.experimental.safe`); see
[feature 034](features/034-capability-typed-reactions/034-capability-typed-reactions.md#whole-programs-in-safe-mode).

Both also have `Runtime.start(...)`: a resource that gives a `Running` handle (schedule physical
actions from outside, feed a stream, stop, join).

## Tools

`lfs-typelevel` and `lfs-zio` have the same commands. Each uses the LF parser of its family, and
the `main` that `gen-scala` generates runs on the runtime of its family.

```sh
./mill lfs-typelevel.launcher             # builds out/lfs-typelevel/launcher.dest/run
L=out/lfs-typelevel/launcher.dest/run
$L check modules/examples-common/lf/Pipeline.lf          # validate (names, widths, causality)
$L levels modules/examples-common/lf/Pipeline.lf         # reactions with their levels
$L diagram --mermaid modules/examples-common/lf/Modes.lf # Graphviz (default) or Mermaid
$L fmt --write modules/examples-common/lf/*.lf           # format LF
$L gen-scala modules/examples-common/lf/Pipeline.lf --package my.pkg --out gen/
$L gen-scala --tree modules/examples-common/lf --package examples --out gen/
$L gen-lf examples.pipeline.PipelineMain  # Scala reactor program on the classpath -> LF
```

## Checks

CI runs the same:

```sh
./mill __.reformat
./mill __.checkFormat && ./mill __.test
python3 scripts/wiki-lint.py
```

Generated Scala is not committed: `examples-typelevel` and `examples-zio` generate it at build
time from `modules/examples-common/lf/` (into `out/examples-*/generatedSources.dest/`).

## Known limits

- Enclave and physical-action programs depend on thread timing, so `crosscheck` does not compare
  their traces across runtimes (it checks that they run).
- Only the Typelevel runtime has virtual time (`TestControl`).
- The hand-written parser stops at nesting depth 256.

## For agents

Read [`AGENTS.md`](AGENTS.md) (`CLAUDE.md` is a symlink to it). The wiki rules there are strict.

## Publishing

Libraries are published to Maven Central as `com.github.sideeffffect::reactors-<module>` from
GitHub releases (tag `vX.Y.Z`). See [wiki/project/publishing.md](wiki/project/publishing.md).

## License

Apache-2.0, see [LICENSE](LICENSE).
