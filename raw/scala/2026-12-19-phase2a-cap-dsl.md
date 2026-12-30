# Phase 2a: the capability DSL `reactors.cap`: probes and experiments

> Source: first-hand compile experiments on scala-reactors, Scala 3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY, Mill 1.4.0, session log
> Collected: 2026-12-19
> Published: 2026-12-19

Phase 2a of the capability redesign: a new DSL in `modules/core/src/reactors/cap/`, beside the
old `Ctx[E]` DSL, on the same engine (adapter `Shell extends reactors.Reactor`). Probes were
compiled with the nightly and the build flags (`-experimental -Werror`-like set, `-language:strictEquality`).

## Q1–Q4: how to type `uses[Io]` / `uses[Rng]`

- **Q2, classifiers in the capture set.** `trait Io extends caps.SharedCapability, caps.Classifier`;
  builder `def usesIo: B[{C, caps.any.only[Io]}]`. In a result type, `any.only[Io]` becomes
  `fresh.only[Io]`; a global object `IoImpl extends Io` does not subsume into it. Rejected.
- **Q3, global capability objects.** `object Io extends Effect` (a `SharedCapability`) with
  `uses[U <: Effect](using u: U): B[{C, u}]`. A reference to a global capability object from a
  body needs a `uses` clause on the enclosing class (new nightly feature). Rejected: every user
  class would need the clause.
- **Q4a–c, `transparent inline` per marker** (`erasedValue[U] match`): result type `B[?]` loses `C`.
  Rejected.
- **Chosen:** `Io` and `Rng` are plain marker classes (not capabilities). The body gets a separate
  context parameter `Uses[U]` (a `SharedCapability` with a marker type argument); `Io.println`
  needs `(using Uses[Io])`; `uses[V](using Uses.Kind[V])` makes `U & V`. A capability type as a
  type argument (`Uses[IoCap]`) failed: it gets a root capability of the calling class
  (`Of[Io^{any}]`), and the given no longer matches.

## Q6: the capture set of an intersection is the meet (soundness hole)

```scala
trait Ctx extends caps.SharedCapability:
  def tag: Int = 1
trait Io extends caps.SharedCapability
var saved: () -> Int = () => 0
def f1(body: Ctx ?-> Unit) = ()
def f4(body: (Ctx & Io) ?-> Unit) = ()
def f5(body: (Ctx, Any) ?-> Unit) = ()
def t1 = f1 { val c = summon[Ctx]; saved = () => c.tag }  // error: Found () ->{c} Int
def t4 = f4 { val c = summon[Ctx]; saved = () => c.tag }  // ACCEPTED: the context escapes
def t5 = f5 { val c = summon[Ctx]; saved = () => c.tag }  // error: Found () ->{c} Int
```

`(Ctx & Io)` with two capability traits: the closure over `c` passes for pure. The first cap
design had the body type `(PhysicalCtx & Uses[U]) ?-> Unit` and its "context escape" compile-fail
test compiled. Fix: one context parameter per capability, never an intersection.

The old core body type `(CtxOf[K, E] & Ctx[E], CanThrow[X]) ?-> Unit` is not affected in the
logical case: storing `() => c.tag` from `summon[Ctx[Nothing]]` in a state cell is rejected
("Found: () ->{c} reactors.Tag"). (`CtxOf[Logical, E]` reduces to a non-capability or to the same
trait; not probed for every clock kind.)

## Q7: a type parameter for the context type breaks every body

```scala
class B1[C^, P, U, X <: Exception]:
  def apply(body: (P, Uses[U], CanThrow[X]) ?->{C} Unit): Unit = ()
abstract class R extends caps.Mutable:
  def r1(t: Port[?]^): B1[{t.rd}, Ctx, Any, Nothing] = B1()
final class A extends R:
  val in = Port[Int]()
  r1(in) { val _ = Help.twice(in.get) }   // error
```

The instantiation `P = Ctx` in the result type of `r1` gets a fresh root ("any ... created in
class A when instantiating method r1's type"), and the body then captures `any` (and the helper
object). `P <: Ctx` fails the same way. A builder with the concrete `Ctx` in `apply` (B3) works.

## Q8: the working design: one capability class with marker type arguments

```scala
sealed trait Logical
sealed trait Clock extends Logical
sealed trait Physical extends Clock
trait Context[+K] extends caps.SharedCapability:
  def tag: Int = 1
type Ctx = Context[Logical]
extension (c: Context[Physical]) def now: Long = 1
class B[C^, K, U, X <: Exception]:
  def phys: B[C, Physical, U, X] = B()
  def apply(body: (Context[K], Uses[U], CanThrow[X]) ?->{C} Unit): Unit = ()
```

