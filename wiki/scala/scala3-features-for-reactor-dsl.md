# Scala 3 Features for a Reactor DSL

> Sources: Scala 3 Reference (scala/scala3 main, release 3.10.1), Unknown; first-hand compile experiments with Scala 3.10.1, 2026-12-02; structural-state prototypes and JMH run, 2026-12-22; `Precise` and variance experiments, 2026-12-08
> Raw: [Context functions](../../raw/scala/scala3-ref-context-functions.md); [Match types](../../raw/scala/scala3-ref-match-types.md); [Opaque types](../../raw/scala/scala3-ref-opaques.md); [Named tuples](../../raw/scala/scala3-ref-named-tuples.md); [Inline](../../raw/scala/scala3-ref-inline.md); [Macros](../../raw/scala/scala3-ref-macros.md); [Capture checking overview](../../raw/scala/scala3-ref-capture-checking-overview.md); [Stateful capabilities](../../raw/scala/scala3-ref-capture-checking-mutability.md); [Separation checking](../../raw/scala/scala3-ref-capture-checking-separation-checking.md); [Classifiers](../../raw/scala/scala3-ref-capture-checking-classifiers.md); [How to use cc](../../raw/scala/scala3-ref-capture-checking-how-to-use.md); [-experimental flag](../../raw/scala/scala3-ref-experimental-flag.md); [Structural types](../../raw/scala/scala3-ref-structural-types.md)

## Overview

Scala 3 has features that map well onto LF concepts: **opaque types** for `Tag`, `Instant`,
`Duration` (zero cost); **match types + `Tuple.Map`** to turn a tuple of declared ports into a
tuple of typed handles; **named tuples** (stable since 3.7) for readable handle access;
**context functions** (`ReactionContext ?=> ...`) for implicit access to the current tag inside a
reaction body (the project used them for imperative bodies until 2026-12-29; bodies are now pure
functions `(S, View) => (S, Effects)`, see
[Functional DSL and Model](../project/functional-dsl-proposal.md)); **capture checking** (experimental) to stop a reaction from leaking a write handle
outside its invocation; **inline/macros** to inspect reaction bodies at compile time. The handle
encoding and the capture-checking leak test were compiled with Scala 3.10.1 and the project's
flags (`-Wunused:all -Werror`).

## Opaque Types for Time

```scala
object time:
  opaque type Duration = Long // nanoseconds
  opaque type Instant  = Long // nanoseconds since start
  extension (i: Instant) def +(d: Duration): Instant = i + d
  final case class Tag(time: Instant, microstep: Int)
  object Tag:
    given Ordering[Tag] = Ordering.by(t => (t.time, t.microstep))
```

- Outside `object time`, `Instant` and `Duration` are distinct types. No boxing for plain
  values; boxing still happens in generic containers.
