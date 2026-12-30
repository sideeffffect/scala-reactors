# Functional DSL and Model: Review and Proposal

> Sources: Project owner, 2026-12-22 (review request, the rule "functional core, no magic", interview answers); first-hand review of `modules/core/src/reactors/Model.scala`, `Context.scala`, `Engine.scala`, `Assembly.scala` and `modules/literature-zio/src/literature/relay/Relay.scala` at commit 3199e11, 2026-12-22; prototypes and JMH benchmark run with scala-cli, 2026-12-22
> Raw: none (code review and owner request)

## Overview

Decision record: ADR [0004 Define reactors as immutable values](../../docs/adr/0004-define-reactors-as-immutable-values.md).

Status note (2026-12-30): the arguments form `Reaction[S](on = ..., effects = ...)`, `Reaction.mutation`,
`Reaction.declared` and `Watchdog.onExpiry` is **replaced by the typed builder** on PR
https://github.com/sideeffffect/scala-reactors/pull/8 and removed from `Model.scala`
([Functional Capability Layer](functional-capability-layer.md)). The text below is the record of
2026-12-29 and is not rewritten.

Status: **implemented (2026-12-29) in every module** on branch `feat/functional-dsl` (PR
https://github.com/sideeffffect/scala-reactors/pull/10); owner decisions of 2026-12-22 (see
"Owner decisions"). How the old API maps to the new one: [Migration Guide](functional-dsl-migration.md).
The findings below describe the old DSL (commit 3199e11) and stay as the record of why.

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
and is the semantics (reaction priority, connection order). Every element kind has an explicit
list (owner decision D1): elaboration fails if a reaction or connection uses an element that is
not listed.

```scala
trait Reactor:
  type S <: Rec                      // state, see P2; stateless default: Rec.of[Rec]()
  def initial: S
  def inputs: Vector[InputSet[?]] = Vector.empty
  def outputs: Vector[OutputSet[?]] = Vector.empty
  def timers: Vector[Timer] = Vector.empty
  def actions: Vector[Action[?]] = Vector.empty
  def watchdogs: Vector[Watchdog] = Vector.empty
  def modes: Vector[Mode[S]] = Vector.empty
  def children: Vector[Child[?]] = Vector.empty
  def connections: Vector[Connection] = Vector.empty
  def reactions: Vector[Reaction[S]] = Vector.empty
  def supervisors: Vector[Supervisor] = Vector.empty
```

The relay example becomes:

```scala
object X:
  type Shape[S] = Rec { val count: Int; def withCount(c: Int): S }

class X extends Reactor:
  type S <: X.Shape[S]
  def initial: S = Rec.of[S](count = 1)
  val dbl = Input[Unit]
  val inc = Input[Int]
  val log = Output[Int]

  override def inputs = Vector(dbl, inc)
  override def outputs = Vector(log)
  override def reactions = Vector(
    Reaction(on = Vector(dbl)) { (s, v) => (s.withCount(s.count * 2), Effects.none) },
    Reaction(on = Vector(inc), effects = Vector(log)) { (s, v) =>
      val c = s.count + v.get(inc)
      (s.withCount(c), log := c)
    }
  )

final class Composite extends Reactor:
  type S = Rec
  def initial = Rec.of[Rec]()
  val x = Child(X())
  val r = Child(Relay())
  val y = Child(Y())
  override def children = Vector(x, r, y)
  override def connections = Vector(y(_.dbl) ~> r(_.in), r(_.out) ~> x(_.dbl), y(_.inc) ~> x(_.inc))
```

Rules:

- Names come from compile time, as today: `ValName` for `val dbl = Input[Unit]` and for
  `val x = Child(X())` (owner decision D2). `x(_.dbl)` selects a typed port of the child and
  builds the path `x.dbl`. Nothing registers at run time.
- Elements carry no owner, parent or path. Identity is the object; elaboration (P4) maps each
  object to its path.
- Members are `def`s, so `super.reactions` works for LF `extends` (Scala forbids `super` on a
  `val`). Elaboration reads each member **once** and keeps the result, so identity is stable.
- Every option is a field with a default: `Reaction(on, uses, effects, label, mode, deadline,
  tardy)(body)`, `Connection(from, to, after, physical, iterated, allow)`, `Child(reactor,
  enclave, maxwait)`. `~>` and `.after(d)` are `copy` on an immutable case class. No method
  returns a mutated `this`.
