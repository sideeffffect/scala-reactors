# Tpolecat Scalac Options in Mill

> Sources: typelevel/scalac-options v0.1.11 and typelevel/sbt-tpolecat (main) source, read 2026-12-29; first-hand port, 2026-12-29
> Raw: none (first-hand experience; the sources are code on GitHub)

## Overview

The build uses the scalac options of [sbt-tpolecat](https://github.com/typelevel/sbt-tpolecat).
No Mill plugin exists, so `tpolecat.mill` ports the plugin on top of
[scalac-options](https://github.com/typelevel/scalac-options) (`org.typelevel::scalac-options:0.1.11`,
a meta-build dependency in the `//| mvnDeps:` header of `build.mill`). `Common` extends
`TpolecatModule`. All modules and their tests get the options.

## How it works

- `tpolecat.mill` is a second root `.mill` file with `package build`. Mill 1.4 compiles it with
  `build.mill`; no `mill-build/` folder is needed.
- `TpolecatMode` (`Verbose`, `Dev`, `Ci`, `Release`) is a `Task.Input` from env vars, strongest
  first: `MILL_TPOLECAT_RELEASE`, `MILL_TPOLECAT_CI`, `MILL_TPOLECAT_DEV`,
  `MILL_TPOLECAT_VERBOSE`. Default: `Ci`. These are sbt-tpolecat's `SBT_TPOLECAT_*` names.
- Option sets are plain `def`s, not tasks: a `ScalacOption` holds a function
  (`isSupported`), so upickle cannot cache it.
  - Dev: `ScalacOptions.default`. Verbose: Dev + `verboseOptions` (`-explain`).
  - Ci: Dev + `fatalWarningOptions` (`-Werror`). Release: Ci + `optimizerMethodLocal` (Scala 2 only).
- `scalacOptions`: `super` options minus `tpolecatExcludeOptions`, then the mode's options that
  `ScalacOptions.optionsForVersion` keeps for the Scala version. Removal and append keep an
  option's argument tokens together (`-encoding utf8`), as sbt-tpolecat does.
- `consoleScalacOptions` drops `ScalacOptions.defaultConsoleExclude` (unused, dead code, fatal).
- Project extra: `Common` adds `ScalacOptions.warnSafeInit` to Dev (so to every mode).

For Scala 3.10.1, Ci mode gives: `-encoding utf8 -deprecation -feature -unchecked
-language:experimental.macros -language:implicitConversions -Xkind-projector -Ycheck-all-patmat
-Wvalue-discard -Wnonunit-statement -Wunused:{implicits,explicits,imports,locals,params,patvars,privates}
-Wsafe-init -Werror`. Check with `./mill show core.scalacOptions`.

## Skill: see all warnings at once

Under `-Werror`, the first failing module stops its dependents. To list every warning of the
build in one run:

```sh
MILL_TPOLECAT_DEV=1 ./mill -k __.compile
```

## The new lints and their fixes

The port found about 100 warnings after the functional DSL
([PR #10](https://github.com/sideeffffect/scala-reactors/pull/10)). Before that PR it was about
1,100: DSL statements (`reaction(...)`, connections, generated `paramNamed`) returned values.
No `-Wconf` was needed after the PR. Idioms, from the Scala 3 `Linter` and `Typer` source:

- Both `-Wnonunit-statement` and `-Wvalue-discard` exempt a call whose result is the receiver's
  `this.type` (`buf += x`, `m -= k`). So prefer `m -= k` to `m.remove(k)`.
  The exemption needs the receiver to be a symbol: `f(x).filterInPlace(p)` still warns.
- An ascription `expr: Unit` exempts `-Wvalue-discard`
  (`if c then counter.incrementAndGet(): Unit`, `Files.writeString(p, s): Unit` at the end of a
  `Unit` method).
- A statement whose value is not needed: `val _ = expr` (tests that run for a throw:
  `val _ = Assembly.of(main)`).
- A generic wrapper infers its type from the last statement: `locked { w => ...; w += i }`
  is `locked[BitSet]`, and the `Unit` method discards it. Write `locked[Unit] { ... }`.
  `synchronized[Unit] { ... }` did not remove the warning (observed); ascribe the last
  expression instead.
- A helper `def err(...) = b += d` returns the builder; give it `: Unit`.
- Java method calls are exempt from `-Wnonunit-statement`, but not from `-Wvalue-discard`.

## See Also

- [Scala Project Setup](project-setup.md)
- [Scala Implementation Gotchas](implementation-gotchas.md)
- [Functional DSL and Model](../project/functional-dsl-proposal.md)
