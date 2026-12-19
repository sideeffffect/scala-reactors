# Inheritance

`reactor A extends B, C` gives `A` every member of `B` and `C`: parameters, ports, state, timers,
actions, contained instances, connections, reactions, methods and reactor-level preambles. The
classes come in a fixed order, the **chain**; reactions run in chain order.

| Artefact | Path |
|---|---|
| Spec | [`specs/030-inheritance.allium`](../../specs/030-inheritance.allium) |
| Scenarios | [`features/030-inheritance/`](../../features/030-inheritance/) |
| Code | `modules/lf/src/reactors/tools/Elaborator.scala` (`linearize`), `ScalaGenerator.scala` (`reactor`, `allParams`, `directBases`), `Validator.scala` (`checkReactor`: name conflicts over the chain); programs `modules/examples-common/lf/inheritance/`, `conformance/*Inherit*.lf` |
| Wiki | [Lingua Franca](../../wiki/reactors/lingua-franca.md), [LF Tools](../../wiki/project/lf-tools.md) |

## The chain

```mermaid
flowchart BT
  D["D<br/>input d, state s"] --> B["B extends D<br/>input b"]
  D --> C["C extends D<br/>input c"]
  B --> A["A extends B, C<br/>input a, output out"]
  C --> A
```

The chain of `A` is **D, B, C, A**: the chains of the bases in declaration order, each class once,
then the class. This is upstream `ASTUtils.superClasses` ("deepest-first order ... [D, B, C, A].
Duplicates are removed"). Members of an instance are the members of the chain in that order, so
`A` has the ports `d, b, c, a, out` and one state variable `s`.

## How the Scala target represents it

Each class is a trait `X.Body` that mixes in the traits of its bases; the class is
`class X(params) extends Reactor, X.Body`. Scala initialises the traits of a class in reverse
linearization order, which for `A.Body extends Reactor, B.Body, C.Body` is `Reactor, D, B, C, A`:
the LF chain. A trait that two bases mix in (`D.Body`) is initialised once.

```scala
object D:
  trait Body extends Reactor:
    val d: Input[Int]^ = input[Int]
    val s: State.Of[Int, this.type]^ = state(0)
object B:
  trait Body extends Reactor, D.Body:
    val b: Input[Int]^ = input[Int]
object C:
  trait Body extends Reactor, D.Body:
    val c: Input[Int]^ = input[Int]
object A:
  trait Body extends Reactor, B.Body, C.Body:
    val a: Input[Int]^ = input[Int]
    val out: Output[Int]^ = output[Int]
class A() extends Reactor, A.Body // ports d, b, c, a, out; one state s
```

A preamble in a reactor body is emitted into the trait, so the subclasses see its definitions.
Parameters become class parameters of every class in the chain; a trait declares them abstract.

## Rules

- **ChainLinearized**: the chain as above, for a class without a cycle whose bases are defined.
- **InheritanceRejected**: `A extends B`, `B extends A` (or `A extends A`) gives "cyclic
  inheritance through A"; an undefined base gives "unknown base class X".
- **MembersInherited**: an instance has the members of its whole chain. Shown end to end
  (LF -> Scala at build time -> run on the family): a subclass of an imported class
  (`inheritance/ImportedBase.lf`), an inherited preamble (`inheritance/PreambleInherited.lf`),
  and the oracle programs `InheritanceAction`, `InheritedInstance`, `InheritedParameter`,
  `InheritedWidth`, `CompositionInheritance`.
- **BaseReactionsFirst**: reactions in chain order, each class's in source order. At one tag the
  subclass's reaction sees what the base's wrote (`InheritedReaction.lf`, from the Rust tests).
- **RepeatedBaseOnce**: in a diamond the base's members and reactions exist once
  (`DiamondOrder.lf` gives `DBCA`; `RepeatedInheritance.lf`).
- **InheritedDeadlineHolds**: a base reaction's deadline and handler apply to the subclass
  (`InheritedDeadline.lf`: 1 ms deadline after 5 ms of work runs the handler; 10 s runs the body).
- **NameConflictRejected**: a port, state variable, timer, action or instance of a base that the
  subclass declares again is an error: `Cannot extend A due to the following conflicts: x.`
  (upstream message).
- **RedeclaredParameterOverrides**: see the deviations.

```mermaid
sequenceDiagram
  participant M as main
  participant A as B: reaction of A
  participant B as B: own reaction
  M->>A: a = 3, b = 2 at (0, 0)
  A->>A: out = 3
  A->>B: same tag, next reaction
  B->>B: reads out = 3, writes out = 5
```

## Invariants

- **ChainEndsWithClassOnce**: checked for every class of every LF file in
  `modules/examples-common/lf/` (more than 100 files).
- **OracleProgramsRun**: the inheritance programs run without a fault on each family; feature 028
  also compares the conformance ones with their reference traces on both families.

## Deviations from upstream

- **Redeclared parameters.** `reactor B(p: Int = 2) extends A` with `A(p: Int = 1)` gives `B` one
  parameter `p` with the default 2 (position of the base's, type and default of the subclass).
  Upstream collects both declarations (`ASTUtils.allParameters`) and the C generator emits two
  struct fields of one name. A Scala class cannot have two parameters of one name, and an override
  is the natural reading.
- **Conflict check.** Upstream checks conflicts between a base and a subclass only for ports,
  actions and timers ("Cannot extend X due to the following conflicts"), and lets a subclass timer
  of a base timer's name pass. This project checks all named members of the chain (also state,
  instances and a repeated timer name), with the same message: a repeated state variable or timer
  gives two struct fields of one name, which no C compiler accepts, and a Scala class cannot have
  two members of one name.
- **Messages.** Upstream reports one message for both causes ("Problem with superclasses: Either
  they form a cycle or are not defined"); this project names the cause.
