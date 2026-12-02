# Scala Project Setup

> Sources: First-hand setup of this repository, 2026-12-02
> Raw: none (first-hand experience)

## Overview

The build uses **Scala CLI** (see [build tool decision](../project/build-tool-decision.md)).
All config is in `project.scala`. Versions: Scala `3.10.1`, JVM `21`, munit `1.3.6`,
scalafmt `3.11.5` (from `.scalafmt.conf`), Scala CLI `1.17.1` (local).

## Details

- `project.scala` directives: `using scala`, `using jvm 21`, `using options`, `using test.dep`.
- Compiler flags: `-deprecation -feature -unchecked -Wunused:all -Werror`. Verified: an unused
  import fails `scala-cli compile .`.
- Layout stays `src/main/scala` and `src/test/scala`. Scala CLI puts a file in **test scope** when
  its path has a directory named `test` (or the name ends in `.test.scala`). So
  `src/test/scala/...` is test code with no extra config.
- Commands:
  - format: `scala-cli fmt .`; check: `scala-cli fmt --check .` (reads `.scalafmt.conf`);
  - compile: `scala-cli compile .`; test: `scala-cli test .`;
  - IDE: `scala-cli setup-ide .` writes `.bsp/` for Metals.
- `scala-cli ... .` only picks `.scala`/`.sc`/`.java` files, so `raw/`, `wiki/` and `scripts/` do
  not interfere.
- `using jvm 21` makes Scala CLI fetch JDK 21 with coursier, even if the system JDK is 17.
- CI (`.github/workflows/ci.yml`): `coursier/cache-action@v6`, `VirtusLab/scala-cli-setup@v1`,
  then `scala-cli fmt --check .`, `scala-cli test .`, `python3 scripts/wiki-lint.py`.
- Versions were found with `cs complete-dep <org>:<artifact>:`.

## History

- Created on sbt 1.13.1 with sbt-scalafmt 2.6.2 (commit `bbe6ebd`). Migrated to Scala CLI on
  2026-12-02.

## Gotchas

- A source file with only a `package` clause (no class, trait or object) gave the Zinc warning
  "No class, trait or object is defined in the compilation unit" under sbt. Under `-Werror` this
  fails the build. Do not add placeholder package-only files; use `.gitkeep` for empty source
  directories.

## See Also

- [Build Tool Decision](../project/build-tool-decision.md)
- [Research Plan](../project/research-plan.md)
