# Safe DSL implementation: capture-checking and safe-mode findings

> Source: first-hand compile experiments while building `modules/safe` (Scala 3.10.1, Mill 1.4.0), session log
> Collected: 2026-12-07
> Published: 2026-12-07

Setup: library `modules/safe` compiled with `-experimental` and
`import language.experimental.captureChecking`, on top of plain `modules/core`. Snippets compiled
in tests with `dotty.tools.dotc.Driver().process(args, StoreReporter(null))`, classpath from the
Mill `runClasspath` of the test module (env `SAFE_CLASSPATH`), options `-experimental`.

## E11. Inline parameters from another compilation unit are not capture-checked

Builder: `inline def apply(inline body: Ctx^ ?=> Unit) = register0(body, ...)`.
User code (separate compilation unit, against the jar):

```scala
class L extends SafeReactor:
  val in = input[Int]
  def g(box: State[Option[Ctx]]) = reaction(in) { box.set(Some(summon[Ctx])) }
```

- With `inline body`: **compiles** (no leak error).
- Same body passed to a plain `def run0(f: Ctx^ ?=> Unit)`: "capability `contextual$1` cannot
  flow into capture set {any}".
- `inline def apply(body: Ctx^ ?=> Unit)` (by-value parameter of an inline method): leak error
  as wanted. The argument is bound to `body$proxyN`; a macro gets `Inlined(_, _, Ident(body$proxyN))`
  and `symbol.tree` is the `ValDef` with the argument tree as `rhs`.
- An inline method in the same compilation unit (inline param) did reject the leak.

## E12. Capture types as type arguments and curried bodies

- `ReactionBuilder[C <: Ctx]` with `C` = a capability class: "Found ReactionBuilder[Ctx], Required
  ReactionBuilder[Ctx^{any}]". Fix: a pure phantom (`K <: Clock`) and a match type
  `CtxOf[K]`. With `CtxOf[K]` the context parameter must be written `CtxOf[K]^`.
- `Effect[H]` with `H` = capability handle type: override errors (`H^{fresh}` vs `H^`).
- `C ?=> Handle => Unit`: "Reference `contextual$1` is not included in the allowed capture set
  {any} ... where any is a root capability in the type of value body$proxy1".
- `(h: Handle^) => Ctx^ ?->{h} Unit`: "Implementation restriction: ... is a curried dependent
  context function type. Such types are not yet supported."
- `(c: Ctx^) ?=> Handle^ ->{c} Unit`: required type loses `{c}` ("cannot flow into capture set {}").
- Works: one context function with all capabilities, `(Ctx^, Handle[E1]^) ?=> Unit`, with
  `effects[E1 <: Effect & Singleton](e1: E1)` (singleton inference) and
  `def set(v: T)(using h: Handle[this.type]^)` on the port. User syntax stays `out.set(v)`.
- In user code, a bare capability class type is capturing: `Option[Ctx]` is `Option[Ctx^{any}]`.
  A state of that type still rejects `Some(summon[Ctx])`: the local capability cannot flow into
  the `any` of the field.

## E13. Safe mode and implicit references

- `input[Int]` in safe code against `SafeReactor`: "Cannot refer to given instance given_ValName in
  object ValName from safe code" (and `given_TypeName_T`). Implicit search inserts a static
  reference. Fix: `protected final inline given valName: ValName = ValName.given_ValName` in
  `SafeReactor` (lexical scope wins; the inline body of an `@assumeSafe` class is not checked).
- `10.ms`, `Duration.Zero` would be rejected the same way; an `@assumeSafe object time` re-exports
  them as forwarders.

## E14. Macros and capture-checked types

- `TypeName` (core macro, `TypeRepr.show(using Printer.TypeReprShortCode)`) crashed on
  `State[Option[Ctx^]]`: `scala.MatchError: TypeTree[... retainsCap]` in
  `SourceCode$SourceCodePrinter.printType`. Same for `Tree.show`. Fix: catch `MatchError`, fall back.

## E15. `caps.Pure` base class

- `abstract class SafeReactor extends caps.Pure`; `class Holder(c: Cnt^) extends SafeReactor` with
  `class Cnt extends caps.Mutable`: "Reference `Holder.this.c` is not included in the allowed capture
  set {} of the self type of class Holder". So no safe reactor holds a mutable object; two
  reactors cannot share one, without separation checking.
- Reaction bodies become pure context functions (`?->`): a body cannot capture any capability
  other than its context and handles.

## E16. Determinism macro

`Determinism.inspect` traverses the proxy `rhs` (and nested `$proxy` vals) and reports references
whose owner is `scala.util.Random`, `java.util.Random`, `ThreadLocalRandom`, `SecureRandom`,
`java.time.Clock`, `System`, `Thread`, or a `now` method of a `java.time` class. Messages:
"nondeterministic reaction body: scala.util.Random.nextInt is nondeterministic",
"... java.time.Instant$.now reads the physical clock".

## E17. Run-time close of the context (core)

`LiveContext` wraps the engine context for each body run and closes in `finally`. The whole
`./mill __.test` suite (both families, 1726 tasks) passed with the change: no existing program uses
a context after its reaction.
