# Safe Mode, Capture Checking and Related Safety Features (status 2026-12)

> Sources: first-hand compile and test runs (3.10.1, `uses[Io]`/`uses[Rng]`, replay), 2026-12-19; first-hand compile experiments (3.10.1, context escape, watchdog `ClockCtx`), 2026-12-19; lf-lang CWatchdogGenerator (master), 2026-12-19; Scala 3 Reference (main 6c04606), 2026-12-07; first-hand compile experiments (3.10.1), 2026-12-08; scala/scala3 PRs #25307, #24923, #26246, #26154, 2026; Scala 3.8 / 3.8.3 / 3.9 release posts, 2026; Odersky, Zhao, Xu, Bračevac, Pham (arXiv:2603.00991), 2026-03-01; VirtusLab blog, 2026-04-14; lampepfl/tacit README, 2026; first-hand compile experiments (3.10.1 and 3.11.0-RC1 nightly), 2026-12-07
> Raw: [Io and Rng capabilities](../../raw/scala/2026-12-19-io-and-rng-capabilities.md); [Context escape and watchdog context](../../raw/scala/2026-12-19-context-escape-and-watchdog-ctx.md); [Separation checking for messages](../../raw/scala/2026-12-08-separation-checking-messages-experiments.md); [Project-wide flags](../../raw/scala/2026-12-07-project-wide-safety-flags-experiments.md); [Safe mode reference](../../raw/scala/2026-02-24-scala3-ref-safe-mode.md); [Safe mode PRs](../../raw/scala/2026-02-25-scala3-prs-safe-mode.md); [SafeRefs source](../../raw/scala/2026-12-07-scala3-compiler-saferefs-source.md); [3.8.3 release](../../raw/scala/2026-03-31-scala-3.8.3-release-safe-mode.md); [Safer agents paper](../../raw/scala/2026-03-01-arxiv-tracking-capabilities-for-safer-agents.md); [TACIT README](../../raw/scala/2026-01-29-lampepfl-tacit-readme.md); [Talks](../../raw/scala/2026-06-29-talks-safe-scala-agents.md); [VirtusLab intro](../../raw/scala/2026-04-14-virtuslab-safe-scala-introduction.md); [caps package source](../../raw/scala/2026-12-07-scala3-caps-package-source.md); [cc syntax PRs](../../raw/scala/2026-12-07-scala3-prs-capture-checking-syntax.md); [cc how-to, polymorphism, scoped](../../raw/scala/2026-12-07-scala3-ref-cc-howto-polymorphism-scoped.md); [3.8 release](../../raw/scala/2026-01-22-scala-3.8-release-experimental-stdlib.md); [Release notes](../../raw/scala/2026-12-07-scala3-release-notes-excerpts.md); [Nulls, pure functions, erased, settings](../../raw/scala/2026-12-07-scala3-ref-nulls-purefuns-erased-settings.md); [3.9 LTS release](../../raw/scala/2026-09-03-scala-3.9-lts-release.md); [Nightly versions](../../raw/scala/2026-12-07-scala3-nightly-versions.md); [Experiments](../../raw/scala/2026-12-07-safe-mode-reactor-dsl-experiments.md); [Implementation experiments](../../raw/scala/2026-12-07-safe-dsl-implementation-experiments.md); [Core safe DSL experiments](../../raw/scala/2026-12-08-core-safe-dsl-experiments.md)

## Overview

"Safe Scala" is **safe mode**: `import language.experimental.safe` (or
`-language:experimental.safe`). It shipped in **Scala 3.8.3** (2026-03-31), so the project's
3.10.1 has it. Safe mode = capture checking + a capability-safe subset: no casts, no
`caps.unsafe`, no `@unchecked`, no reflection, tracked mutation, and access to a global object only
if it is compiled in safe mode or marked `@caps.assumeSafe`. It was built for code written by AI
agents (TACIT). It is **not** a determinism check: `scala.util.Random` and `java.time.Instant.now`
are allowed. Capture checking, separation checking and safe mode are all still experimental; no
source gives a date for stabilization.

## Safe Mode

What it forbids (reference doc, checked by experiment):

