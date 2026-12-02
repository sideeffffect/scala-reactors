# Scala Project Setup

> Sources: First-hand setup of this repository, 2026-12-02
> Raw: none (first-hand experience)

## Overview

How the sbt project was created. Versions at creation: Scala `3.10.1`, sbt `1.13.1`,
munit `1.3.6`, sbt-scalafmt `2.6.2`, scalafmt `3.11.5`, JDK 21.

## Details

- Compiler flags: `-deprecation -feature -unchecked -Wunused:all -Werror`.
- CI (`.github/workflows/ci.yml`): `sbt scalafmtCheckAll scalafmtSbtCheck test`, then
  `python3 scripts/wiki-lint.py`.
- Versions were found with `cs complete-dep <org>:<artifact>:`.

## Gotchas

- A source file with only a `package` clause (no class, trait or object) gives the Zinc warning
  "No class, trait or object is defined in the compilation unit". Under `-Werror` this fails the
  build. Do not add placeholder package-only files; use `.gitkeep` for empty source directories.

## See Also

- [Research Plan](../project/research-plan.md)
