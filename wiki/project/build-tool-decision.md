# Build Tool Decision

> Sources: Project owner, 2026-12-02; first-hand migration from sbt, 2026-12-02
> Raw: none (owner decision)

## Overview

Decision (project owner, 2026-12-02): the build tool is **Scala CLI**. If Scala CLI is not enough,
or it becomes clear that it will not be enough, switch to **Mill**. Do not go back to sbt.

## Details

- Scala CLI config is one file, `project.scala`, with `//> using` directives (Scala version, JVM,
  compiler options, test dependencies). See [project setup](../scala/project-setup.md).
- Scala CLI builds **one module** (main + test scope). It has no subprojects and no custom tasks.
- Triggers to switch to Mill (any one is enough):
  - a second module. The [design options](scala-design-options.md) plan three modules: core,
    effect (cats-effect) and a checker module compiled with `-experimental`. `-experimental`
    makes all definitions experimental and spreads to dependents, so it needs its own module;
  - a need for custom build tasks (code generation, benchmarks harness setup, ...);
  - publishing several artifacts.
- Mill is installed locally (`~/.local/bin/mill`). Mill keeps sources in `<module>/src/` by
  default; set the source paths or move the files at migration time.

## Rejected

- sbt: the project started on sbt 1.13.1 (commit `bbe6ebd`). The owner chose a smaller tool.

## See Also

- [Scala Project Setup](../scala/project-setup.md)
- [Scala 3 Reactor Runtime: Design Options](scala-design-options.md)
- [Research Plan](research-plan.md)