Results: helpers and reads compile; a logical body that summons `Context[Physical]` gets "No
given instance"; `Keep.saved = () => c.tag` gets "Found: () ->{c} Int" (logical and physical);
an undeclared `out.set` gets "Reference `A.this.out` is not included in the allowed capture set
{A.this.in.rd}". Adopted in `Contexts.scala` (`Context[+K]`, aliases `Ctx`, `ClockCtx`,
`PhysicalCtx`).

Gotcha: extension methods `physicalNow` etc. at top level clash with top-level helpers of the
same name in the package ("is already defined ... overloaded methods must all be defined in the
same group of toplevel definitions"). Put the extensions in `object Context` (implicit scope).

## S7: no context escapes (after Q8)

```scala
reaction(go) { val c = summon[Ctx]; val g: () -> Tag = () => c.tag; () }          // Found: () ->{c} Tag
reaction(go).uses[Io] { val g: () -> Unit = () => Io.println(1); () }             // Found: () ->{x$2} Unit
reaction(go).withPhysicalTime { val g: () -> Boolean = () => checkDeadline(); () } // Found: () ->{x$1} Boolean
reaction(go)(()).deadline(Duration.Zero) { val g: () -> Boolean = () => checkDeadline(); () } // ->{contextual$1}
val w = watchdog(Duration.Zero) { val g: () -> Tag = () => tag; () }               // ->{contextual$3}
```

## Declarations in a closure see `Mutable` fields read-only

`inMode(m) { val x = output[Int]; reaction(a).effects(x) { ... } }`: inside the by-name block
the reactor's fields are seen as `.rd`, so `effects(x)` / `writes(s)` fail ("not an update
method"). Workaround: statement form `inMode(m)` ... `noMode()`; core got
`Reactor.declareInMode(Option[Mode])` (first named `setMode`: it shadowed the old DSL's
`setMode` in generated LF code, `examples-*` failed with "private[reactors] method setMode can
only be accessed from package reactors").

## State owner: refinement, not a cast

`state[T](init): State.Of[T, this.type]^` with `State.Of[T, R] = State[T] { type Owner = R }`;
`reads`/`writes` take `State[?] { type Owner = O }^` with `O` = the builder's reactor type.
`new State[T](...).asInstanceOf[State.Of[...]]` gave a fresh-root mismatch; an anonymous
subclass `new State[T](...) { type Owner = Reactor.this.type }` works (`State` not `final`).
Another reactor's state, declared: "Required: reactors.cap.State[?]{type Owner = (Top.this : Top)}".

## Safe mode vs BodyCheck (S1, S4, S8–S10)

Safe mode (`language.experimental.safe`) rejects in a body: `println`, `System.nanoTime`,
`Thread`, `Future`, `UUID.randomUUID`, mutable collections (`ArrayBuffer.empty`), and
`java.io.IOException` (`throws[IOException]` needs a non-safe file). It **allows**
`scala.util.Random` and `java.time.Instant.now()`. `BodyCheck.inspect(body, ())` (macro, `decl =
()`: no read check) still rejects those as "nondeterministic reaction body", in reaction,
watchdog and deadline bodies, and rejects direct I/O outside safe mode ("external I/O in a
reaction body").

## Messages (S2, S5)

- `in.get(0) = 1` on an `Input[Array[Int]]`: "is not included in the allowed capture set
  {A.this.in.rd}" (needs separation checking for the array to be tracked).
- `out.give(c); c(0) = 2`: only with `separationChecking` (+ safe): "Separation failure: Illegal
  access to (c : Array[Int]^), which was passed as a consume parameter to method give". Without
  separation checking it compiles.
- `in.take(using summon[Ctx], Copy.array[Int])` returns a fresh copy; writing it is accepted.

## Other gotchas

- Zinc (Mill incremental) after an edit of `Model.scala`: spurious "Array[Policy]^{any}" errors
  on synthesized enum `Array.apply` trees. `./mill clean core` (or `./mill clean`) fixes them.
- `unsafeAssumePure` on a context function does not drop its parameter captures: wrap the call in
  `rc => body(using ...)` and assume the lambda pure (`Decl.body`).
- A child val needs an explicit type (`val d: Doubler^ = child(Doubler())`); inferred
  `^{any.rd}` fails across files.
- `connect(from: Port[? <: T]^, to: Port[T]^)`: `^{}` parameters reject element arguments.
- Varargs of capabilities (`Trigger^*`) mismatch: explicit-arity overloads.
