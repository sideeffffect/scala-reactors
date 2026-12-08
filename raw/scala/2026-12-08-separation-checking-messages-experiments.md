# Separation checking for messages: experiments

> Source: first-hand compile experiments on scala-reactors (Scala 3.10.1, Mill 1.4.0), session log
> Collected: 2026-12-08
> Published: 2026-12-08

Probes in safe mode with `import language.experimental.separationChecking`, compiled with
scala-cli against `out/core/compile.dest/classes`.

## E43. Separation checking in an engine file

Adding `separationChecking` to `Model.scala` (to define `give` there) fails on every engine `var`:
"Mutable variable added is defined in a class that does not extend `Stateful` or `Mutable`. The
variable needs to be annotated with `untrackedCaptures`". Fix: put `take` and `give` as top-level
extensions on `Port[T]` in their own file, `Ownership.scala` (capture and separation checking).

## E44. `give(consume v: T^)` and read-only `get`

```scala
def give(consume v: T^)(using c: Ctx[p.type & p.Group]): Unit = c.rc.write(p, v.unsafeAssumePure)
```

- change after give: "Separation failure: Illegal access to (a : Array[Int]^), which was passed as
  a consume parameter to method give ... and therefore is no longer available";
- change of `in.get`: "Cannot call update method update of Array[Int]^{any.rd} since its capture
  set {any.rd} is read-only";
- `out.set(a)` of a local mutable array still compiles (not checked).

## E45. `take` and `Copy[T]`

`def take(using Ctx[Nothing], cp: Copy[T]): T^` fails: "Found: Copy[Array[Int]^{}] Required:
Copy[Array[Int]^{any.rd}]" (the port's `T` carries the read capability). Fix: `cp: Copy[? <: T]`
and a cast to `Copy[T]` inside the library. Then `val a = in.take; a(0) = 9; out.give(a)` compiles.

Port fields of a mutable type need an explicit type: inferred `Out[Array[Int]^{any.rd}]` vs
visible `Out[Array[Int]]` gives "value out needs an explicit type".

## E46. Reading an element of a received array in a pure body

`reaction(in).effects(got)(got.set(in.get(0)))` fails in safe mode with or without separation
checking: "Found: (Ctx[...]) ?->{any.rd} Unit Required: (Ctx[...]) ?-> Unit". The read capability
of the message makes the body impure. A helper `in.read(f: T => R)` fails the same way (the lambda
type mentions `any.rd`). `in.take(0)` works (reads a copy). `BodyCheck` needed a case for the
extension call `take(in)` (owner `Ownership$package`), else an undeclared `take` compiled.
