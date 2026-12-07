# Safe mode and capture checking with a reactor DSL: compile experiments

> Source: first-hand compile experiments (scala-cli 1.17.1; Scala 3.10.1 and 3.11.0-RC1-bin-20261207-def595b-NIGHTLY), session scratchpad
> Collected: 2026-12-07
> Published: 2026-12-07

All results are the same on 3.10.1 and on the 2026-12-07 nightly unless noted.
Libraries were packaged with `scala-cli --power package --library`, then used with `--jar`.
`mini` is a small model of `modules/core` (Reactor, Port, State, `Ctx ?=> Unit` bodies).

## E1. What `import language.experimental.safe` rejects in user code (nightly)

```scala
import language.experimental.safe
class Mini:
  def f(a: Any): String = a.asInstanceOf[String]   // error: Cannot use asInstanceOf in safe mode
  def g(): Unit = println("hi")                    // error: println ... is tagged @rejectSafe
  def h(): Long = System.nanoTime()                // error: neither compiled in safe mode nor tagged with @assumedSafe
  def t(): Unit = new Thread(() => ()).start()     // error: class Thread ... not safe
```

Separate probes (one file each):

| Code | Result |
|------|--------|
| `scala.util.Random.nextInt()` | accepted |
| `java.time.Instant.now()` | accepted |
| `throw new RuntimeException("x")` | accepted |
| `val s: String = null` | accepted |
| `scala.concurrent.Future(1)` with `ExecutionContext.global` | rejected (not safe) |
| `java.util.concurrent.atomic.AtomicInteger(0)` | rejected (not safe) |
| `scala.collection.mutable.ArrayBuffer[Int]()` | rejected (not safe) |
| `System.identityHashCode(o)` | rejected (not safe) |
| `classOf[String].getDeclaredMethods` | rejected (`@rejectSafe`) |
| `val a: Array[Int]` field in a reactor, `a(0) = x` in a reaction | rejected: "class R needs to extend Capability since it has a field `a` with `any` in its type"; "Cannot call update method update of R.this.a" |

## E2. A plain library (no annotations) used from safe code

```
class Doubler extends Reactor:
Cannot refer to class Reactor in package mini from safe code since it is neither compiled in
safe mode nor tagged with @assumedSafe
```

## E3. `@caps.assumeSafe` on the library classes

- `@caps.assumeSafe` is `@experimental`: the library needs `-experimental`. Then every library
  definition is `@experimental` ("Added by -experimental"), and user code needs `-experimental` too.
  The file-level `import language.experimental.safe` in the user file did not count as
  experimental scope for this.
- With `-experimental` on both sides, safe user code compiles against the library.
- `var` in safe code:

```
var count = 0          // in a class extending Reactor
Mutable variable count is defined in a class that does not extend `Stateful` or `Mutable`.
The variable needs to be annotated with `untrackedCaptures` to allow this.
```

  The same error for a `var` in a top-level `object` and for `var stash: Option[Ctx]`.

## E4. Library compiled with capture checking, `trait Ctx extends caps.SharedCapability`

Library: `import language.experimental.captureChecking`, `-experimental`, `@caps.assumeSafe` on
`Ctx`, `Port`, `State`, `Reactor`; `reaction(ts: Port[?]*)(body: Ctx ?=> Unit)`,
`reactionR[R](ts: Port[?]*)(body: Ctx ?=> R): R`.

```scala
import language.experimental.safe
class Ok extends Reactor:                       // compiles
  val in = input[Int]; val out = output[Int]; val count = state(0)
  reaction(in) { count.set(count.get + 1); out.set(in.get * 2) }

class LeakState extends Reactor:
  val in = input[Int]
  val box = state[Option[Ctx]](None)            // error: needs an explicit type (State[Option[Ctx^]])
  reaction(in) { box.set(Some(summon[Ctx])) }   // error: capability `contextual$2` cannot flow into capture set {any} of value box

class LeakClosure extends Reactor:
  val in = input[Int]; val out = output[Int]
  val f: () -> Unit = reactionR(in) { () => out.set(1) }
  // error: Capability `contextual$3` outlives its scope: it leaks into outer capture set 's2 which is owned by value f.
```

The inferred variant `val f = reactionR(in) { () => out.set(1) }` is rejected with the same error.

## E5. The same library compiled WITHOUT capture checking, `Ctx` still extends `caps.SharedCapability`

Plain 3.10.1, no `-experimental`; a facade module (`-experimental`) has only
`@caps.assumeSafe abstract class SafeReactor extends mini5.Reactor`.