- Modes are values and an element names its mode: `Reaction(..., mode = Some(off))`. No
  `inMode` scope. One flat `reactions` vector keeps the priority between modal and non-modal
  reactions, as LF's lexical order does. A mode carries `onReset: S => S` (default identity),
  built from LF `reset state` (owner decision).
- LF parameters: constructor parameters of a `case class` reactor (`productElementNames`);
  defaults' source text via an inline helper. `method` and `preamble` (export only) become a
  member `lfExtras: Vector[LfExtra]`.
- Enable `-Wsafe-init`. Under `-Werror` it rejects a member that reads a `val` before it is
  initialized, the classic risk of this style.

### P2. State: one immutable structural record per reactor

Owner decision D4: one state value `S` per reactor, not per-variable handles. A reaction body is
`(S, View) => (S, Effects)`.

Two facts shaped the design (both checked with Scala 3.10.1):

- Scala forbids overriding a concrete type member: `class X { type S = (count: Int) }` then
  `class Y extends X { override type S = (count: Int, extra: Int) }` fails with "type S ...
  has incompatible type". So no class may fix `S` if a subclass adds state.
- The LF generator maps LF inheritance (multiple, with diamonds) to `X.Body` traits
  ([LF Tools](lf-tools.md), "Classes as traits"). A prefix projection of one tuple cannot
  serve a diamond `D extends B, C`: C's fields are not a prefix.

Design: each `Body` trait keeps `type S` **abstract with an upper bound**: a structural shape
of the fields it needs, each with a pure `withX` updater. Bounds of several bases intersect.
Only the final class fixes or further bounds `S`. Parent reactions run unchanged on the larger
state: there is no projection code (owner chose "automatic projection"; the bound gives it).

```scala
final class Rec(private val fields: Map[String, Any]) extends Selectable:
  def selectDynamic(name: String): Any = fields(name)
  def applyDynamic(name: String)(args: Any*): Any =        // withCount(v) updates "count"
    val f = name.substring(4)
    new Rec(fields.updated(Character.toLowerCase(f.charAt(0)).toString + f.substring(1), args.head))

object A:
  type Shape[S] = Rec { val count: Int; def withCount(c: Int): S }
  trait Body extends Reactor:
    type S <: Shape[S]
object B:
  type Shape[S] = Rec { val b: Long; def withB(b: Long): S }
  trait Body extends A.Body:
    type S <: A.Shape[S] & Shape[S]
final class D extends B.Body, C.Body:                       // diamond
  type S <: A.Shape[S] & B.Shape[S] & C.Shape[S]
  def initial: S = Rec.of[S](count = 0, b = 0L, c = "")
```

- `Rec.of[S](...)`: an inline macro checks the named arguments against the refinement of `S`
  (names, types, none missing) at compile time and hides the one cast (owner decision).
- Named tuples were the first choice; they cannot carry `withX` members, so they cannot meet
  the bounds.
- The prototype (`-Werror -Wsafe-init`) ran the diamond: A's reaction once, then B's and C's;
  final state `count = 1, b = 1, c = "1"`.

Benchmark (owner asked to compare `Selectable` and `reflectiveSelectable` and take the faster).
Setup: `scala-cli --power run --jmh Bench.scala`, JMH 1.37, Scala 3.10.1, JDK 17, 1 fork,
warmup 3 × 1 s, measurement 5 × 1 s, average time. One op: read `count`, return
`withCount(count + 1)` through the abstract bound, 3-field state.

| Variant | ns/op |
|---|---|
| Nominal: `trait St[Self]` per base, generated `case class` (baseline) | 7.0 ± 0.3 |
| `Selectable` record (immutable `Map`, above) | 31.4 ± 2.9 |
| `reflectiveSelectable` (case class that conforms structurally) | 1277.6 ± 106.9 |

Choice: **`Selectable`**, about 40 times faster than `reflectiveSelectable` (Java reflection per
call). It costs about 24 ns per update more than the nominal form. If that shows up in `bench`,
`Rec` can use an array with field indexes fixed by `Rec.of`; the API stays the same.

#### Type parameter instead of type member? (checked 2026-12-22)

`trait Reactor[S]` with bounded parameters (`trait B.Body[S <: A.Shape[S] & B.Shape[S]] extends
A.Body[S]`) handles the diamond the same way. The difference is at the final class: a type
parameter must be a **concrete** type there, and a member may stay abstract.

