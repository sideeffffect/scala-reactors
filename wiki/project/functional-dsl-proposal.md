# Functional DSL and Model: Review and Proposal

> Sources: Project owner, 2026-12-22 (review request and the rule "functional core, no magic"); first-hand review of `modules/core/src/reactors/Model.scala`, `Context.scala`, `Engine.scala`, `Assembly.scala` and `modules/literature-zio/src/literature/relay/Relay.scala` at commit 3199e11, 2026-12-22
> Raw: none (code review and owner request)

## Overview

Status: **draft proposal, not decided, not implemented** (2026-12-22).

The owner asked for a critical review of the DSL and the model. The trigger was the statement
`reaction(dbl)(count.update(_ * 2))` in a class body: a `Unit`-looking expression whose only
purpose is a hidden side effect. The owner rule (now in `AGENTS.md`, "Functional core, no
magic"): build the model from plain Scala building blocks (immutable values, pattern matching,
classes, traits, objects, aggregation, inheritance, abstract members and overrides). `var`,
mutable collections, `null` and other side effects only in a small, well-scoped, argued place.

This article gives the findings, then a re-architecture: a reactor is an **immutable
definition** whose members are values; an **elaboration** turns the definition tree into an
immutable instance tree; only the scheduler kernel is mutable.

## Findings

### F1. Declarations are registration side effects

`reaction(dbl)(body)` returns a `Reaction`, and the class body discards it. The call chain:
`Reactor.reaction` → `ReactionBuilder.apply` → `register` → `Reactor.addReaction`, which does
`declBuf += Decl.ReactionDecl(r)` and `reactionCount += 1`
(`modules/core/src/reactors/Model.scala`, `Reactor.addReaction`, `Reactor.add`). The same holds
for `input`, `output`, `state`, `timer`, `child`, `bank`, `connect`, `mode`, `param`, `method`,
`preamble`: every one appends to the mutable `declBuf`.

Consequences:

- The reactor's content is not visible as a value. A reader must know that each statement
  mutates the enclosing object.
- **Reaction priority is call order.** `SwappedX` in the relay example differs from `X` only in
  the order of two side-effecting statements. The semantics hide in evaluation order.
- Nothing stops a call outside the constructor except a run-time check (`checkOpen`,
  `sealedFlag`, `ReactorError("... is already assembled")`).

### F2. Mutable builders after registration

`reaction(...)(...).deadline(d)(handler)`, `.tardy(...)`, `.deadlineFault(d)` and
`.withLfSource(...)` mutate an already registered `Reaction` (`var dl`, `var dlFault`,
`var td`) and return `this`. This is the builder anti-pattern: a value that changes after it
was handed out.

### F3. Dynamic scope through a `var`

`inMode(m) { ... }` sets `var currentMode`, runs the block, and resets it in `finally`. Every
builder reads `currentMode`. Which mode an element belongs to depends on the call stack, not on
the element.

### F4. Instance placement stored in the definition

`Reactor` has 12 `var`s: `instName`, `parentRef`, `parentModeRef`, `bankIdx`, `enclaveFlag`,
`federateRef`, `maxwaitOpt`, `currentMode`, `sealedFlag`, `declaredDecls`, `structureLogRef`
(a `null`-initialized lazy cache under `synchronized`), `reactionCount`; plus the mutable
`declBuf` and the `IdentityHashMap` `sources` side table. `Supervisor` has `var added`.
`Reaction` has `var dl`, `var dlFault`, `var td`.

Most of them say **where an instance sits** (parent, name, bank index, mode of the parent,
enclave, federate). That is not a property of a reactor definition. It is a property of a
position in the program tree. Putting it in the object forces `adopt` ("already has a parent"),
`detach`, `markFederate`, and makes one reactor object unusable in two places.

### F5. Undo machinery exists only because the structure is mutable

Mutations and supervision change `declBuf` in place. To undo, the code needs `seal`,
`declaredDecls`, `restoreDeclared`, `snapshotDecls`, `restoreDecls`, `detach`, `adoptDynamic`,
`removeChild`, `removeConnections`, `addConnectionDynamic`, `Supervisor.setDynamicChildren`.
With an immutable structure, "undo a rejected mutation" is "keep the old value", and "restart
restores the declared structure" is "elaborate the definition again".

### F6. The pure form is "primary" only on paper

The owner answer of 2026-12-02 ([Design Options](scala-design-options.md)) made the pure
reaction form primary. In the code, `reaction(` occurs 531 times and `.pure` 6 times. The
imperative form `ReactionContext ?=> Unit` (`out.set`, `count.update`) is the de-facto
standard, including in the hand-written literature examples.

