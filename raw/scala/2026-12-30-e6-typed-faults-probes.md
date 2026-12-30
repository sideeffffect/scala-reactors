# E6: typed faults with `saferExceptions` in safe mode (probes)

> Source: first-hand compile probes on scala-reactors, branch `pr8-features` (from `e383065`), compiler `3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY`, by compiling the features test module (`./mill features.test.compile`) and through `modules/core/test/src/reactors/Compile.scala` (no `-experimental` flag)
> Collected: 2026-12-30
> Published: 2026-12-30

## P1: `onCrash[X]` with a `ClassTag` in safe code

```scala
import language.experimental.captureChecking
import language.experimental.safe
import language.experimental.saferExceptions
...
val deviceStrategy: Strategy =
  Strategy.oneForOne.otherwise(Directive.Stop).onCrash[DeviceError](Directive.Resume)
```

`def onCrash[X <: Throwable](d: Directive)(using c: ClassTag[X])` in `core` (capture-checked,
not safe). Result: compiles in safe mode. The synthesized `ClassTag` is accepted.

## P2: `java.io` exceptions in safe code

```scala
Reaction[S].on(t).effects(out).throws[IOException] { (s, v) =>
  if ... then throw IOException("io")
  ...
}
```

Result: the type argument `throws[IOException]` and `onCrash[IOException]` compile; the
constructor call does not:

```
Cannot refer to class IOException in package java.io from safe code since it is neither compiled in safe mode nor tagged with @assumedSafe
```

The same for `FileNotFoundException`. `IllegalStateException` (java.lang) is allowed (as in
register S5-4). Fix used: own checked exceptions in the safe file
(`class DeviceError(m: String) extends Exception(m)`, `final class DeviceTimeout(m: String) extends DeviceError(m)`).

## P3: experimental contagion of `.throws`

A file with a top-level `import language.experimental.saferExceptions` (needed for `.throws`
bodies) makes every definition in it experimental. Referring to it from a normal file
(the Cucumber step trait) fails:

```
object TypedFaultReactors is marked @experimental: Added by top level import language.experimental.saferExceptions

Experimental definition may only be used under experimental mode:
  1. in a definition marked as @experimental, or
  2. an experimental feature is imported at the package level, or
  3. compiling with the -experimental compiler flag.
```

Each referrer must be experimental too, transitively up to the class that Cucumber
instantiates. Fix used: `@experimental` on `TypedFaultSteps`, `AllSteps` and the Typelevel
`Glue` (`features-zio` and `crosscheck` already compile with `-experimental`).

## P4: an undeclared checked exception in safe mode

```scala
import language.experimental.captureChecking
import language.experimental.safe
import language.experimental.saferExceptions
import reactors.*

class DeviceError(m: String) extends Exception(m)
final class Overheated(m: String) extends Exception(m)

final class Sensor extends Stateless:
  val in: Input[Int] = Input[Int]
  override def inputs = Vector(in)
  override def reactions = Vector(
    Reaction[S].on(in).throws[DeviceError] { (s, v) =>
      if v.get(in) > 100 then throw Overheated("hot")
      (s, Effects.none)
    }
  )
```

Result (no `-experimental` flag; the top-level import is enough):

```
The capability to throw exception Overheated is missing.
```

## P5: run time

A `TypedWorker` whose `.throws[DeviceError]` body throws `DeviceTimeout` at 20 ms: the
supervisor gets `Fault.Crashed(main.a, main.a.reaction_1, Thrown("...DeviceTimeout: timeout",
Vector(reactors.features.steps.DeviceTimeout, reactors.features.steps.DeviceError,
java.lang.Exception, java.lang.Throwable)))` at (20 ms, 1) on both families.

## Upstream search (read-only, 2026-12-30)

`gh search issues --repo scala/scala3 saferExceptions`: no issue about the experimental
contagion (by design: `saferExceptions` is an experimental language feature). Open
saferExceptions issues: #17040 (throws clauses stopped working), #26390 (more exceptions in a
signature with captureChecking), #26400, #26401 (generic `E`), #25587 (`only[Control]` with
`Try`).
