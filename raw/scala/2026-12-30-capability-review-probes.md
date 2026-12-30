# Review of the capability layer (PR 8): hostile probes

> Source: first-hand probes on scala-reactors, PR 8 head `63b9774` and the review branch; compiler `3.11.0-RC1-bin-20261230-043d705-NIGHTLY` (and `20261218-8c93bd5` for the first run)
> Collected: 2026-12-30
> Published: 2026-12-30

## Method

Each probe is one file in safe mode (`captureChecking`, `safe`) that must not compile. It is
compiled alone with `dotty.tools.dotc.Main` against the classes of `core`. "Accept" is a hole.

## Results

| Probe | PR head | After the review |
|---|---|---|
| the view in a state field `Option[View]` | accept | reject (`Rec.of`: "can hold a capability") |
| a closure over the view in a state field `() => Int` | accept | reject (same) |
| the view through `Output[View]` | accept | reject ("capability `v` cannot flow into") |
| `s.toMap("b")`, `s.selectDynamic("b")` outside the footprint | accept, value read | accept, fails the run |
| `f.withA(1).withB(2)` with footprint `a` | accept, run-time check | reject ("value withB is not a member of") |
| `Rec.unsafe[String](Map.empty)` | accept | reject |
| `Effects((a.scheduled(1)).items)` | accept | reject |
| `Mutation.effects(a.scheduled(1))` undeclared | accept, run-time check | reject |
| `c.reactor.p := 1` undeclared | accept, run-time check | reject (`{R.this.c}`) |
| `b(0).p := 1` undeclared | accept, run-time check | reject (`{R.this.c}`) |
| an element of `Elements.map` undeclared | accept, run-time check | accept, run-time check |
| `out := LazyList(1).map(_ + v.get(in))` | accept, value of another tag | accept, a read after the body fails the run |
| `v.get(in) += 5` on an `ArrayBuffer` message | accept | accept (no check) |
| `scala.util.Random.nextInt()`, `java.time.Instant.now()` | accept | accept (no check) |
| `Array` write, `var` in a class or object, `System.nanoTime`, `Iterator`, `List.view` over the view | reject | reject |

State field types and the `Rec.of` check: rejected `Option[View]`, `View`, `() => Int`,
`Option[() => Int]`, `Int ?=> Int`, `Option[Stateless]`, `Vector[Stateless]` through an alias,
`Option[Object^]`, `(Int, View)`, `Int -> View`. Accepted `() -> Int`, `Option[Stateless^{}]`,
`View -> Int`, `Vector[Child.One[Stateless]^{}]`, `Map[Int, Set[String]]`, `Any`.

## How a macro sees capability types

`TypeRepr`s of the fields of a structural type, before the capture checker:

- `T^{}` is `AnnotatedType(T, scala.annotation.retains[Nothing])`; `T^` has
  `scala.annotation.retainsCap`.
- `A => B` is `AppliedType(scala.ImpureFunction1, ...)`; `A ?=> B` is `scala.ImpureContextFunction1`;
  `A -> B` is `scala.Function1`.
- A capability class without `^` has no annotation; test its base classes for
  `scala.caps.Capability`.

## Compiler messages met in the migration

- `(s: F, v: View) ->{C} (CanThrow[X] ?->{C, v} R)`: "Implementation restriction: ... is a curried
  dependent context function type. Such types are not yet supported." The order
  `(ct: CanThrow[X]) ?->{C} ((F, View) ->{C, ct} R)` compiles, and `(s, v) => ...` still fits it.
- `Vector[Federate[Pi]]` as a parameter, then `ps.map(p => ...)`: "Local any in the type of
  parameter ps leaks into capture scope of method". A capture-set parameter fixes it, but it must
  be classified: `def f[X^ <: {caps.any.only[caps.SharedCapability]}](ps: Vector[Federate[Pi]^{X}])`.
  With a plain `X^`: "capability `X` is not classified as trait SharedCapability".
- `views.map(r => Child.named(n, r): Child[?])`: "Capability `fresh` outlives its scope". Use
  `Elements.map(views)(...)`.
- A state type `Option[Actor]` (a reactor class) in a type lambda gets a new root at each use, so
  `S <: F[S]` fails. Use `Option[Actor^{}]`.

## Upstream (read-only search, 2026-12-30)

- [#27877](https://github.com/scala/scala3/issues/27877) (open): safe mode accepts
  `scala.util.Random` and `java.time.Instant.now()`.
- [#27947](https://github.com/scala/scala3/issues/27947) (open): safe mode accepts `LazyList`,
  which lets capabilities escape.
- [#27883](https://github.com/scala/scala3/pull/27883) (merged): fixes the checker race
  [#27737](https://github.com/scala/scala3/issues/27737). It is in the nightly `043d705`.
- [#26679](https://github.com/scala/scala3/issues/26679) (open): curried dependent context
  functions.
- `ArrayBuffer capture checking`, `mutable collections Mutable capture checking stdlib`,
  `safe mode ArrayBuffer`: no result.
