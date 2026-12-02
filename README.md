# scala-reactors

Research into concurrency with the **Reactor model** and **deterministic systems**, in Scala 3.

Seed talks:

- <https://www.youtube.com/watch?v=25x0UuSCKuU>
- <https://www.youtube.com/watch?v=SebmjYDu86U>

## Layout

- `src/`: Scala 3 code (sbt).
- `raw/` + `wiki/`: LLM wiki, the long-term memory of the project. Start at `wiki/index.md`.
- `AGENTS.md`: rules for agents (and humans). `CLAUDE.md` is a symlink to it.

## Checks

```sh
sbt scalafmtCheckAll scalafmtSbtCheck test
python3 scripts/wiki-lint.py
```
