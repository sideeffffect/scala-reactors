# Typed mutation effects: experiments

> Source: first-hand compile experiments on scala-reactors (Scala 3.10.1, Mill 1.4.0), session log
> Collected: 2026-12-08
> Published: 2026-12-08

## E40. Covariant `Mutation[+A, +E]` with `E | E2`

Change: `Mutation[+A, +E]`, `flatMap[B, E2](f: A => Mutation[B, E2]): Mutation[B, E | E2]`,
`effects[E](e: Effects[E]): Mutation[Unit, E]`; builder `apply(f: View -> Mutation[Any, E])`.

Result: an undeclared effect is rejected, but a valid `for` over two effects fails:

```
Found:    Mutation[Unit, Good.this.Out[Int] & out.Group | Action[Int]]
Required: Mutation[Any, Nothing]
```

Two causes:

1. A type variable instantiated from a lower bound widens singletons (`out.type` to `Port[Int]`)
   and widens unions to their join.
2. In a nested `flatMap`, `E2` occurs only covariantly in the expected lambda type, so the
   compiler instantiates it to `Nothing` before it types the lambda.

## E41. `scala.Precise` context bound

`scala.Precise` is in scala-library 3.10.1 (experimental). Scaladoc: "If we have `[X: Precise]`,
instances of the type variable `X` are inferred in precise mode. This means that singleton types
and union types are not widened." It needs `import language.experimental.modularity`; without the
import: `Illegal context bound: Precise does not take type parameters.`

With `[E2: Precise]` on `flatMap` and `[E: Precise]` on `effects`, the union stays precise
(`out.Key & out.Group | (a : Action[Int])`), but cause 2 of E40 stays: `Required: Mutation[Any,
Nothing]`.

## E42. Contravariant needs: `Mutation[+A, -N]`, `Needs[-K]`

```scala
final case class Mutation[+A, -N](value: A, changes: Vector[Change], effects: Effects[Any]):
  def flatMap[B, N2](f: A => Mutation[B, N2]): Mutation[B, N & N2]
object Mutation:
  final abstract class Needs[-K]
  def effects[K: Precise](e: Effects[K]): Mutation[Unit, Needs[K]]
// builder: inline def apply(f: View -> Mutation[Any, Mutation.Needs[E]]): Reaction
```

Structural changes are `Mutation[A, Any]`. `Needs[a] & Needs[b]` = `Needs[a | b]`.

Result (mini-model, then the real code): the `for` with `create`, `effects(out := 1 ++ n := ...)`
and `effects(a.scheduled(2))` under `.effects(out, a)` compiles; `Mutation.effects(c := 1)` under
`.effects(out)` fails with `Found: Effects[c.Key & c.Group] Required: Effects[...]`; a helper
`for` with an extra effect fails at the builder. Whole build and test suite compile unchanged.

Command: `scratchpad/p2/run.sh p6/M.scala` (scala-cli against `out/core/compile.dest/classes`),
then `./mill -k __.compile + __.test.compile`.