- LF uses 64-bit nanoseconds for time and a 32-bit unsigned microstep (per
  [logical time](../determinism/logical-time.md#representation-in-lingua-franca), citing Lohstroh et
  al. 2023 and TECS 2024). `Long` + `Int`
  fits, with care for the unsigned range.

## Typed Ports to Typed Handles (match types)

A reaction declares triggers/uses/effects. The body must get **handles** only for what it
declared. A match type computes the handle type from the port type:

```scala
type Handle[P] = P match
  case InPort[a]        => Read[a]
  case OutPort[a]       => Write[a]
  case LogicalAction[a] => Schedule[a]

protected final def reaction[T <: Tuple, E <: Tuple](triggers: T, effects: E)(
    body: ReactionContext ?=> (Tuple.Map[T, Handle], Tuple.Map[E, Handle]) => Unit
): Unit
```

Use:

```scala
reaction(Tuple1(in), (out, log)) { (trig, eff) =>
  val (o, l) = eff               // o: Write[Int], l: Write[String]
  trig.head.get.foreach(x => o.set(x * 2))
}
```

- `OutPort` has no `set` method. Only `Write` has it. So a body cannot write to an undeclared
  port, unless it captures a handle from elsewhere (see capture checking below).
- The runtime builds handle tuples with `productIterator` and one `asInstanceOf` inside the
  library. The user code is fully typed.
- Gotcha: a 1-tuple needs `Tuple1(in)`. Named tuples avoid this.

## Named Tuples (stable since Scala 3.7)

```scala
this.reactionN((in = in), (out = out, log = log)) { (t, e) =>
  t.in.get.foreach { x => e.out.set(x * 2); e.log.set(s"at $logicalTime got $x") }
}
```

- Signature uses `NamedTuple.NamedTuple[N, Tuple.Map[V, Handle]]`; `N` is the tuple of name
  singleton types. Compiled with 3.10.1.
- Names are erased; a named tuple has the same runtime representation as a tuple.
- Gotcha seen: an **extension method** called inside a class body needs `this.` prefix
  (`this.reactionN(...)`); without it the compiler tries to pass the first argument as the
  receiver. A real API should define the method as a member.

## More Compile Gotchas (Scala 3.10.1)

- A custom `apply` in a case-class companion with the same erased signature as the synthetic
  `apply` gives "Conflicting definitions". Use another name (`of`).
- With inferred type arguments, a lambda parameter typed by `Tuple.Map[T, F]` with a match type
  `F` did not reduce inside a pattern match: `ins.head match { case Some(x) => x * 2 }` typed
  `x` as `Any`. Member calls (`ins.head.map(_ * 2)`) worked. Explicit type arguments also work.
- `-Wunused:all` + `-Werror` rejects unused explicit parameters, also in sketches.
- A concrete type member cannot be overridden: `class X { type S = (count: Int) }`,
  `class Y extends X { override type S = (count: Int, extra: Int) }` gives "type S ... has
  incompatible type". Keep `type S` abstract with an upper bound in every inheritable trait;
  bounds from several bases intersect (diamonds work); only the final class fixes `S`.
- An F-bounded abstract member works (`type S <: Rec { def withCount(c: Int): S }`), but the
  same refinement as a concrete alias (`type S = Rec { ...: S }`) is an "illegal cyclic type
  reference". A final class may leave `S` abstract.
- A refinement cannot name itself: `Rec { self => ... }` does not parse, and `this.type` in a
  refinement is "self reference in refinement is deprecated" (an error under `-Werror`). So an
  F-bounded structural type has no concrete name; only an abstract type member can stand for it.
- Named tuples cannot meet a refinement with methods (`withX`), so they cannot serve as an
  updatable structural state.

## Structural Types: `Selectable` vs `reflectiveSelectable`

A custom `Selectable` (immutable `Map` with `selectDynamic`, and `applyDynamic` for `withX`
updates) cost 31.4 ± 2.9 ns per read-and-update. `scala.reflect.Selectable.reflectiveSelectable`
on a case class that conforms structurally cost 1277.6 ± 106.9 ns (Java reflection per call).
A nominal trait plus a case class cost 7.0 ± 0.3 ns. Setup and use:
[Functional DSL and Model](../project/functional-dsl-proposal.md), section P2.
- Type inference widens a type variable instantiated from a lower bound: singletons (`out.type`
  becomes `Port[Int]`) and unions (to their join). Fix: the context bound `[X: scala.Precise]`
  (experimental; needs `import language.experimental.modularity`, else "Illegal context bound:
  Precise does not take type parameters"). Was used by `Mutation.effects[K: Precise]` in the first mutation API (2026-12-08).

## Context Functions for Reaction Bodies

`ReactionContext ?=> A` is a function type whose parameter is passed implicitly. Inside the body,
helpers like `def logicalTime(using ctx: ReactionContext): Tag` work without naming the context.
This also restricts helpers to reaction scope: code outside a reaction has no
`ReactionContext` and cannot call them. (It can still capture and leak one; capture checking
closes that hole.)

## Capture Checking (experimental)

> Update 2026-12-07: safe mode (`import language.experimental.safe`, since 3.8.3) builds on capture
> checking; reach capabilities `x*` and `@use` are gone (3.10.0). Current status and experiments:
> [Safe Mode and Capture Checking](safe-mode-and-capture-checking.md); application to this library:
> [Safe Scala for scala-reactors](../project/safe-scala-for-reactors.md).

- Enable with `import language.experimental.captureChecking`. On a stable compiler the file must
  be in experimental scope: compile with `-experimental` (it adds `@experimental` to all
  top-level definitions, so dependents also must be experimental).
- `A^{c}` = value of type `A` that may capture capability `c`. `A^` = may capture anything
  (`A^{any}`). `A -> B` is a pure function; `A => B` = `A ->{any} B`.
- A class becomes a capability by extending `caps.SharedCapability` or `caps.ExclusiveCapability`.
  Mutable state: trait `Stateful` + `update def` methods; `Mutable` = `Stateful` + `Unscoped`.
  Note: the overview page and the mutability page disagree in places (`Mutable` vs `Stateful`);
  the docs are in flux.
- Separation checking (`language.experimental.separationChecking`) adds Rust-like alias control
  (`consume` parameters, read-only `.rd` capabilities). The overview says separation checking "is still a bit more fluid" than capture checking.

Experiment (Scala 3.10.1, `-experimental`): a write handle as an exclusive capability, scoped to
one reaction invocation.

```scala
final class Write[A](sink: A => Unit) extends ExclusiveCapability:
  def set(a: A): Unit = sink(a)
def invoke[A, R](sink: A => Unit)(body: Write[A]^ => R): R = body(Write[A](sink))

invoke[Int, Int](println) { w => w.set(1); 42 }                 // compiles
invoke[Int, () => Unit](println) { w => () => w.set(1) }       // rejected
```

Error for the leak: "Reference `w` is not included in the allowed capture set {any} of an
enclosing function literal with expected type () => Unit." So cc can enforce the LF rule "a
reaction writes only to its declared effects, and only during its own execution" at compile
time. Cost: experimental flag spreads to all users of the library.

## Inline and Macros

- `inline def` + `compiletime.erasedValue`, `constValue`, `summonInline` give type-level loops
  over tuples without reflection.
- Quoted macros (`'{...}`, `${...}`) can inspect the typed tree of a reaction body. A macro could
  check that a body only touches declared ports, or extract the dependency graph at compile time
  (conjecture; not tried). Quote pattern matching supports this kind of analysis.
- Limit (reference, "Staged Classes"): a quoted class is local; "its type cannot escape the
  enclosing quote". Callers see it only through a known interface. So a (non-annotation) macro
  cannot generate typed port fields that user code can name; the user writes the fields.
- `scala.quoted.staging` allows **run-time** multi-stage programming: generate and compile code
  for a specific reactor graph at startup (conjecture: a JIT-like fast path for a fixed
  topology; heavy dependency on the compiler at run time).

## See Also

- [Scala design options](../project/scala-design-options.md)
- [Reactor model](../reactors/reactor-model.md)
- [Logical time](../determinism/logical-time.md)
- [Scala project setup](project-setup.md)
- [JVM reactor landscape](jvm-reactor-landscape.md)
- [Safe Mode and Capture Checking](safe-mode-and-capture-checking.md)
