# Scala Project Setup

> Sources: First-hand setup of this repository, 2026-12-03; switch to the Scala nightly, 2026-12-19
> Raw: [Nightly compiler probes](../../raw/scala/2026-12-19-nightly-compiler-probes.md); [Port of core to the nightly](../../raw/scala/2026-12-19-nightly-port-of-core.md)

## Overview

The build uses **Mill 1.4.0** (see [build tool decision](../project/build-tool-decision.md)).
All config is in `build.mill`; the launcher script `./mill` is committed. Versions: Scala
`3.11.0-RC1-bin-20261230-043d705-NIGHTLY` (pinned nightly, see below; `3.10.1`
before), JVM `21`, zio-blocks `0.0.58+20-8bbf3635-SNAPSHOT` (snapshots repository, see [ZIO Blocks](zio-blocks.md)), cats-effect `3.7.1`, fs2 `3.16.0`, cats-parse `1.1.0`, munit `1.3.6`, cucumber-scala `9.3.0`, scala-allium `0.2.0`,
munit-scalacheck `1.3.1`, scalafmt `3.11.5`.

## Modules

Since 2026-12-06 the tests are Gherkin scenarios (see [Allium Features](../project/allium-features.md)).
The `*.test` modules of `core`, `lfsyntax` and `examples-common` hold only helpers (test programs,
generators, loaders) for the step definitions; the other modules have no test module.

| Module | Depends on | Content |
|---|---|---|
| `core` | none (test: library, scala3-compiler, `COMPILE_CLASSPATH`; helpers `RandomNetworks`, `Fixtures`, `*Programs`) | the functional DSL and typed builder, assembly, effect-free engine ([Runtime Implementation](../project/runtime-implementation.md)) |
| `library` | core | reactors of the library on the typed builder (`reactors.DynamicBank`; capture-checked, separation-checked, safe); a separate module because of compiler issue P3-F13 (again since 2026-12-30; examples-common test also depends on it) |
| `runtime-typelevel` | core, cats-effect, fs2 | engine driver on `IO`, `Running`, `LfMain` |
| `runtime-zio` | core, zio-blocks-next scope/streams; `-experimental` | blocking engine driver, one thread per enclave ([ZIO Blocks](zio-blocks.md)) |
| `lfsyntax` | none (test helpers: `AstGen`, `ParserUnderTest`, vendored corpus) | LF AST, formatter, `LfParser` trait, keywords |
| `lfparser-typelevel` | lfsyntax, cats-parse | cats-parse `LfParser` (`reactors.lf.typelevel.Parser`) |
| `lfparser-zio` | lfsyntax | hand-written `LfParser` (`reactors.lf.zio.Parser`) |
| `lf` | core, lfsyntax | validator, elaborator, generators, diagrams ([LF Tools](../project/lf-tools.md)) |
| `lfs-common` | lf | `lfs` commands: `reactors.cli.Lfs(name, parser, runtime)` |
| `lfs-typelevel` | lfs-common, lfparser-typelevel | tool, `mainClass = reactors.cli.typelevel.Main` |
| `lfs-zio` | lfs-common, lfparser-zio | tool, `mainClass = reactors.cli.zio.Main` |
| `examples-common` | none; `lfSources` = `lf/` (test helpers: `Examples`, `Canon`, `ResilientDsl`; test dep: lf) | LF example and conformance programs |
| `examples-typelevel` | runtime-typelevel; generated sources from `lfs-typelevel` | the examples on cats-effect |
| `examples-zio` | runtime-zio; generated sources from `lfs-zio`; `-experimental` | the examples on zio-blocks |
| `features` | `-experimental`; test only: core.test, lfsyntax.test, lf, lfs-common, examples-common.test; cucumber-scala, allium-gate/-gherkin/-scalacheck | family-free step traits, `FeatureRunner`, `CoverageGateSuite` |
| `literature-zio` | runtime-zio; `-experimental` | 13 hand-written examples from the literature, with READMEs and tests ([Literature Examples](../project/literature-examples.md)) |
| `features-typelevel` | test only: features.test, examples-typelevel, lfs-typelevel; cats-effect-testkit; `-experimental` (034 steps) | `Family` object, `Glue extends AllSteps`, runs every scenario on cats-effect |
| `features-zio` | test only: features.test, examples-zio, lfs-zio; `-experimental` | the same on zio-blocks |
| `crosscheck` | test only: features-typelevel.test, features-zio.test; `-experimental` | runs the `@cross` scenarios of feature 028 (a federation with federates on both runtimes) |
| `bench` | runtime-typelevel, runtime-zio; `JmhModule` (JMH 1.37, `mill-contrib-jmh` in the build header); `-experimental` | JMH benchmarks of both runtimes: `./mill bench.runJmh` ([Runtime Implementation](../project/runtime-implementation.md)) |

The research module `capports` (ports as capabilities) was deleted in phase 3 of the
[capability redesign](../project/capability-redesign.md), 2026-12-19: `reactors.cap` replaced it
(its probes stay in git history).

