# Scala Project Setup

> Sources: First-hand setup of this repository, 2026-12-03
> Raw: none (first-hand experience)

## Overview

The build uses **Mill 1.4.0** (see [build tool decision](../project/build-tool-decision.md)).
All config is in `build.mill`; the launcher script `./mill` is committed. Versions: Scala
`3.10.1`, JVM `21`, zio-blocks `0.0.57`, cats-effect `3.7.1`, fs2 `3.16.0`, cats-parse `1.1.0`, munit `1.3.6`, cucumber-scala `9.3.0`, scala-allium `0.1.0`,
munit-cats-effect `2.2.1`, munit-scalacheck `1.3.1`, scalacheck-effect-munit `2.1.0`, scalafmt `3.11.5`.

## Modules

| Module | Depends on | Content |
|---|---|---|
| `core` | none | Reactor DSL, assembly, effect-free engine ([Runtime Implementation](../project/runtime-implementation.md)) |
| `runtime-typelevel` | core, cats-effect, fs2 (test: + core.test) | engine driver on `IO`, `Running`, `LfMain` |
| `runtime-zio` | core, zio-blocks-next async/scope/streams; `-experimental` (test: + core.test) | engine driver on `Async` ([ZIO Blocks](zio-blocks.md)) |
| `lfsyntax` | none | LF AST, formatter, `LfParser` trait, keywords; abstract test suites |
| `lfparser-typelevel` | lfsyntax, cats-parse (test: + lfsyntax.test) | cats-parse `LfParser` (`reactors.lf.typelevel.Parser`) |
| `lfparser-zio` | lfsyntax (test: + lfsyntax.test) | hand-written `LfParser` (`reactors.lf.zio.Parser`) |
| `lf` | core, lfsyntax (test: + core.test) | validator, elaborator, generators, diagrams; abstract test suites ([LF Tools](../project/lf-tools.md)) |
| `lfs-common` | lf | `lfs` commands: `reactors.cli.Lfs(name, parser, runtime)`; abstract `CliContract` |
| `lfs-typelevel` | lfs-common, lfparser-typelevel (test: + lfs-common.test, lf.test) | tool, `mainClass = reactors.cli.typelevel.Main` |
| `lfs-zio` | lfs-common, lfparser-zio (test: + lfs-common.test, lf.test) | tool, `mainClass = reactors.cli.zio.Main` |
| `examples-common` | none; `lfSources` = `lf/` (test: + lf) | LF example and conformance programs; abstract `ExamplesContract` |
| `examples-typelevel` | runtime-typelevel; generated sources from `lfs-typelevel` (test: + examples-common.test, lfs-typelevel) | the examples on cats-effect |
| `examples-zio` | runtime-zio; generated sources from `lfs-zio`; `-experimental` (test: + examples-common.test, lfs-zio) | the examples on zio-blocks |
| `crosscheck` | test only: examples-typelevel, examples-common.test, runtime-zio, lfs-typelevel, lfs-zio, lfsyntax.test | both runtimes and both parsers against each other |
| `features` | test only: core.test, lfsyntax.test, lf.test, lfs-common, examples-common.test; cucumber-scala, allium-gate/-gherkin/-scalacheck | family-free step traits, `FeatureRunner`, Allium `CoverageGateSuite` ([Allium Features](../project/allium-features.md)) |
| `features-typelevel` | test only: features.test, examples-typelevel, lfs-typelevel | Gherkin scenarios on cats-effect (`Glue extends AllSteps`) |
| `features-zio` | test only: features.test, examples-zio, lfs-zio; `-experimental` | Gherkin scenarios on zio-blocks |

Rule (2026-12-03, owner): a module depends on one library family (Typelevel: cats-effect, fs2,
cats-parse; ZIO: zio-blocks) or on none. Only `crosscheck` uses both. Shared code goes into
`*-common` (or the family-free `core`, `lfsyntax`, `lf`) modules; `lfs-typelevel` and `lfs-zio`
are one `trait LfsModule` in `build.mill`, `examples-typelevel` and `examples-zio` one
`trait ExamplesModule`.

Shared settings are in traits: `Common` (Scala version, flags, `ScalafmtModule`, `moduleDir`),
`CommonTests` (munit, munit-scalacheck) and `TypelevelTests` (+ munit-cats-effect, cats-effect
testkit, scalacheck-effect). Flags: `-deprecation -feature -unchecked -Wunused:all -Werror`.

## Commands

- format: `./mill __.reformat`; check: `./mill __.checkFormat`;
- test all: `./mill __.test`; one module: `./mill core.test`;
- one suite: `./mill runtime-typelevel.test.testOnly reactors.RuntimeSuite`;
- CLI binary: `./mill lfs-typelevel.launcher`, then `out/lfs-typelevel/launcher.dest/run <command>`
  (same for `lfs-zio`);
- CI (`.github/workflows/ci.yml`): `actions/setup-java@v4` (Temurin 21),
  `coursier/cache-action@v6`, `./mill __.checkFormat`, `./mill __.test`, wiki lint.

## Mill skills and gotchas

- `build.mill` starts with `//| mill-version: 1.4.0`. Dependencies: `def mvnDeps =
  Seq(mvn"org::name:ver")` (Mill 1.x names; not `ivyDeps`/`ivy"..."`).
- Sources are in `modules/<module>/src/` (`Common.moduleDir` override), tests in `<module>/test/src/`, resources in
  `<module>/test/resources/`.
- Tests run in a **sandbox working directory**, not the repository root. Pass paths in with
  `def forkEnv = Map("REPO_ROOT" -> mill.api.BuildCtx.workspaceRoot.toString)`. Test resources
  are found through `MILL_TEST_RESOURCE_DIR`.
- Mill has no `-q` flag. Filter `settings.xml` noise with `grep -v`.
- `./mill __.reformat` formats all modules, including files another agent works on. Use
  `./mill <module>.reformat` when several agents share a checkout.
- Run a module's `main` inside another module's task (code generation at build time):
  `lfs.runner().run(args = Seq(...))` in a `Task`; it forks a JVM with `lfs`'s run classpath.
  Put the output in `Task.dest` and return `super.generatedSources() :+ PathRef(Task.dest)`.
  An LF source folder of another module is a `Task.Source(moduleDir / "lf")` there.
  `checkFormat` does not check generated sources.
- After scalafmt reformats a file, re-read it before a text replacement; old snippets no longer
  match.

## History

- Created on sbt 1.13.1 (commit `bbe6ebd`), migrated to Scala CLI, then to Mill on 2026-12-02
  (commit `b35ad1b`).

## Gotchas

- A source file with only a `package` clause gave the Zinc warning "No class, trait or object is
  defined in the compilation unit" under sbt. Under `-Werror` this fails the build. Do not add
  placeholder package-only files.

## See Also

- [Build Tool Decision](../project/build-tool-decision.md)
- [Scala Implementation Gotchas](implementation-gotchas.md)
- [Research Plan](../project/research-plan.md)