1. unchecked casts and unchecked pattern matches (`asInstanceOf` → "Cannot use asInstanceOf in safe mode");
2. `caps.unsafe` (`untrackedCaptures`, `unsafeAssumePure`, ...);
3. `@unchecked` annotations and variants;
4. runtime reflection (`Class.getDeclaredMethods` is `@rejectSafe`);
5. untracked mutation: capture checking is on, with `ccConfig.strictMutability`. A `var` in a class
   that does not extend `caps.Stateful`/`caps.Mutable` is an error, also in a top-level `object`;
6. references to global symbols that are neither compiled in safe mode nor `@assumeSafe`.

Library side:

- `@caps.assumeSafe` on a class or object: safe code may use it; the author promises that it has no
  unobservable effects. `@caps.rejectSafe("why")` hides one member. Both are `@experimental`.
- The standard library is classified in the compiler (`dotty.tools.dotc.cc.SafeRefs`), not by
  annotations. Safe: `scala`, `scala.util`, `scala.math`, `scala.collection.immutable`,
  `java.time`, `java.math`, ... `Predef` except `print`/`println`/`printf`; `UUID` except
  `randomUUID`. Not safe: `Console`, mutable collections, `java.util.concurrent`, `Thread`,
  `System`, `Future` with `ExecutionContext.global`.
- Exceptions (`throw`) and `null` are allowed. Safe mode does not turn on explicit nulls (the
  VirtusLab blog says it does; the compiler source on main does not) and does not turn on
  separation checking.

Experiment results that the docs do not state (see [Experiments](../../raw/scala/2026-12-07-safe-mode-reactor-dsl-experiments.md)):

- The check applies to **references to static symbols** only. Methods on values are not checked:
  a safe program can call `out.set(...)` on a `Port` of a plain library if it got the value from an
  `@assumeSafe` entry point. So a library needs `@assumeSafe` only on its entry points (base
  classes, companion objects, top-level functions).
- The code of an `inline` method or macro of an `@assumeSafe` class is trusted after expansion;
  the user's arguments are still checked (PR #26154 moved the check to PostTyper).