### F7. The engine is mutable, and that is mostly fine

`Engine.scala` has 67 `var`s and 51 uses of mutable collections; `LevelPool.scala` 11 `var`s and
11 `null`s. This is the scheduler kernel: per-tag hot loop, event queue, level pool. It is the
kind of place where the rule allows mutation. What is missing: a stated argument per mutable
class, a guarantee that no mutable state leaks across the kernel API, and a benchmark that
backs the claim. `Assembly.scala` and `Dag.scala` run once per assembly; their `var`s and
buffers are not hot and can become folds.

## Proposal

### P1. A reactor is an immutable definition with abstract members

Elements are plain values. A `val` creates a value and registers nothing. The reactor exposes
its content by **overriding members** of the base trait. Order inside a `Vector` is explicit
and is the semantics (reaction priority, connection order).

```scala
trait Reactor:
  def inputs: Vector[InputSet[?]] = Vector.empty
  def outputs: Vector[OutputSet[?]] = Vector.empty
  def states: Vector[State[?]] = Vector.empty
  def timers: Vector[Timer] = Vector.empty
  def actions: Vector[Action[?]] = Vector.empty
  def watchdogs: Vector[Watchdog] = Vector.empty
  def modes: Vector[Mode] = Vector.empty
  def children: Vector[Child] = Vector.empty
  def connections: Vector[Connection] = Vector.empty
  def reactions: Vector[Reaction] = Vector.empty
  def supervisors: Vector[Supervisor] = Vector.empty
```

The relay example becomes:

```scala
class X extends Reactor:
  val dbl = Input[Unit]
  val inc = Input[Int]
  val log = Output[Int]
  val count = State(1)

  override def inputs = Vector(dbl, inc)
  override def outputs = Vector(log)
  override def states = Vector(count)
  override def reactions = Vector(
    Reaction(on = Vector(dbl)) { v => count := v(count) * 2 },
    Reaction(on = Vector(inc), effects = Vector(log)) { v =>
      val c = v(count) + v.get(inc)
      (count := c) ++ (log := c)
    }
  )

/** Inheritance (LF `extends`): the order of the Vector is the priority, so this is visible. */
final class Reversed extends X:
  override def reactions = super.reactions.reverse

final class Composite extends Reactor:
  val x = X()
  val r = Relay()
  val y = Y()
  override def children = Children(x, r, y)
  override def connections = Vector(y.dbl ~> r.in, r.out ~> x.dbl, y.inc ~> x.inc)
```

Rules:

- Names come from compile time, as today: `ValName` for `val dbl = Input[Unit]`, and an inline
  `Children(x, r, y)` that reads the argument identifiers (decision D2). Both are compile-time
  facts, not run-time effects.
- Elements carry no owner, parent or path. Identity is the object; elaboration (P3) maps each
  object to its path.
- Members are `def`s, so `super.reactions` works for LF `extends` (Scala forbids `super` on a
  `val`). Elaboration reads each member **once** and keeps the result, so identity is stable.
- Every option is a field with a default: `Reaction(on, uses, effects, label, mode, deadline,
  tardy)(body)`, `Connection(from, to, after, physical, iterated, allow)`, `Child(reactor,
  enclave, maxwait)`. `~>` and `.after(d)` are `copy` on an immutable case class. No method
  returns a mutated `this`.
- Modes are values and an element names its mode: `Reaction(..., mode = Some(off))`. No
  `inMode` scope. One flat `reactions` vector keeps the priority between modal and non-modal
  reactions, as LF's lexical order does.
- LF parameters: a `case class` reactor gets them from its constructor (`productElementNames`);
  defaults' source text via an inline helper. `method` and `preamble` (export only) become a
  member `lfExtras: Vector[LfExtra]`.
- Enable `-Wsafe-init`. Under `-Werror` it rejects a member that reads a `val` before it is
  initialized, the classic risk of this style.

### P2. Reaction bodies are pure functions

The default body is `View => Effects`: it reads a snapshot and returns data (`port := v`,
`state := v`, `action.scheduled(v)`, `mode.reset`, `Effects.stop`). This form exists already
(`Body.Pure`); P2 makes it the only form in examples, docs and generated code. The engine
interprets `Effects`; the runtime check "only declared effects" stays.

`ReactionContext ?=> Unit` stays only as an argued escape hatch for real side effects that
cannot be data: `sleep`, handing a `PhysicalHandle` to another thread, physical-time loops.
Its name says so (for example `Reaction.withContext`). Reading `physicalTime` moves into `View`.

