# Ports as capabilities: experiments

> Source: first-hand compile experiments on scala-reactors (Scala 3.10.1, Mill 1.4.0), session log
> Collected: 2026-12-19
> Published: 2026-12-19

Question: can each port, action, timer and state be a capability, so that a reaction body is a
closure whose capture set is its declared effect set, and an undeclared access is a
capture-checking error? Probes with `scala-cli compile --server=false -S 3.10.1 -O -experimental
-O -Werror -O -Wunused:all` (same flags as `build.mill`), standalone files unless noted. The
prototype is module `capports` (`modules/capports/src/reactors/capports/CapPorts.scala`).

## E80. Minimal model: a closure type with a declared capture set

```scala
class In[T] extends SharedCapability:  def get: T
class Out[T] extends SharedCapability: def set(v: T): Unit
final class R:
  val in1: In[Int]^ = ...; val out1: Out[Int]^ = ...; val out2: Out[Int]^ = ...
  def reaction(body: () ->{in1, out1} Unit): Unit = ()
  reaction(() => out2.set(in1.get))
```

Error: "Reference `R.this.out2` is not included in the allowed capture set {R.this.in1,
R.this.out1} of an enclosing function literal with expected type () ->{R.this.in1, R.this.out1}
Unit." Path-dependent capture sets on fields (`R.this.out1`) work. Full compile ~4.8 s wall
(scala-cli, cold JVM).

## E81. Builder with dependent parameters; non-final class; methods of `this`

- `def reaction2(a: AnyRef^, b: AnyRef^)(body: () ->{a, b} Unit)` works in a non-final class:
  the capture set is written once, from the arguments.
- `def reaction1[A <: AnyRef^](a: A)(body: () ->{a} Unit)`: "(a : A) cannot be tracked since its
  capture set is empty". Use `a: AnyRef^`, not a type parameter.
- A body that calls a method of the reactor (`twice(in1.get)`) is rejected: "Reference `R.this`
  is not included in the allowed capture set". Calling a method charges `this`, and `this`
  captures every field (or `any` in a non-final class). Helpers must live in an `object` or be
  local to the body.

## E82. Three roles with one capture set: `.rd` for triggers and sources

`class Port[T] extends Mutable { def get(using Ctx): T; update def set(v: T)(using Ctx) }`,
`reaction(t1: Port[?]^, e1: Port[?]^)(body: Ctx ?->{t1.rd, e1} Unit)`.

- `in1.set(1)` with `in1` a trigger: "Reference `R.this.in1` is not included in the allowed capture
  set {R.this.in1.rd, R.this.out1}". Reading a trigger, writing an effect, reading an effect: OK.
- Same result with capture checking alone and with `separationChecking`.
- `out1.set(3)` in the constructor: "No given instance of type Ctx" (a typer error; it hides the
  capture errors of the file until it is fixed, as in E48).
- So: triggers and sources are read-only capabilities (`x.rd`), effects full capabilities. The
  difference between trigger and source is not a type matter: only the engine needs it, from the
  lists.

## E83. Child ports, parameters, inheritance

- A parent writes a child's input (`reaction(go, c.in)(c.in.set(...))`) and reads a child's output
  (`reaction1(c.out)(... c.out.get)`): paths `Parent.this.c.in` work.
- Writing a child's output that is only a trigger: "Reference `Parent.this.c.out` is not included
  in the allowed capture set {Parent.this.c.out.rd, Parent.this.local}".
- Class parameters and pure `val`s (`k`, `factor`) can be read in a body: no capture.
- Inheritance (feature 030): an inherited port is a path `B.this.out`; an undeclared write of it is
  rejected the same way.

## E84. State: captured by a reactor-wide `local` capability

- `class State[T](init: T, val scope: Local^) extends Mutable` fails: "Reference
  `State.this.scope` is not included in the allowed capture set {any} of the self type of class
  State" (a `Mutable` class is `Unscoped`), and the constructor result `^{any, local}` does not fit
  `State[T]^{local}`.