Rule (2026-12-03, owner): a module depends on one library family (Typelevel: cats-effect, fs2,
cats-parse; ZIO: zio-blocks) or on none. Only `crosscheck` and `bench` use both. Shared code goes into
`*-common` (or the family-free `core`, `lfsyntax`, `lf`) modules; `lfs-typelevel` and `lfs-zio`
are one `trait LfsModule` in `build.mill`, `examples-typelevel` and `examples-zio` one
`trait ExamplesModule`.

Shared settings are in traits: `Common` (Scala version, flags, `ScalafmtModule`, `moduleDir`),
`CommonTests` (munit, munit-scalacheck), `FeaturesModule` (a family's feature runner). Flags: tpolecat's, through `TpolecatModule` in `tpolecat.mill`, plus `-Wsafe-init`; CI mode (default) has `-Werror`. See [Tpolecat Scalac Options](tpolecat-scalac-options.md).

## Scala nightly

Owner decision (2026-12-19, [Capability Redesign](../project/capability-redesign.md); kept on
2026-12-29, [Functional DSL with a Capability Layer](../project/functional-capability-layer.md)):
the build uses one pinned nightly compiler, never a dynamic "latest".

- `build.mill`: `Versions.scala = "3.11.0-RC1-bin-20261230-043d705-NIGHTLY"` (2026-12-19 to 2026-12-30: `20261218-8c93bd5`);
  `Common.repositories` adds `https://repo.scala-lang.org/artifactory/maven-nightlies/`.
- Find the newest: `curl -s https://repo.scala-lang.org/artifactory/maven-nightlies/org/scala-lang/scala3-compiler_3/maven-metadata.xml`
  (`<latest>`).
- Bump of 2026-12-30: `043d705` has [#27883](https://github.com/scala/scala3/pull/27883) (safe-mode race S9-1 in the [register](capture-checking-compiler-issues.md)). No source change was necessary. CI lost its `./mill -j 1 __.compile` steps. To see if a nightly has a commit: `gh api repos/scala/scala3/compare/<commit>...<nightly sha> --jq .status` gives `ahead`.
- Bump on purpose: change `Versions.scala`, then `./mill clean && ./mill -k __.compile` (Zinc
  does not recompile inline-macro call sites), fix, `./mill __.test`. Write one raw file per bump
  with the new errors and fixes (as [the first port](../../raw/scala/2026-12-19-nightly-port-of-core.md)),
  and update [Scala Implementation Gotchas](implementation-gotchas.md) and
  [Separation Checking in the Engine](engine-separation-checking.md).
- Mill shows 10 errors per module. To see all of `core`, run the compiler with coursier
  ([P1](../../raw/scala/2026-12-19-nightly-port-of-core.md)); about 14 s.
- The nightly reference: https://nightly.scala-lang.org/docs/reference/experimental/capture-checking/

## Commands

- format: `./mill __.reformat`; check: `./mill __.checkFormat`;
- test all: `./mill __.test`; the scenarios of one family: `./mill features-typelevel.test`;
- one feature: `./mill features-typelevel.test.testOnly reactors.features.typelevel.TypelevelFeaturesSuite -- '*005*'`;
- several tasks in one command: `./mill a.test + b.test` (without `+`, Mill passes `b.test` to
  `a.test` as an argument and runs nothing else);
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
- After a change to a **macro implementation only** (for example the body of `BodyCheck`), Zinc
  does not recompile the call sites of the inline method: tests run on stale classes and fail or
  pass for the wrong reason. Run `./mill clean` before the tests
  ([E51](../../raw/scala/2026-12-08-throws-builder-experiments.md)). A small two-module build does
  not reproduce it ([recheck 2026-12-30](../../raw/scala/2026-12-30-nightly-recheck-and-missed-features.md)).
- After a merge that touches `build.mill`, compare the compiler flags with both parents
  (`./mill show core.scalacOptions`). A merge dropped `strictEquality` without a conflict or an error:
  a lost check never fails the build.

## History

- Created on sbt 1.13.1 (commit `bbe6ebd`), migrated to Scala CLI, then to Mill on 2026-12-02
  (commit `b35ad1b`).

## Gotchas

- A source file with only a `package` clause gave the Zinc warning "No class, trait or object is
  defined in the compilation unit" under sbt. Under `-Werror` this fails the build. Do not add
  placeholder package-only files.
- `CLAUDE.md` is a symlink to `AGENTS.md`; edit only `AGENTS.md`. Commit 5b4aebc (2026-12-03) turned it
  into a copy, and the copies drifted. GNU `sed -i` does this to a symlink (use `--follow-symlinks`, or
  skip `CLAUDE.md`). Check: `git ls-files -s CLAUDE.md` shows mode `120000`.

## See Also

- [Build Tool Decision](../project/build-tool-decision.md)
- [Scala Implementation Gotchas](implementation-gotchas.md)
- [Research Plan](../project/research-plan.md)