- With the `Selectable` record there is no legal concrete `S`. `type DS = Rec { ...: DS }` is an
  illegal cyclic reference. `Rec { def withCount(c: Int): this.type }` gives "self reference in
  refinement is deprecated" (an error under `-Werror`), and `this.type` would be a lie: `withX`
  returns a new object.
- With a nominal state (`trait St[Self]` per base, a generated `case class DState`), the type
  parameter works (`final class D extends B.Body[DState], C.Body[DState]`; prototype prints
  `DState(1,1,1)`).
- Pros of the parameter: `S` is visible in the type (`Reactor[DState]`, `Child[Reactor[?]]`),
  no path-dependent types (`r.S`), simpler error messages. Cons: every `Body` trait repeats the
  bound, the final class must name a concrete type, which rules out the `Selectable` record.

So the type parameter goes with the nominal state (7 ns per update), and the type member goes
with the `Selectable` record (31 ns). They are one decision, not two. Owner decision
(2026-12-22): keep the type member and the record (D4c).

### P3. Reaction bodies are pure; no escape hatch

The only body form is `(S, View) => (S, Effects)` (owner decision: everything pure). It reads a
snapshot and returns data (`port := v`, `action.scheduled(v)`, `mode.reset`, `Effects.stop`).
The engine interprets `Effects`; the run-time check "only declared effects" stays (owner
decision D5: types later, as a separate layer). `ReactionContext ?=> Unit` and `PhysicalHandle`
in bodies go away. `physicalTime` moves into `View`.

- **Physical input is data.** A physical action declares its source as a value:
  `PhysicalAction[Char](source = Source.callback(emit => Terminal.onKey(emit)))` or
  `Source.stream(...)`. The driver (Typelevel or ZIO) starts it at startup, stops it at shutdown
  and owns its threads.
