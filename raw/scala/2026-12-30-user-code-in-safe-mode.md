# Can users write their whole program in safe mode?

> Source: first-hand probes on scala-reactors, PR 8 branch at `7309965`; compiler `3.11.0-RC1-bin-20261230-043d705-NIGHTLY`
> Collected: 2026-12-30
> Published: 2026-12-30

## Method

One small user file per task (`import language.experimental.safe`, `import reactors.*`), compiled
with `dotty.tools.dotc.Main` against only the runtime classpath of `runtime-zio` or `runtime-typelevel`.

## Before

Compiled: reactors with the builder, `DynamicBank`, `Strategy`, `Host`, `Codec`, `Source.callback`, `Tag`,
use of a given `RunResult`.

Rejected ("Cannot refer to ... from safe code since it is neither compiled in safe mode nor tagged with
@assumedSafe"): `RunConfig(..)`, `BodyTime.Real`, `Assembly.of`, `Runtime.run` and `Runtime.start` (both
families), `LfMain.run`. Also `cats.effect.IOApp`, which is not ours.

## Findings

- The check looks at references to members of objects. Members of a class or trait instance pass: an
  object that inherits a method from an untagged trait is callable when the object is tagged.
- `@caps.assumeSafe` on a case class or enum does not cover its companion: tag an explicit companion.
- `@caps.assumeSafe` needs experimental mode in its file. `import language.experimental.erasedDefinitions`
  gives that, but marks all top-level definitions `@experimental`, so a user without
  experimental mode cannot call them ("Added by top level import"). `pureFunctions` and
  `saferExceptions` also gave a library that such a user could not use. A file with
  `captureChecking` does not have this effect.
- `runtime-typelevel/Runtime.scala` with capture checking: type errors (`Program` is `Mutable` and
  leaks through `IO(...)`), so it stays unchecked.

## After

All tasks compile on both families, and a program with its `@main` in safe mode runs. A user file
without any experimental flag still compiles against `runtime-typelevel`. `IOApp` stays rejected.
