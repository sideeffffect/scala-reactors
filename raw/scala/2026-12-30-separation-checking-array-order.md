# S3-1: separation checking poisons Array signatures for later cc-only files

> Source: first-hand probes and builds on scala-reactors, branch `pr8-kernel` (step 3a, kernel under separation checking), compiler `3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY`
> Collected: 2026-12-30
> Published: 2026-12-30

## Setup

Probe compiler: `java -cp <scala3-compiler classpath> dotty.tools.dotc.Main -classpath <scala3-library classpath> -d out -color:never A.scala B.scala`
(classpaths from `cs fetch -r https://repo.scala-lang.org/artifactory/maven-nightlies org.scala-lang:scala3-compiler_3:<V> --classpath`).
Files are compiled in the order given on the command line.

## Minimal repro 1: two enums

`E3.scala`:

```scala
import language.experimental.captureChecking
import language.experimental.separationChecking
enum Color2:
  case Red, Green
```

`E1.scala`:

```scala
import language.experimental.captureChecking
enum Color:
  case Red, Green
```

- `E1.scala` alone: no error. `E3.scala` alone: no error.
- `E3.scala E1.scala`: 1 error in E1:

```
-- [E007] Type Mismatch Error: E1.scala:3:12
3 |  case Red, Green
  |            ^
  |Found:    Array[Color]^{any}
  |Required: Array[Color^'s1]
  |The error occurred for a synthesized tree:  Array.apply[Color]([this.Red,this.Green : Color]*)(using
  |  scala.reflect.ClassTag.apply[Color](classOf[Color]))
```

## Minimal repro 2: a generic array writer

`G8.scala` (separation-checked) defines `def init[A](a: Array[A]^)(f: Int => A): Unit` and a
`caps.Mutable` class that uses it. `G8.scala E1.scala`: E1 fails at the synthesized tree
`Color.$values.clone()` ("Found: Array[Color]^{any} Required: Array[Color]").
`M1.scala` (separation-checked, `Array.fill(n)(0).length` in a method) or
`M3.scala` (separation-checked, `val a: Array[Int]^ = Array.fill(3)(0)`) followed by a cc-only
enum: no error. So not every array use poisons; generic array code and enums do.

## Observations

- In a cc-only file `Array[A]` is a pure type ("Array[A] is a pure type, it makes no sense to add
  a capture set"). Under separation checking arrays are mutable types
  ([scala/scala3#24649](https://github.com/scala/scala3/pull/24649), merged: "Make Arrays mutable
  types under separation checking"). The signatures of `Array.apply`, `clone`, `$values` seem to be
  computed once per compilation run, in the mode of the first file that needs them.
- The order is the compiler's file order, so the same sources pass in one build tool and fail in
  another. In scala-reactors `core` the probe script (`find` order) passed and Mill failed with 22
  errors: enum cases in `Federation.scala`, `LfOptions.scala`, `Model.scala`, `EngineData.scala`,
  `rest.toArray` in `LfOptions.scala`, `Codec.decode(bytes: Array[Byte])` "incompatible type" on
  override, `Frame.Msg(..., codec.encode(v))` "Found: Frame^{any.rd}".
- The earlier tooling note "false enum `Array[...]^{any}` errors after an edit" (Zinc) may be the
  same effect: an incremental compile changes the file order.

## Workaround used

One mode per compilation unit set: every capture-checked file of `core` is also
separation-checked (`import language.experimental.separationChecking`). With that, `core`
compiles clean in `find` order, `sort` order and `sort -r` order, and under Mill.
The files that then needed changes: `Rti.scala`, `FederateLink.scala` (lock-guarded objects that a
transport calls through a stored callback: their fields are `@caps.unsafe.untrackedCaptures`),
`Transport.scala` (`Frame.Msg.payload` untracked: a frame owns its bytes).

## Upstream search (2026-12-30)

`gh search issues --repo scala/scala3` with: "separation checking Array", "separationChecking enum
values", "Array pure type capture set", "Mutable Array separation checking compilation order",
"$values clone capture", "Array separation", "Array Mutable", "enum values Array capture",
"Array cc separate compilation", "Array fresh rd", "separation checking order". Hits:

- [#26527](https://github.com/scala/scala3/issues/26527) (open) "Array split operation causes
  separation failures": arrays under separation checking, but not the order effect.
- [#24649](https://github.com/scala/scala3/pull/24649) (merged) "Make Arrays mutable types under
  separation checking": the feature whose mode leaks.

No issue found for the order dependence. Not filed (project rule: document only).