- **`sleep(d)` is dropped.** Examples that need execution time (deadlines, lag) get it from the
  platform: a cost per reaction or watchdog handler (`BodyTime.Virtual`), which the driver waits
  on the virtual or the real clock ([Migration Guide](functional-dsl-migration.md), "`sleep`
  replacement").
- Watchdog handlers are pure bodies too.
- LF code (owner decision D3): `{= ... =}` bodies in the Scala target are explicit lambdas
  `(s, v) => ...`; the generator passes them through. The 132 `.lf` files in
  `modules/examples-common/lf` change.

### P4. Elaboration: definition tree to immutable instance tree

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

### P5. Mutations and supervision return new structure

A mutation already returns a pure `Mutation` value. Applying it becomes
`Instance => Either[Rejected, Instance]`. A rejected mutation keeps the old `Instance`. A
supervisor restart elaborates the child definition again. `restoreDeclared`, `snapshotDecls`,
`restoreDecls`, `detach`, `adoptDynamic`, `removeChild`, `removeConnections`,
`Supervisor.added` disappear. The incremental level update
([Mutations](../reactors/mutations.md)) keeps working on the `Instance` diff.

### P6. The kernel is the one mutable place

`Engine` (`Scheduler`, `Buffer`, `Coordinator`), `LevelPool` and the transports keep their
mutable state. Owner requirements: each mutable class has a **header comment** with the reason
and the invariant that protects it, and **no mutable type is in the public API**: drivers and
tests see only immutable values (`Instance`, `Assembly`, `Effects`, traces).

## Migration

Owner decision: **one big change**, not a stack with an adapter. Replace the model,
elaboration, mutations, supervision, the generator, the exporter, and all hand-written code
(about 465 `extends Reactor` and 531 `reaction(` sites: tests, feature steps, literature,
bench) on one branch. Then update [Runtime Implementation](runtime-implementation.md),
[LF Tools](lf-tools.md) and [Literature Examples](literature-examples.md). Keep the branch
merged with `main` often; a rewrite script for the mechanical part is worth it.

Done 2026-12-29: the module groups were migrated in parallel on `feat/functional-dsl`, then
integrated; the three articles above describe the new DSL. What changed in the features, against
`origin/main` e51f844 (checked with `git diff --name-only e51f844 -- features specs`):

- **Spec semantics changed** (spec, document and scenarios together): 002 (invariant
  `PureReactionsEqualImperativeOnes` removed: every body is pure; "a body does not see its own
  writes"), 023 (`@wcet` rules `WcetIsBodyCost`, `BadWcetIsError`), 033 (`GeneratorPassesAllow`
  ensures `.allowing(` instead of `allow = Set(`: the generated DSL connection changed), 019 (rule
  `StopTagFollowsSourceProgress`: in fast mode the stop tag of a federation follows how far the
  free-running federates have run, reactor-c's counteroffer; it states the old behaviour, which
  made a fast-mode check flaky, with two scenarios that fix each case).
- **Spec comments only** (deviation notes and implementation pointers; rules unchanged), with the
  scenarios and the document: 003, 007, 009, 013, 014, 015, 019, 024 (also 006, 010, 011,
  012: pointers only, no scenario change).
- **Scenario text only, no spec change**, because the rule is the same and only the test device
  changed: 003 (error message with the owner's path), 007 (sleep → a cost of the platform; the
  real-thread stop scenario learns "handled" from the driver's watch), 009 (shared counter →
  trace order), 013 and 015 (latches → a sender body cost with both physical times checked, under
  the virtual clock since it sees maxwait wakes, `Platform.wakeAfter`), 014 (latch → a 300 ms cost of the reaction elsewhere), 016 and 017 (shared
  counter → trace order), 019 (latches → a 400 ms sender cost), 029 (parked bodies → a real park of the kernel before the body, `BodyTime.Jitter`),
  022, 023, 024, 025, 026, 033 (LF bodies rewritten as pure lambdas, D3), 028 (conformance
  programs regenerated).

See the [Migration Guide](functional-dsl-migration.md).

The DSL is not a feature (no Allium spec); feature semantics do not change, except that `sleep`
leaves the examples that use it. Step definitions in
`modules/features/test/src/reactors/features/steps/` change with the rest.

## Owner decisions (2026-12-22)

| # | Question | Decision |
|---|----------|----------|
| D1 | How a reactor lists its elements | Explicit lists per kind, checked by elaboration |
| D2 | Child names and port access | `val x = Child(X())` (name from `ValName`), ports by `x(_.dbl)` |
| D3 | Body style in LF code | Pure in LF too; the body is an explicit lambda `(s, v) => ...` |
| D4 | State shape | One `S` per reactor: abstract type member, structural bound, `Selectable` record (benchmark above); mode reset is `onReset: S => S` |
| D4a | `initial` safety | Inline macro `Rec.of[S](...)` checks the fields at compile time |
| D4b | Inheritance of state | Bounds intersect; no projection code |
| D4c | Type parameter `Reactor[S]` instead of the member | Rejected 2026-12-22: it needs a concrete `S` in the final class, so only a nominal state; owner keeps the member and the `Selectable` record |
| D5 | Typed effects | Run-time check now; a typed layer later |
| D6 | Escape hatch | None: everything pure; physical sources are data; `sleep` dropped. Implemented: execution time is a platform cost `BodyTime.Virtual` (by fqn, also for watchdog handlers), waited by the driver on the real or virtual clock; LF `@wcet`. No exception left in tests (2026-12-29): orderings that latches forced come from costs, jitter is a seeded real park of the kernel before the body (`BodyTime.Jitter`), and a test thread that follows a run uses the driver's `watch` |
| D7 | Body result | `(S, Effects)` pair |
| D8 | Migration | One big change |
| D9 | Kernel | Header comment per mutable class; no mutable type in the public API |

Rejected: per-variable `State[T]` handles (D4); named tuples for `S` (no `withX`, so no bounds);
`reflectiveSelectable` (40 times slower); a `Children(x, r, y)` macro (D2); a stack of PRs with an
adapter (D8).

## See Also

- [Functional DSL: Migration Guide](functional-dsl-migration.md): the implemented API and old-to-new recipes
- [Runtime Implementation](runtime-implementation.md): the DSL as implemented (2026-12-29)
- [Scala 3 Reactor Runtime: Design Options](scala-design-options.md): option C (pure reactions)
- [Scala 3 Features for a Reactor DSL](../scala/scala3-features-for-reactor-dsl.md): the type
  member and `Selectable` gotchas found here
- [Mutations in the Scala Runtime](../reactors/mutations.md)
- [LF Tools](lf-tools.md): classes as traits, which the state bounds follow
- [Literature Examples](literature-examples.md): the relay example that triggered the review
