# `throws` on reaction builders: experiments

> Source: first-hand compile and test runs on scala-reactors (Scala 3.10.1, Mill 1.4.0), session log
> Collected: 2026-12-08
> Published: 2026-12-08

## E49. Builder with a thrown-exceptions type parameter

```scala
final class ReactionBuilder[E, K <: Clock, X <: Exception] ...:
  def throws[X2 <: Exception]: ReactionBuilder[E, K, X | X2]
  inline def apply(body: CtxOf[K, E] ?-> CanThrow[X] ?-> Unit): Reaction.Of[E] =
    ... Body.Imperative(c => Throwing.run(body, c.asInstanceOf[CtxOf[K, E]]), ...)

@caps.assumeSafe object Throwing:
  def run[C, X <: Exception](body: C ?-> CanThrow[X] ?-> Unit, c: C): Unit =
    import scala.unsafeExceptions.canThrowAny
    body(using c)
```

- `reaction(...)` returns `ReactionBuilder[Nothing, LogicalClock, Nothing]`: `CanThrow[Nothing]`
  permits no checked throw. Existing bodies compiled unchanged (the compiler builds the curried
  context closure).
- `.throws[A].throws[B]` gives `CanThrow[A | B]`, which covers both (contravariance).
- Every generated LF file compiled with `import language.experimental.saferExceptions`: the LF
  examples throw only `ReactorError` (a `RuntimeException`).
- Run-time check in the engine (`Scheduler.checkThrows`, at start and in `remap` after a
  mutation): a reaction with `declaresThrows` whose reactor has no supervisor cover and is not in a
  federate fails with `ReactorError("reaction main.a.reaction_1 declares throws, but reactor main.a
  has no supervisor")`.
- A thrown checked exception in a supervised reactor gives `Fault.Crashed(..., "...WorkerFailure:
  checked boom")`, one microstep later, like an unchecked one.

## E50. Source text of a curried context closure

`BodyCheck.find` (source text for the LF exporter) followed a by-value body through its
eta-expansion `body$proxy.apply(contextual$1)`. With the curried type the eta-expansion is
`body$proxy.apply(contextual$4).apply(x$1)`, so the proxy is one `apply` deeper. Fix: also follow
`Apply(Select(q @ Apply(Select(_, "apply"), _), "apply"), _)`. A general recursion through any
`Apply(Select(q, _), _)` is wrong: it would follow a proxy (`Reactor_this`) inside a user body.

Debugging: `report.info` from a macro at one position shows only the first message (the reporter
hides later diagnostics at the same position); use `println` with `scala-cli --server=false`.

## E51. Stale classes after a macro implementation change (Mill/Zinc)

After a change to the body of the `BodyCheck` macro implementation only (no signature change),
`./mill features-typelevel.test` still failed 002, 024 and 027 with an empty body text. A
scala-cli compile of the same reactor against the new classes gave the right text. After
`./mill clean`, the full `./mill __.test` passed. Zinc does not recompile the call sites of an
inline method when only the macro implementation changes. After such a change, run `./mill clean`
(or clean the dependent modules) before trusting test results.

## E52. A top-level DSL function shadowed in a nested class

In `object SupervisionSteps`, which has `def tag(s: String): Tag`, a reactor class inside the object
that uses `tag.microstep` resolved `tag` to the object's method: "value microstep is not a member of
String => reactors.Tag". `reactors.tag` (the top-level `def tag(using Ctx[Nothing])` in `Dsl.scala`)
fixes it.