- `-experimental` spreads: a library that uses `@assumeSafe` must compile with `-experimental`, which
  marks all its definitions `@experimental`, so all its users need `-experimental` too.
  Not on the pinned nightly 20261218: capture checking (`-language:experimental.captureChecking`)
  and `@assumeSafe` compile without `-experimental` (probe 2026-12-30), so `core` has no
  `-experimental` ([status](../project/functional-capability-layer.md#implementation-status)).
- Capture checking can catch a leaked capability only if the **library signatures are compiled with
  capture checking**. A plain library whose `trait Ctx extends caps.SharedCapability` gives no
  leak error in safe user code.

Gotchas found while building the safe DSL (3.10.1; see [Implementation experiments](../../raw/scala/2026-12-07-safe-dsl-implementation-experiments.md)):

- **An `inline` parameter of a method inlined from another compilation unit is not
  capture-checked**: a leaked capability compiles. Take the body as a by-value parameter of the
  inline method; a macro can still read it through `body$proxyN`'s `symbol.tree`.
- Implicit references count as references from safe code: a given or an extension of a non-safe
  library is rejected. Forward it from an `@assumeSafe` class (lexical scope wins).
- A capability class as a type argument (`Builder[Ctx]`) means `Builder[Ctx^{any}]`; use pure
  phantom types. Curried context functions with capabilities fail ("curried dependent context
  function type ... not yet supported"); one context function with all capabilities works.
- `caps.Pure` as a base class: subclasses cannot have capability fields (no shared mutable object).
- The quotes printer (`TypeRepr.show`, `Tree.show`) throws `MatchError` on capturing types.
- A non-final class's `this` captures `any` under cc: passing `this` to a pure parameter fails.
  `extends caps.Pure` fixes it (`reactors.Reactor`); internal mutable buffers need
  `@caps.unsafe.untrackedCaptures`. A case class/enum case with a `A => B` field captures it:
  use `A -> B` fields and pure (`?->`) body parameters
  ([E20](../../raw/scala/2026-12-07-project-wide-safety-flags-experiments.md)).
- cc can be turned on per file (`import language.experimental.captureChecking`): `core` checks
  only its DSL files; the engine implements the capability trait without cc.
- A by-value argument forwarded from one inline method to another is a proxy of a proxy; macros
  that read `$proxy` trees should get the argument from the first inline method.

Making an existing library usable from safe code (3.10.1; [E26–E31](../../raw/scala/2026-12-08-core-safe-dsl-experiments.md)):

- **Top-level definitions cannot be `@assumeSafe`**. Put them in a file with
  `import language.experimental.safe`: safe code may call definitions compiled in safe mode.
- **Companions need their own annotation**: a case class's synthetic `apply`, enum cases
  (`FaultKind.Crashed`) and the synthetic companion of a class with default constructor arguments
  are rejected until an explicit `@caps.assumeSafe object X` exists.
- **`Array` is mutable**: `main(args: Array[String])` cannot pass `args` to a pure `Array`
  parameter (`args.rd` cannot flow). Pass `args.toList`.
- **`Vector` quirk**: in safe mode, `Vector[T]` as an explicit type argument gets a refinement
  `{val prefix1: Array[Object^]^}`; a field then "needs an explicit type", and a lambda over a
  `Vector` result in a for-comprehension fails. Explicit field types fix the fields; avoid the
  lambda (`*>`). `List` is not affected.
- A type parameter of a trait is a member: `this.In` names the type parameter `In`, not an inherited
  type alias `In`. Expand the alias instead.
- `@caps.assumeSafe` on a class with `var`s is accepted: the annotation is the author's promise.

## Capture Checking: Syntax Changes Since the First Wiki Notes

- `cap` is now `any`; `fresh` (only in function results) is new (PR #24923, 2026-01).
- Reach capabilities `x*` were removed in 3.10.0 (PR #26246). `caps.use` / `@use` are gone.
  Capture polymorphism uses capture-set parameters `X^` (`class Source[X^]`).
- Classifiers: `SharedCapability`, `ExclusiveCapability`, `Control`; `Stateful`, `Unscoped`,
  `Mutable` (= both) are `@experimental`; `update def` marks a mutating method; `.rd` is the
  read-only view. `.only`/`.except` work on classifiers; "update classes" in 3.10.2-RC1.
- The standard library is partly compiled with capture checking since 3.8.0.
- Separation checking: `import language.experimental.separationChecking` (implies cc). `consume`
  parameters move a capability; a second use is "Illegal access ... no longer available".
- In practice (3.10.1, [E43-E46](../../raw/scala/2026-12-08-separation-checking-messages-experiments.md)):
  an `Array` in a type argument of a field gets `^{any.rd}` (explicit field types needed); a pure
  closure that calls a read method on such a value captures `any.rd` and is no longer pure; a
  given for the pure type does not match `Copy[Array[Int]^{any.rd}]` (use `Copy[? <: T]`); a file
  with separation checking rejects every `var` in a class that is not `Stateful`/`Mutable`.

## Unchecked library signatures leak capabilities (E53-E54)

- A parameter of a library that is not capture-checked (any Java method, much of
  `scala.concurrent`) accepts a closure that captures any capability: `ex.execute(() =>
  out.set(1))` compiles under cc although `out.set` needs a local capability. Assignment to a
  global `var`, a `caps.Mutable` field or an action payload of capturing type is rejected ("cannot
  flow into capture set {any} ... not visible from any in variable c").
- Safe mode does not catch it when the `Executor` is a value (constructor parameter): it checks
  references to static symbols only. `Future.apply` (a static reference) is rejected.
- The classifier does not matter: `ExclusiveCapability` behaves like `SharedCapability` here.
- So a library that hands out a capability must close the known hand-off APIs itself (this project:
  `BodyCheck` rejects executors, futures, timers, with overrides via `allOverriddenSymbols`).
- A macro error comes before capture checking: when both apply, only the macro error is shown.

## Checked exceptions (`CanThrow`) with safe mode (E48)

- Works in safe mode: `throw` of a checked exception (an `Exception` that is not a
  `RuntimeException`) needs `CanThrow[E]`: "The capability to throw exception E is missing".
- Not tracked: `RuntimeException`s (`IllegalStateException`, `1 / 0`). Safe mode leaves all
  exceptions to run-time containment (`Try`), see the safe-mode reference.
- Not closed by safe mode: `import scala.unsafeExceptions.canThrowAny` compiles in safe code, and a
  file without the `saferExceptions` import is not checked. A library must close both itself.
- A library gives `CanThrow[X]` to a callback with `import scala.unsafeExceptions.canThrowAny`
  (contravariant: `CanThrow[Exception]` serves every `X`). Passing `compiletime.erasedValue` fails
  ("implicit argument to an erased parameter fails to be a pure expression"); a `ClassTag`
  extractor in `catch` does not synthesize `CanThrow`.

## Capability declarations and I/O checks (E60–E62)

- `@implicitNotFound("...")` on a `using` parameter works in Scala 3 (error E172 with the custom
  text). It gives one operation its own message without changing the type's message.
- A phantom capability key in a contravariant effect set (`Ctx[E | Io]` is a `Ctx[Io]`) avoids a
  second context parameter, so no curried context function with capabilities is needed.
- Safe mode rejects even a reference to a `java.io` exception: "Cannot refer to class IOException
  in package java.io from safe code ...". Safe bodies declare their own checked exceptions.
- In a macro, `Symbol.fullName` of a module member has a `$` (`scala.Predef$.println`,
  `java.nio.file.Files$.readString`); packages and objects come as separate `Ref`s.

### Make a library usable from safe code

([raw](../../raw/scala/2026-12-30-user-code-in-safe-mode.md))

1. Tag each public object with `@caps.assumeSafe`; for a case class or an enum, write the companion
   explicitly and tag it.
2. Do this in a capture-checked file. Other experimental imports mark the definitions
   `@experimental` for all users.
3. If the implementation cannot be capture-checked, put it in a trait, and let a tagged object in a
   small capture-checked file extend the trait.
4. Test with one user file per task against only the published classpath. Tests inside the project
   did not show the gap, because their drivers are not in safe mode.

## Related Features (stable or experimental)

| Feature | Flag / import | Status 2026-12 | Use for invariants |
|---------|---------------|----------------|--------------------|
| Multiversal equality | `-language:strictEquality`, `derives CanEqual` | stable | no `Duration == Int`, no `Tag == Option[Tag]`; on for hand-written main code (`Common.strict`) |
| Value-discard lint | `-Wvalue-discard` | stable | a discarded pure value (`Effects`) |
| Non-unit statement lint | `-Wnonunit-statement` | stable | a discarded value in the middle of a block |
| Safe initialization | `-Wsafe-init` | experimental check, stable flag | read of a `val` before it is initialized |
| Explicit nulls | `-Yexplicit-nulls` | experimental | `T` excludes `null`; on for hand-written main code since 2026-12-30 (10 errors: one `null` field, regex groups) |
| Safer exceptions | `language.experimental.saferExceptions` (`CanThrow`) | experimental | checked exceptions as capabilities; used here (`.throws[X]`, E48) |
| Erased definitions | `language.experimental.erasedDefinitions`, `compiletime.Erased` | experimental | zero-cost evidence parameters |
| `into` | modifier | stable since 3.9.0 | allowed implicit conversions at a parameter |
| Pure functions outside cc | `language.experimental.pureFunctions` | experimental | `A -> B` syntax |
| Modularity | `language.experimental.modularity` (`tracked`) | experimental | precise types for constructor params |

## Versions

- Releases: 3.9.0 LTS (2026-09-03), 3.10.1 (2026-11-11, used here), 3.10.2-RC2 (2026-11-28).
- Nightly 2026-12-07: `3.11.0-RC1-bin-20261207-def595b-NIGHTLY`, only in
  `https://repo.scala-lang.org/artifactory/maven-nightlies`. scala-cli: `-S 3.nightly`. Mill:
  `scalaVersion` + `repositories` (not tested here).

## See Also

- [Capture-Checking Compiler Issues and Upstream Status](capture-checking-compiler-issues.md)
- [Scala 3 Features for a Reactor DSL](scala3-features-for-reactor-dsl.md)
- [Safe Scala for scala-reactors](../project/safe-scala-for-reactors.md)
- [Ports as Capabilities](ports-as-capabilities.md): capture sets as declared effect sets; `Mutable` class gotchas (E80–E95)
- [Separation Checking in the Engine](engine-separation-checking.md): `caps.Mutable` engine classes, read-only views for other threads, escape hatches (E70–E79)
- [Scala Project Setup](project-setup.md)
