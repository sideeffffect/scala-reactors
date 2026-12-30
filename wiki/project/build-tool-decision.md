# Build Tool Decision

> Sources: Project owner, 2026-12-02; first-hand migrations (sbt → Scala CLI → Mill), 2026-12-02
> Raw: none (owner decision)

## Overview

Decision record: ADR [0001 Use Mill as the build tool](../../docs/adr/0001-use-mill.md).

Decision (project owner, 2026-12-02): the build tool was **Scala CLI**, with **Mill** as the next
step when Scala CLI is not enough. Later the same day the owner chose to **switch to Mill now**,
because the implementation needs five modules. The build is now Mill 1.4.0 (`build.mill`).
Do not go back to sbt or Scala CLI.

## Details (Scala CLI phase, historical)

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

## Current state (Mill)

- Modules at that time: `core`, `lfsyntax`, `lf`, `cli`, `examples`; now split by library family (see [Project Setup](../scala/project-setup.md)).
- `project.scala` and `src/` were removed in the switch.

## Rejected

- sbt: the project started on sbt 1.13.1 (commit `bbe6ebd`). The owner chose a smaller tool.
- Scala CLI: one module only; replaced by Mill when the second module came (commit `b35ad1b`).

## See Also

- [Publishing to Maven Central](publishing.md)
- [Scala Project Setup](../scala/project-setup.md)
- [Scala 3 Reactor Runtime: Design Options](scala-design-options.md)
- [Research Plan](research-plan.md)