- Works: `State` as a plain class with a field `scope: Local^`; `state(v): State[T]^{local}`.
  A path `count` with type `State[Int]^{local}` subcaptures `{local}`, so every builder adds
  `local` to the allowed set: state needs no declaration (as in LF), and another reactor's state
  (`r.n`, captured by `r.local`) is rejected.

## E87. Capture-set parameters inferred from the arguments: unsound as a declaration

`def reactionL[T^, E^](ts: List[Port[?]^{T}], es: List[Port[?]^{E}])(body: Ctx ?->{T, E} Unit)`:
`reactionL(List(a, b), List(x))(y.set(a.get))` **compiles**. The capture-set variables are solved
with all constraints, including those of the body, so `E` widens to include `y`. Same lesson as
E25 for type parameters. With `{T.rd, E}` too.

## E88. Builder class with inferred capture-set parameters

`final class Builder[T^, E^](ts: List[Port[?]^{T}], ...)`, `def apply(body: Ctx ?->{T.rd, E} Unit)`:

- `List[Port[?]^{T}]` of a `Mutable` port: "capability `T` is not classified as trait Unscoped,
  therefore it cannot flow into capture set 's1 of Unscoped elements". Collections of `Mutable`
  capabilities need classifier bounds.
- `val bld = reaction(List(a, b), List(x)); bld(y.set(1))` is rejected, but the chained
  `reaction(...)(y.set(...))` is not reported: inference across the whole expression again.

## E89. Builder with explicit capture-set arguments from dependent parameters (the design)

```scala
final class Builder[C^]:
  def effects(e1: Port[?]^): Builder[{C, e1}]
  def apply(body: Ctx ?->{C} Unit): Unit
def reaction(t1: Port[?]^): Builder[{t1.rd}]
def reaction(t1: Port[?]^, t2: Port[?]^): Builder[{t1.rd, t2.rd}]
```

- `reaction(a, b).effects(x)(y.set(a.get))`: "Reference `R.this.y` is not included in the
  allowed capture set {R.this.a.rd, R.this.b.rd, R.this.x}"; also chained, no widening. The
  capture set is fixed by the result types of the earlier calls.
- Overloads grow linearly: one per arity for `reaction`, `uses` and `effects` (today's core has
  the same shape).

## E90. Separation checking, duplicates, `CanThrow`

With `separationChecking` and `saferExceptions`:

- Two reactions that write the same port (allowed in LF): accepted.
- `reaction(a, a)` (same capability twice in one call): "Separation failure: argument of type
  (R.this.a : Port[Int]^) to method reaction ... hides capabilities {R.this.a}. Some of these
  overlap with the captures of the second argument". A duplicate trigger is pointless, so this is
  harmless; a parameter type `^{any.rd}` would avoid it.
- `reaction(a).effects(a)(a.set(a.get + 1))` (self-scheduling, trigger and effect): accepted
  (separate calls).
- `Builder[C^, X]` with `.throws[X2]` and body `Ctx ?->{C} CanThrow[X] ?-> Unit`: `throw Boom()`
  needs `.throws[Boom]` ("The capability to throw exception Boom is missing"). Works with the
  capture set.

## E91. Error message of the current core DSL (for comparison)

Safe-mode snippet against `out/core/compile.dest/classes`:
`reaction(a).effects(x)(y.set(a.get))` gives two errors:

- "No given instance of type reactors.Ctx[Nothing] was found for parameter c of method get in
  class Port" (a spurious follow-up: the read is fine);
- "No given instance of type reactors.Ctx[(R.this.y : R.this.Out[Int]) & R.this.y.Group] was found
  for parameter c of method set in class Port".

The capability style gives one error that names the port and the declared set.

## E92. Banks, multiports, mutations

- A multiport or the ports of a bank as one `Mutable` capability (`Multi[T]` with
  `update def set(i, v)`) declared as a field: `reaction(outs).effects(sum)(... outs.get(0) ...)`
  works.
- A bank member's port `ws(0).out` (`ws: Vector[Worker^]`) is rejected: "Reference `any` is not
  included in the allowed capture set ... where: any is a root capability in the type of value
  ws". Correct, but the message does not name the port.
