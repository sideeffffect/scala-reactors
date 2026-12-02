# scala-reactors

Research into concurrency with the **Reactor model** and **deterministic systems**, in Scala 3.

Seed talks:

- <https://www.youtube.com/watch?v=25x0UuSCKuU>
- <https://www.youtube.com/watch?v=SebmjYDu86U>

## Layout

- Scala 3 code in Mill modules (`build.mill`): `core` (Reactor runtime), `lfsyntax` (Lingua Franca parser and formatter), `lf` (validator, LF→Scala and Scala→LF generators, diagrams), `cli` (`lfs` command-line tool), `examples`; all under `modules/`.
- `raw/` + `wiki/`: LLM wiki, the long-term memory of the project. Start at `wiki/index.md`.
- `AGENTS.md`: rules for agents (and humans). `CLAUDE.md` is a symlink to it.

## Checks

```sh
./mill __.checkFormat
./mill __.test
python3 scripts/wiki-lint.py
```

## Tools

```sh
./mill cli.launcher                       # builds out/cli/launcher.dest/run
L=out/cli/launcher.dest/run
$L check modules/examples/lf/Pipeline.lf          # validate (names, widths, causality)
$L levels modules/examples/lf/Pipeline.lf         # reactions with their levels
$L diagram --mermaid modules/examples/lf/Modes.lf # Graphviz (default) or Mermaid
$L fmt --write modules/examples/lf/*.lf           # format LF
$L gen-scala modules/examples/lf/Pipeline.lf --package my.pkg --out gen/
$L gen-lf examples.gen.PipelineMain       # Scala reactor program -> LF
```