### P3. Elaboration: definition tree to immutable instance tree

A pure function `Elaborate(main: Reactor): Either[AssemblyError, Instance]` walks the
definitions once and builds an immutable tree:

```scala
final case class Instance(
    path: Path,                 // main.x, main.b[2], ...
    definition: Reactor,
    placement: Placement,       // bank index, parent mode, enclave, maxwait, federate
    children: Vector[Instance],
    connections: Vector[Connection]
)
```

It replaces `adopt`, `instName`, `parentRef`, `bankIdx`, `markFederate`, `seal`. Using one
reactor object at two places is an elaboration error (a value, not an exception from
`adopt`). `Assembly` consumes `Instance`, not `Reactor`.

### P4. Mutations and supervision return new structure

A mutation already returns a pure `Mutation` value. Applying it becomes
`Instance => Either[Rejected, Instance]`. A rejected mutation keeps the old `Instance`. A
supervisor restart elaborates the child definition again. `restoreDeclared`, `snapshotDecls`,
`restoreDecls`, `detach`, `adoptDynamic`, `removeChild`, `removeConnections`,
`Supervisor.added` disappear. The incremental level update
([Mutations](../reactors/mutations.md)) keeps working on the `Instance` diff.

### P5. The kernel is the one mutable place, and it says why

`Engine` (`Scheduler`, `Buffer`, `Coordinator`), `LevelPool` and the transports keep their
mutable state. Each mutable class gets a header comment with the argument and the benchmark
(`bench`, JMH) that backs it. No mutable object crosses the kernel API: drivers see `Instance`,
`Assembly`, `Effects`, traces. `Assembly` and `Dag` (one-time work) move to folds and immutable
maps unless a benchmark says otherwise.

## Migration (stack of PRs)

Each step keeps `./mill __.test` green on both families and the features suites.

1. New immutable element and `Reaction` case classes, `Instance` and `Elaborate`, next to the
   current model. Adapter: the old `Reactor.decls` converts to the new definition, so the engine
   moves to `Instance` first.
2. Mutations and supervision on `Instance` (P4). Remove the undo machinery.
3. `ScalaGenerator` emits the new DSL (generated examples move without hand edits).
4. Hand-written code: about 465 `extends Reactor` and 531 `reaction(` sites (tests, feature
   steps, literature, bench). Mechanical, module by module; a rewrite script is worth it.
5. Remove the registration API, `ReactionBuilder`, `MutationBuilder`, `inMode`, the `var`s of
   `Reactor`, `Reaction`, `Supervisor`. Update [Runtime Implementation](runtime-implementation.md),
   [LF Tools](lf-tools.md) and [Literature Examples](literature-examples.md).

The DSL is not a feature (no Allium spec); feature semantics do not change. Step definitions in
`modules/features/test/src/reactors/features/steps/` change with step 4.

## Open decisions for the owner

- **D1. Element lists.** (a) Explicit `override def inputs = Vector(...)` per kind; elaboration
  fails if a reaction or connection uses an element that is not listed. (b) A compile-time
  macro that collects the `val`s of element types. Recommendation: (a), explicit and checked.
- **D2. Child names.** (a) `Children(x, r, y)`, an inline helper that reads the identifiers.
  (b) `val x = Child(X())` with access `x.reactor.dbl`. Recommendation: (a), keeps `x.dbl` typed.
- **D3. LF target code.** If pure bodies are the default, LF `{= ... =}` bodies in the Scala
  target are pure too, and the 132 `.lf` files in `modules/examples-common/lf` change.
  Alternative: keep imperative bodies for LF code only, behind the escape hatch.
- **D4. State shape.** Per-variable `State[T]` handles (maps 1:1 to LF state variables and
  `reset`) or one immutable `S` per reactor (Elm style, harder LF export). Recommendation:
  per-variable handles.
- **D5. Typed effects.** Make "write only declared effects" a compile-time check (the capture
  checking research on branch `cc/ports-as-capabilities`) or keep the run-time check.
  Recommendation: run-time check now, types later as a separate layer.

## See Also

- [Runtime Implementation](runtime-implementation.md): the DSL as built today
- [Scala 3 Reactor Runtime: Design Options](scala-design-options.md): option C (pure reactions)
- [Scala 3 Features for a Reactor DSL](../scala/scala3-features-for-reactor-dsl.md)
- [Mutations in the Scala Runtime](../reactors/mutations.md)
- [Literature Examples](literature-examples.md): the relay example that triggered the review