- Safe user code compiles against the facade.
- `LeakState` (with an explicit type) and both `LeakClosure` variants **compile**: no leak error.
  The marker trait alone does not give leak checking; the signatures must be compiled with cc.

## E6. Safe mode checks only references to static symbols

Facade: `@caps.assumeSafe abstract class SafeReactor extends mini.Reactor`, with `mini` compiled
plainly (not experimental, not safe). Safe user code:

```scala
import language.experimental.safe
class D extends minisafe.SafeReactor:
  val in = input[Int]; val out = output[Int]
  reaction(in) { out.set(in.get * 2) }   // compiles: Port and Ctx are never named statically
```

Naming `mini.Port` in a type annotation also compiled after `export mini.{Port, Ctx}` from an
`@assumeSafe object syntax`.

## E7. Inline methods and macros of an `@assumeSafe` class

```scala
object Internal:                       // NOT assumeSafe
  def cast[T](a: Any): T = a.asInstanceOf[T]
@caps.assumeSafe abstract class Reactor:
  inline protected def reactionInline(inline body: Int): Unit =
    Internal.record("x"); Internal.cast[Int](body); ()
  inline protected def reactionMacro(inline body: Int): Unit = recordSrc(SourceText.of(body))
```

- `reactionInline(1)` and `reactionMacro(1 + 2)` compile in safe code (the inlined library code is
  not checked; nightly; the check runs in PostTyper before inlining, scala/scala3#26154).
- `reactionInline({ println(1); 1 })` is rejected: the user argument is checked.

## E8. Separation checking (`import language.experimental.separationChecking`)

Safe mode alone did **not** reject `both(c, c)` for `def both(consume a: Cnt^, consume b: Cnt^)`.
With `separationChecking`:

```scala
class Cnt extends caps.Mutable { var n = 0; update def inc(): Unit = n += 1 }
abstract class Node extends caps.Mutable
class R(consume c: Cnt^) extends Node { update def poke(): Unit = c.inc() }
class Top extends Node { val c: Cnt^ = Cnt(); val a: R^ = R(c); val b: R^ = R(c) }
// Separation failure: Illegal access to (Top.this.c : Cnt^), which was passed as a consume
// parameter to constructor of class R on line 7 and therefore is no longer available.
```

Two closures in one `Mutable` class that both call `c.inc()` are also rejected ("Illegal access
to {Top.this.c} which is hidden by the previous definition of value f").

Without separation checking, a reactor with a field `val c: Cnt^` gets "class R needs to extend
Capability since it has a field `c` with `any` in its type".

## E9. `modules/core` (commit 8407a5f) on new compilers

- Plain compile on the 2026-12-07 nightly: no errors.
- With `-language:experimental.captureChecking -experimental`: 49 errors. Model.scala 32,
  Engine.scala 8, Transport.scala 3, LevelPool.scala 3, Federation.scala 1, FederateLink.scala 1,
  Assembly.scala 1. Model.scala errors are mostly `this` (the Reactor under construction) passed
  into elements (`Input(name, this, ...)`, `Reaction(this, ...)`) and `State.get/set/update`.

## E10. Stable lints on user code against the real core (3.10.1, core packaged as a jar)

```scala
final class Fwd extends Reactor:
  val in = input[Int]
  reaction(in).effects(out) { out.set(in.get) }   // `out` is declared below
  val out = output[Int]
final class Discard extends Reactor:
  val in = input[Int]; val out = output[Int]
  reaction(in).effects(out) { out := in.get * 2 }  // pure syntax in an imperative body
final class Discard2 extends Reactor:
  val in = input[Int]; val out = output[Int]
  reaction(in).effects(out) { out := 1; out.set(2) }
```

Without flags: all compile, no warning. With flags:

- `-Wvalue-discard`: `Discard`: "discarded non-Unit value of type reactors.Effects".
- `-Wnonunit-statement`: `Discard2`: "unused value of type reactors.Effects"; but also every
  `reaction(...)...{...}` statement in a class body: "unused value of type reactors.Reaction".
- `-Wsafe-init`: `Fwd`: "Access non-initialized value out". It also reports that the builders pass
  the uninitialized reactor (`this`, "Cold") into `Input`, `Decl.PortDecl`, ... for every reactor.
- `-language:strictEquality`: user `elapsed == 10.ms` fails (no `CanEqual` for `Duration`); the
  core itself has about 25 such comparisons (`Tag`, `Duration`, `Mode`, `Option[Tag]`, ...).
- `elapsed == 10` (Duration vs Int) is rejected even without flags, but the error message is a
  misleading "No given instance of type reactors.ReactionContext was found".
