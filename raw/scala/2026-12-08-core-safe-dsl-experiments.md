# Core DSL as the safe DSL: experiments

> Source: first-hand compile experiments on scala-reactors (Scala 3.10.1, Mill 1.4.0), session log
> Collected: 2026-12-08
> Published: 2026-12-08

Context: the owner chose (2026-12-08) to move `BodyCheck` into the core builders, to make typed
effects the core API and to delete module `safe`; physical time opt-in; determinism errors without
an escape hatch; safe mode always on for generated LF code; the run-time checks stay as backstop.

Setup: `./mill -k __.compile + __.test.compile`; snippets compiled with
`dotty.tools.dotc.Driver` (`reactors.Compile`, test classpath in `COMPILE_CLASSPATH`, option
`-experimental`); quick probes with `scala-cli compile --server=false -S 3.10.1 -O -experimental
--extra-jars out/core/compile.dest/classes`.

## E25. Typed effects as a contravariant context

`trait Ctx[-E] extends caps.SharedCapability`. `effects(out, a)` gives a body
`Ctx[out.Key | a.Key] ?-> Unit`. Reads take `using Ctx[Nothing]` (every context conforms);
`out.set` takes `using Ctx[this.type & Group]`, so a declared group (multiport, bank, child) also
permits the write. An undeclared write: `No given instance of type reactors.Ctx[(out : ...)]`.

- `effects[E](es: E*)` with a type parameter mis-infers: the body's uses widen the union. Fixed
  with dependent overloads, one per arity 1..8: `effects(e1: EffectRef, e2: EffectRef):
  ReactionBuilder[E | e1.Key | e2.Key, K]`.
- `Selectable` refinements are not stable paths: `b(i).in` through a `Selectable` cannot be a
  singleton type prefix. Rejected; banks use `type Member` refinements instead
  (`Bank.apply(i): R { type Member = Bank.this.type }`).
- An explicit field type such as `val out: Output[Int]` loses the `Group` refinement; aliases
  `Reactor.In[T]`, `Out[T]`, `Multi[T]` keep it.
- Varargs effect lists (`effects(effs*)`) cannot be typed: `dynamicEffects(es*)` gives
  `Ctx[EffectRef]` and leaves the check to the engine.

## E26. Safe code against core: what is rejected

Snippet `import language.experimental.safe; import reactors.*; class Doubler extends Reactor: ...`
gave 8 errors before any annotation:

- `Cannot refer to class Reactor in package reactors from safe code since it is neither compiled
  in safe mode nor tagged with @assumedSafe`;
- the same for `given instance given_ValName in object ValName`, `value Zero in object Duration`,
  `method ms in the top-level definitions in package reactors`, `method tag in the top-level ...`.

## E27. Top-level definitions: compile their file in safe mode

`@caps.assumeSafe` targets classes and objects; a top-level `def` has no annotatable owner. Probe:
`lib/Top.scala` with `import language.experimental.safe` holding `def tick(using Ctx)` and
`extension (n: Int) def ms`; user safe code calls both: accepted. The only error was inside the
library file: `Cannot refer to method apply in object Dur` (the case class was annotated, its
synthetic companion was not). So core has `Dsl.scala` in safe mode with all top-level functions.

## E28. Companions need the annotation too

- Case class without an explicit companion: `Dur.apply` rejected. Fix: `@caps.assumeSafe object Dur`.
- Enum cases: `Cannot refer to value Crashed in object FaultKind` with only the enum annotated.
  Fix: `@caps.assumeSafe object FaultKind` (an explicit, empty companion).
- A class with default constructor arguments has a synthetic companion (default getters):
  `extends Federation(Coordination.Decentralized)` gave `Cannot refer to object Federation in
  object Federation`. Fix: `@caps.assumeSafe object Federation`.

## E29. `main(args: Array[String])` in safe mode

`LfMain.run(program(), config, args)`: `Found: Array[String]^{args.rd} Required: Array[String]^{}`,
"capability `args.rd` cannot flow into capture set {}". An `Array` is mutable under strict
mutability. Fix: `LfMain` takes `Seq[String]`; generated code passes `args.toList`.

## E30. `Vector` as an explicit type argument in safe mode

`val out = outputNamed[Vector[Int]]("out", "Vector[Int]")` in safe mode: `value out needs an
explicit type because it captures a root capability in its type reactors.Output[Vector[Int]{val
prefix1: Array[Object^{}]^}]`. `Vector`'s private array field shows up as a refinement. Same for
`stateNamed[Vector[...]]`, `actionNamed[Vector[...]]`, `superviseNamed(...).faults`
(`Action[Vector[Fault]]`), `state(Vector.empty[Int])` ("the inferred type does not conform").
`List` is not affected.

- Fix: an explicit field type (`val out: Out[Vector[Int]] = ...`) compiles. The generator emits an
  explicit type for every port, action, state and supervisor field.
- In a for-comprehension, `_ <- Mutation.traverse(freed)(...)` with `freed: Vector[Int]` gave
  `Found: (x$1: Vector[Unit]{val prefix1: Array[Object^'s1]^'s2}) ->'s3 Mutation[Unit]^<fluid>
  Required: Vector[Unit] -> Mutation[Unit]^<fluid>` ("capability `any` cannot flow"). Fix in LF:
  `removed *> (for ... yield ())`, no lambda over the `Vector` result.
- Looks like a compiler quirk (an immutable `Vector` should be pure); not reported upstream yet.

## E31. Type parameters shadow DSL aliases

LF `reactor R<In, Out>` (conformance `GenericParameterAsArgument.lf`) with `val in: In[In]`: "In
does not take type parameters". `this.In[In]` fails the same way: a type parameter of a trait is a
member, so `this.In` is the parameter. Fix: expand the alias when shadowed:
`reactors.Input[In] { type Group = Member }`.

## E32. `BodyCheck`: lambda parameters

`reaction(ws.ports(_.out)).effects(sum)(sum.set(ws.members.map(_.out.get).sum))` gave `undeclared
read: the reaction reads _$8.out`. `_$8` is `Synthetic` and not owned by a class, so `isBinding`
took it for an inliner proxy. Fix: a path whose head is a `Param` or a local (owner not a class)
is unknown at compile time; the engine checks it.

## E33. `BodyCheck` source text drops the lambda parameter

`BodyCheck.inspect` returns the body of a closure. For `pure(v => ...)` and `mutation(t)(v => ...)`
the source text lost `v =>` (002 `ReactionDeclared` and 027 export round trip failed). Fix: run
`BodyCheck.inspect` for the check only; keep `SourceText.ofValue(f)` for the text.

## Result

- `./mill core.test.testOnly reactors.CompileChecksSuite`: 28 of 28 (safe mode and cc-only
  snippets: accepted programs; rejected undeclared write, bank group, watchdog, var, shared
  mutable, println, leaks, Random, `Instant.now`, `Thread.sleep`, physical time, undeclared reads,
  foreign state).
- All 131 generated LF files compile in safe mode on both families.
- Full suite `./mill __.checkFormat + __.test` (with `CONFORMANCE_REFERENCE_UPDATE=1`): one failure
  left (023 expected an untyped `val sup = superviseNamed(`), fixed in the scenario.
