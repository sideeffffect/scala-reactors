# `uses[Io]` and `uses[Rng]` capabilities, replay of pure reactions: experiments

> Source: first-hand compile and test runs on scala-reactors (Scala 3.10.1, Mill 1.4.0) and a
> scala-cli prototype, session log
> Collected: 2026-12-19
> Published: 2026-12-19

## E60. `uses[C]` next to `uses(s: SourceRef*)`, and `@implicitNotFound` on a using parameter

scala-cli prototype (3.10.1, `-experimental -Werror`):

```scala
final class B[E](...):
  def uses(s: String*): B[E] = ...
  def uses[C <: Capability](using k: Capability.Of[C]): B[E | C] = ...
  def apply(body: Ctx[E] ?=> Unit): Unit = ...
b.uses[Io] { Io.println("hi") }            // compiles: the block goes to apply
b.uses("a").uses[Io].uses[Rng] { ... }      // compiles
```

- The overload with a type parameter and only a using clause does not clash with the varargs
  overload; `b.uses[Io] { ... }` passes the block to the result's `apply`.
- `def println(s: String)(using @implicitNotFound("...") c: Ctx[Io])` works in Scala 3: the
  missing given reports the custom text (error E172). The annotation goes on the parameter, so
  `Ctx` keeps its generic "No given instance of type reactors.Ctx[...]" for port writes.
- A `trait Of[C] { def kind: Kind }` written as `trait Of[C]: def kind: Kind` on one line does
  not parse as a member ("value kind is not a member of Capability.Of[C]").

## E61. Capability keys in the effect set instead of a second context parameter

`uses[C]` returns `ReactionBuilder[E | C, K, X]`; `Io`/`Rng` are sealed phantom traits; their
companion objects take `(using Ctx[Io])` / `(using Ctx[Rng])`. `Ctx[-E]` is contravariant, so the
body's `Ctx[E | Io]` serves. The body type stays `CtxOf[K, E] ?-> CanThrow[X] ?-> Unit`: no third
context parameter (curried context functions with capabilities are a known limit, E49/E50 needed
the `BodyCheck.applied` fix for two). `dynamicEffects` gives `E | EffectRef`, which does not
include `Io`: a dynamic effect list does not grant a capability.

Engine side: `ReactionContext` got `random: SplitMix` and `io: IoDriver` with throwing defaults
(the watchdog `HandlerCtx` is unchanged); `LiveContext` forwards; the engine `Ctx` checks
`Reaction.usesRng`/`usesIo` and throws `ReactorError("... uses Rng, which it does not declare
(uses[Rng])")` / `"... does I/O, which it does not declare (uses[Io])"` for code that reaches them
through a cast.

## E62. `BodyCheck` for direct I/O: names, prefixes, duplicates, safe mode

- `Symbol.fullName` of a member of a module class has a `$`: `scala.Predef$.println`,
  `java.nio.file.Files$.readString` (static Java members also live in a synthetic module class).
  The owner of `println` is `scala.Predef$`. For messages: `fullName.replace("$.", ".")`.
- The traverser sees every prefix as its own `Ref`: `java.nio`, `java.nio.file`,
  `java.nio.file.Files` and then `readString`. Skip `isPackageDef` and `Flags.Module` symbols; the
  member that does I/O is still reported.
- The same error came 4 times per position (the body tree is reached through more than one path).
  A set of `(pos.start, message)` removes duplicates.
- Exceptions of `java.io` must stay allowed (`throw java.io.UncheckedIOException(...)`): skip
  symbols whose owner is a subclass of `Throwable` (`o.typeRef <:< TypeRepr.of[Throwable]`).
  `java.nio.charset` (encodings) is allowed too.
- Safe mode rejects the reference itself: `throw java.io.IOException("x")` in safe code fails
  with "Cannot refer to class IOException in package java.io from safe code since it is neither
  compiled in safe mode nor tagged with @assumedSafe". A safe body declares its own checked
  exception instead (`class NoFile(p: String) extends Exception(p)`, `.throws[NoFile]`).
- Errors (also outside safe mode): `external I/O in a reaction body: scala.Predef.println does
  I/O; declare uses[Io] on the builder and call Io (Io.println, Io.readFile, ...)`.

## E63. Replay of pure reactions through the engine buffer

`Scheduler.runOne` runs a body into a `Buffer`; state, ports and schedules commit later. With
`RunConfig.verifyDeterminism`, a pure reaction (`!usesIo && !readsPhysicalTime`, not a mutation,
own body) runs a second time into a fresh `Buffer` before the first commits; `Replay.diff`
compares `Replay.Outcome` (writes, schedules, state, mode, stop, watchdogs, count of `after`
closures). A difference is thrown as `ReactorError` from a guard `case e: ReactorError if
mismatch.isDefined => throw e` placed before `case NonFatal(e) if faultable(...)`, so a supervisor
does not turn it into a crash fault.

Test reactor: a body that writes `Hidden.next()` (an `AtomicInteger` in a test object; the test
file is not in safe mode and `BodyCheck` does not list `java.util.concurrent.atomic`). Result:
`reaction main.reaction_1 is not deterministic at (0, 0): a second run on the same inputs
differs: writes: first Vector((main.out,2)), then Vector((main.out,3))`. The relative tag prints
as `(0, 0)`, not `(0 s, 0)`. A counting pure reaction ran 2 times with verification, an `Io`
reaction 1 time, and `Io.println` printed once.

## E64. SplitMix64 per reaction run: the same numbers on both families

Seed of a run: `mix` chained over (program seed, relative tag time, microstep, FNV-1a 64 of the
reaction's full name); generator SplitMix64 (gamma `0x9e3779b97f4a7c15`, Stafford mix 13);
`nextInt(bound)` by Lemire's method with rejection. A reactor with a timer (0, 1 ms) that writes
`Rng.nextInt(1000000)`, fast mode, timeout 2 ms, seed 7: `855420 956009 258298` on
`features-typelevel` and on `features-zio` (the same literal in one scenario passes on both);
seed 8 gives other numbers.

Command: `./mill features-typelevel.test.testOnly reactors.features.typelevel.TypelevelFeaturesSuite -- '--tests=034-effect-capabilities'`
(and `features-zio ... ZioFeaturesSuite`): 28 scenarios passed each.

## E65. Small compile errors on the way

- Hex float literal `0x1.0p-53` does not parse in Scala 3 ("Invalid literal number"). Use
  `(x >>> 11).toDouble / (1L << 53).toDouble`.
- With `-language:strictEquality`, `def part[T](x: T, y: T) = x != y` fails: "Values of types T
  and T cannot be compared with == or !=". For a dynamically typed comparison use `x.equals(y)`.
- A class `Undeclared` in a test object: `Undeclared(k)` fails, "Reference to constructor proxy
  for class Undeclared ... shadows outer reference to object Undeclared in package reactors".
  Rename the class (or write `new`).
- `private var recording = IoDriver.Recording()` that is never reassigned: "unset private
  variable" warning, an error with `-Werror`.

## E66. LF: inferring the declaration from the body text

`ScalaGenerator.capabilitiesOf(code)` matches `(?<![\w.$])Io\s*\.` and the same for `Rng`:
`Io.println(1)` → Io; `Rng .nextInt(3)` → Rng; `MyIo.println(1); a.Rng.x` → none. The builder
head gets `.uses[Io]` / `.uses[Rng]` after `.effects`, `.named` and `.withPhysicalTime`; `@pure`
reactions get none. The target property `seed: 42` becomes `RunConfig(seed = 42L)`; `seed` is a
reserved main parameter name; the exporter writes `seed` when it is not 0.