- Mutation builder with `MutCtx ?->{C} Unit`: a `create` method of the base class is rejected
  ("Reference `Top.this` is not included"): structural operations must be top-level or in an
  object (as core's `Mutation.create`). Ports of a reactor created in the body are local
  capabilities and need no declaration; `sum.set(1)` undeclared is rejected.

## E93. Prototype module: what `Mutable` forces

Building `CapReactor` (base class with element fields):

- A class with fields of type `X^` must extend a capability: "class CapReactor needs to extend
  Capability since it has fields `local`, `startup` with `any` in their types".
- `extends caps.SharedCapability` fails: "value startup's type ... is classified as
  scala.caps.Unscoped, but it is a field of class CapReactor which is classied as
  scala.caps.SharedCapability. Field classifiers have to conform". So `CapReactor extends
  caps.Mutable`, and `Local` must be `Mutable` too.
- Then `reaction` and `state` read `this.local` (exclusive): "Read-only method reaction accesses
  exclusive capability `CapReactor.this.local`; method reaction should be declared an update
  method". Fix: `protected update def reaction(...)`, `protected update def state(...)`.
- `child[R <: CapReactor](r: R): R` gives `R^{any.rd}` (read-only): the parent then cannot write
  the child's input ("Cannot call update method set of EchoDriver.this.e.in since the capture set
  {EchoDriver.this.e} of its prefix is read-only"). Fix: `child[R <: CapReactor](r: R^): R^{r}`.
- **Fields need explicit types when the class is used from another file**: "value out needs an
  explicit type because the inferred type does not conform to the type that is externally visible
  in other compilation units. Inferred type: Port[Int]^{any.rd}; Externally visible type:
  Port[Int]". Users write `val out: Port[Int]^ = output[Int]`, `val n: State[Int]^{local} =
  state(0)`, `val c: Child^ = child(Child())`. Inside one file inferred types compile.
- The engine stores bodies as pure `ReactionContext -> Unit`; the adapter needs
  `unsafeAssumePure` on `rc => body(using Ctx(rc))` (a port does nothing without a `Ctx`).
- Real error texts (from `CapCompileSuite`): undeclared read "Reference `R.this.b.rd` is not
  included in the allowed capture set {R.this.a.rd, R.this.local, R.this.x}"; method of `this`
  "Reference `R.this.rd` is not included ...". The expected type is printed as
  `(reactors.capports.Ctx{val rc: reactors.ReactionContext^}^) ?-> Unit` (noisy refinement, and
  the capture set of the arrow is not repeated).
- Safe mode: a snippet with `import language.experimental.safe` using `CapReactor`, ports, state
  and a child compiles (all entry points `@caps.assumeSafe`).

## E94. Compile-time cost

100 reactors, 2 reactions each, same shape in both styles (core: `val a = input[Int]`,
`reaction(a).effects(x){...}`; capports: explicit field types). scala-cli with `-O
-Yprofile-enabled -O -Vprofile`, CPU seconds summed over phases, two runs each:

| Style | Total CPU | typer | inlining |
|-------|-----------|-------|----------|
| core (`Ctx[E]` + `BodyCheck` macro) | 13.74 s, 15.78 s | 3.07, 3.88 | 3.57, 4.25 |
| capports (capture sets) | 11.73 s, 10.83 s | 3.43, 3.12 | 2.17, 2.17 |

The capability style is ~20% cheaper; the difference is the inlined `BodyCheck` macro, which the
capability style does not need for undeclared reads. Capture checking itself costs about the same
in both (both files are capture-checked). Noisy machine; treat as "not slower".

## E95. Run on the core engine

`capports.Run` (synchronous driver, fast mode, one enclave) runs `CapPipeline` (counter → doubler
→ printer): `main.p.line` = `got 2, got 4, got 6, got 8` at 0..3 ms; `EchoDriver` (child `Echo`
with a logical action of 1 ms and state): `main.e.out` = 11 at 1 ms, `main.result` = 1101.
`Assembly` levels follow the declarations (counter < doubler < printer). `./mill capports.test`:
14 tests, 0 failed.
