# Mutations as a capability, and CanThrow in safe mode: experiments

> Source: first-hand compile experiments on scala-reactors (Scala 3.10.1, Mill 1.4.0), session log
> Collected: 2026-12-08
> Published: 2026-12-08

## E47. Mutation body as `MutCtx[E] ?-> Unit`

Replaced the writer monad `Mutation[+A, -N]` by a capability:

```scala
trait MutCtx[-E] extends Ctx[E]                  // Context.scala
object Mutation:
  def create[R <: Reactor](name: String, reactor: R)(using m: MutCtx[Nothing]): R =
    m.rc.change(Change.Create(name, reactor)); reactor
  def connect[T](from: PortSet[? <: T], to: PortSet[T])(using m: MutCtx[Nothing]): Unit = ...
// MutationBuilder[E]
inline def apply(body: MutCtx[E] ?-> Unit): Reaction
```

- `ReactionContext` got `change(c: Change)`; `LiveContext` extends `MutCtx[Any]` so the builder's
  cast `c.asInstanceOf[MutCtx[E]]` succeeds; the watchdog `HandlerCtx` rejects `change`.
- `core`, all tests, feature steps and the three LF examples with mutations (`ActorCreation`,
  `Sieve`, `ResilientFederation`) compiled after a mechanical rewrite: `for`/`yield` became
  statements, `v(x)` became `x.get` (`getOption` for ports and actions), `Mutation.effects(s := v)`
  became `s.set(v)`, `traverse` became `foreach`/`map`.
- `xs.foreach(Mutation.delete)` (eta expansion of a method with a using clause) was avoided;
  `xs.foreach(Mutation.delete(_))` is used.
- The `scala.Precise` bound and `language.experimental.modularity` were no longer needed and were
  removed from `Effects.++`.
- Undeclared write in a mutation: same error as in a reaction, "No given instance of type
  reactors.Ctx[...]". `Mutation.create` in a reaction: "No given instance of type
  reactors.MutCtx[...]".

## E48. `CanThrow` (`saferExceptions`) with capture checking and safe mode

Setup: a library file (not safe) with

```scala
@caps.assumeSafe def runThrows[E <: Exception](body: Ctx ?-> CanThrow[E] ?-> Unit): Unit =
  import scala.unsafeExceptions.canThrowAny
  try body(using new Ctx {})
  catch case e: Exception => ...
```

and user files with `import language.experimental.safe` and `saferExceptions`.

- Passing `compiletime.erasedValue` for the erased `CanThrow` fails: "implicit argument to an erased
  parameter fails to be a pure expression".
- `try body catch case ct(e)` with a `ClassTag[E]` extractor does not synthesize `CanThrow[E]`.
- Works: `import scala.unsafeExceptions.canThrowAny` in the library (`CanThrow` is contravariant,
  so `CanThrow[Exception]` serves any `E`).
- `runThrows[Boom](throw Boom())` compiles; `run(throw Boom())` (no `CanThrow`) fails: "The
  capability to throw exception Boom is missing"; a declared `IOException` does not cover `Boom`.
- Unchecked exceptions are not tracked: `throw IllegalStateException(..)`, `1 / 0` and
  `throw ReactorError(..)` (a `RuntimeException`) compile without `CanThrow`, also in safe mode.
- A local `try ... catch case _: Boom2 => ()` provides `CanThrow[Boom2]` inside the `try`.
- Bypasses in safe mode: `import scala.unsafeExceptions.canThrowAny` compiles in safe code; a file
  without `import language.experimental.saferExceptions` is not checked at all.
- First probe errors stop at typer: safe-mode reference errors ("Cannot refer to ... from safe
  code") appear only after typer errors are fixed, so a probe must be re-run after each fix.
