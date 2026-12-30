# Mutations in the Scala Runtime: Design and Decisions

> Sources: Lohstroh, 2020-12-21; lf-lang GitHub issues and branches, collected 2026-12-06; own implementation and experiments, 2026-12-06
> Raw: [Lohstroh thesis](../../raw/papers/2020-12-21-lohstroh-phd-thesis-reactors.md); [reactor-ts canConnect](../../raw/runtimes/2026-12-06-reactor-ts-mutation-sandbox-canconnect-source.md); [reactor-cpp mutations branch](../../raw/runtimes/2026-12-06-reactor-cpp-mutations-branch-source.md); [LF mutation issues](../../raw/lingua-franca/2026-12-06-lf-github-mutations-dynamic-creation-issues.md)

## Overview

The Scala runtime supports **mutations**: reactions that create and delete child reactors and
add or remove connections at run time. A mutation body is pure: it returns the new state and a
`Mutation` value, a list of `Change`s. The engine applies the changes at the tag of the mutation,
after the mutation's level. It then reassembles the
program and moves all run-time state to the new element ids. Levels are recomputed
incrementally: only downstream of the change, on a DAG of reactions and ports. Created reactors
run startup at the same tag. Deleted reactors run shutdown at that tag and vanish after it.
Both runtimes and any worker count give the same trace.

## API

Code: `modules/core/src/reactors/Mutation.scala` (`Mutation`, `Change`), `Builder.scala`
(`ReactionBuilder.mutation`, `ReactionBuilder.connects`, `ReactionBuilder.supervises`),
`Model.scala` (`Body.Mutate`), `MutationKernel.scala` (applies and checks the changes).

```scala
final class Spawner extends Reactor:
  type S <: Rec { val n: Int; def withN(n: Int): S }
  def initial: S = Rec.of[S](n = 0)
  val t: Timer = Timer(Duration.Zero, 10.ms)
  val sink: Sink = Sink()
  override def timers = Vector(t)
  override def children = Vector(Child.named("sink", sink))
  override def reactions = Vector(
    Reaction[S].on(t).connects(sink.in).mutation { (s, _) =>
      val m = for
        w <- Mutation.create(s"w${s.n}", Worker(s.n))  // typed handle: the Worker itself
        _ <- Mutation.connect(w.out, sink.in)
      yield ()
      (s.withN(s.n + 1), m)                           // the new state, then the changes
    }
  )
```

- `Reaction[S].on(...).uses(...).effects(...).inMode(...).named(...).mutation { (s, v) => ... }`
  is the typed builder of a normal reaction with a mutation body (`Builder.scala`). The body is
  `(F, View) ->{C} (S, Mutation[Any])`: pure, like every reaction body, and it may use only the
  declared elements. `.connects(p…)` adds ports of static children that the body connects: they
  join the capture set but are not triggers, sources or effects. `.supervises(sup)` does the same
  for a supervisor passed to `Mutation.supervise`. Since 2026-12-30 the arguments form
  `Reaction.mutation[S](on = ...)` is removed ([Functional Capability Layer](../project/functional-capability-layer.md)).
- `Mutation[A](value, changes, effects)` is a writer monad. `create(name, r)` returns `r`, so a
  created reactor is its own typed handle (no `getReactor` lookup as in reactor-ts). Other
  constructors: `delete`, `connect` (also `after`, `connectPhysical`), `disconnect`, `effects`,
  `traverse`, `unit`, `pure`; `*>` and `<*` sequence.
- Capability scoping comes from the type: a normal reaction returns `Effects`, which cannot
  carry a `Change`. Only a mutation body may return a `Mutation`.

## Semantics

- **When.** The engine collects the `Change`s of all mutations of one level. It applies them in
  reaction order after the level commits, then reassembles. Batch membership does not depend on
  the worker count, so the result does not either.
- **Priority** (thesis Remark 4 and Algorithm 9). In each reactor, mutations come before its
  reactions, in declaration order. Each reaction of a reactor depends on the last mutation of its
  nearest ancestor that has mutations (L7). So a mutation runs before every reaction of every
  reactor it contains, including reactors it creates. These edges exist only when a mutation
  exists; programs without mutations keep their old levels.
- **Create.** `Change.Create(name, r)` adopts `r` as a child of the mutation's reactor (in the
  mutation's mode). Startup reactions, initial modes and zero-offset timers of the subtree fire at
  the current tag. Other timers start at the current time plus their offset.
- **Delete.** Only a child outside a bank can be deleted. Its subtree runs shutdown at this tag
  (recursive, thesis Algorithm 6; reactor-ts has the recursion commented out and checks nothing
  about the target; scenario "deletion is recursive" in feature 012).
  At the end of the tag the subtree disappears with every connection of the parent that touches
  it. Events of its timers and actions, and values in flight on its delayed connections, are
  dropped.
- **Connect / disconnect.** Changes are local to the mutation's reactor, with the containment
  rules of a static `connect`. A new connection carries a value that its source already has at
  this tag (thesis Algorithm 7, line 26). A delayed one schedules that value.
- **Declaration rule** (deviation from the thesis). The thesis allows connecting only ports in
  the mutation's sources/effects or of reactors it created. Here an **own output** as a
  destination must be a declared effect. Its readers are outside, and only that declaration
  orders them after the mutation. Ports of contained reactors need no declaration, because L7
  already orders all their reactions after the mutation. Reason: with L7, declaring a child
  output as a source is always a causality loop (child reaction → mutation → child reaction), so
  the thesis rule would forbid wiring static children at all.
  Static and run-time check (2026-12-30): an undeclared own output in the body does not compile
  (capture checking). But `.connects(out)` accepts an own output too, and a reaction built from
  data (LF elaborator, `Reaction.of`) is unchecked, so `MutationKernel.checkDeclared` stays.
- **Rejection.** A change that breaks assembly (causality loop, two sources, bad containment,
  undeclared own output, duplicate child name, reusing a reactor) fails the run with a
  `ReactorError` that names the mutation and the tag. The check is global acyclicity of the new
  graph, not the thesis's "causality interface unchanged" check. Global acyclicity is enough
  because the whole program is reanalysed.
- **Safety net.** In programs with mutations the engine records which reactions ran at the
  current tag. Triggering one of them again throws. The priorities make this unreachable; the
  check guards the engine.

## Engine implementation

Code: `modules/core/src/reactors/Engine.scala`, `Scheduler.restructure`, `applyChanges`,
`finishMutations`, `start`, `propagate`, `removeDying`, `rebuild`, `remap`.

- `Buffer.changes` carries the changes from `runOne` to `commit`. `commit` applies the changes
  first (`restructure`), then the normal effects of the batch with the old ids, then
  `finishMutations` (remap, startup of created reactors, new connections, shutdown of deleted).
- `Assembly.reassemble(old, touched)` rebuilds the id tables (linear). It recomputes the DAG
  contributions only of `touched` reactors (and new ones) and calls `Dag.update`.
- `remap` moves port values and epochs, action values, last tags, timer epochs, states (new ones
  get `init()`), triggered/ran bits, `startupDone`, queued events, mode stashes and pending
  delayed outputs. It matches elements by identity: ports, timers, actions, states, reactions, and
  edges by (source, destination) port.
- A physical event names its `Action`, not an id (`Phys(action, ...)`), so an event raised on a
  foreign thread during a reassembly still finds its action. `Program.schedule` finds the enclave
  of a created reactor through its nearest static ancestor.
- Since 2026-12-06 mutations work with enclaves, watchdogs, supervision and inside federates
  ([Feature Interplay](../project/feature-interplay.md)). `commit` applies the changes of a level
  first (`restructure`, rolled back per mutation on rejection), then the effects with the old ids,
  then `remap`. Restrictions: connections between enclaves (or federates) are static; a created
  reactor may not contain an enclave; a reactor with a cross-enclave connection cannot be
  deleted. A rejected mutation of a supervised reactor, or of any reactor in a federate, is a
  `Crashed` fault instead of a run failure.
- `Mutation.supervise(sup, child)` adds a child to a supervisor of the mutation's reactor.

## Incremental levels

Code: `modules/core/src/reactors/Dag.scala` (`Dag`, `DagDelta`),
`modules/core/src/reactors/Assembly.scala` (`Assembly.contribution`, `contract`,
`inferDeadlines`).

- The precedence graph is a node-weighted DAG over reactions (weight 1) and ports (weight 0):
  port → reaction for triggers and sources, reaction → port for effects, port → port for
  undelayed connections, plus priority edges and L7 edges.
  `level(v) = max over predecessors p of level(p) + weight(p)`. These are exactly the levels of
  the old reaction-only graph, and `precedence` contracts the ports away again. The existing
  property tests (`NetworkPropertySuite`, precedence equals the model, now feature 004; differential
  suite against the LF validator, now feature 022) pass unchanged.
- Each reactor contributes its own nodes and edges (`Contribution`). A connection is one edge
  and a deletion removes nodes, so a mutation changes only the contributions of the reactors it
  touches. reactor-ts instead adds the edge to the global graph and searches it for a cycle;
  reactor-cpp clears and rebuilds the whole graph.
- `Dag.update` applies a delta. It finds the nodes reachable from the change (new nodes, targets
  of added or removed edges, successors of removed nodes). It runs Kahn's algorithm only on them,
  with predecessor levels outside the set fixed. Nodes outside the set keep their level, because
  their predecessor sets and predecessor levels did not change. A cycle introduced by the change
  must pass through an added edge, so it lies inside the set, and Kahn leaves its nodes over.
- The old global `reach` closure per writer (superlinear) is gone. Inferred deadlines are an
  iterative post-order pass over the DAG (linear; long chains of created reactors would overflow
  a recursive one).
- Tests (since 2026-12-06 "for any" scenarios of `features/012-mutations`, steps in
  `modules/features/test/src/reactors/features/steps/MutationSteps.scala`; before:
  `IncrementalLevelsSuite`): `Dag.update` equals `Dag.build` on random graphs and deltas (300
  cases, including cycle-closing edges and re-weighted nodes). Nodes that the change cannot reach
  (not reachable in the new graph from new or re-weighted nodes, targets of added or removed
  edges, successors of removed nodes) keep their levels exactly; every edge respects the levels.
  `Assembly.reassemble` equals `Assembly.of` after random sequences of create / connect (delayed
  or not) / disconnect / delete. The first and third checks failed when a seed of the update
  (targets of removed edges) was removed on purpose.
- Remaining cost: the id tables, arrays and validation are still rebuilt in O(program size) per
  tag that mutates. Only levels and the cycle check are incremental.

## Patterns and gotchas

- **A mutation cannot react to its own children in the same tag.** `mutation(child.out)` is a
  causality loop by L7. Put a reaction in between that schedules a logical action, and trigger
  the mutation with the action. It runs one microstep later. Sieve example: the collector's
  `found` output → reaction → `prime` action → mutation appends a filter
  (`MutationPrograms.scala`, `Sieve`).
- **Replace a source in one tag:** `disconnect` the old one first. Deletion removes connections
  only at the end of the tag, so connecting a new reactor to a port the deleted one still feeds
  is "two sources".
- **A deleted child's name stays taken until the end of the tag**, so you cannot create a new
  child with the same name in the same tag.
- A program with a timeout ends at `(last event, +1 microstep)` when the queue runs empty
  before the timeout. Live created reactors run shutdown there.

## Dynamic bank (spawn per request)

Code: `modules/library/src/reactors/DynamicBank.scala` (module `library`, typed builder) (`DynamicBank`, `Responder`,
`DynamicBank.Gather`).

- `DynamicBank[I, O](capacity, make: I -> Responder[O]^{caps.fresh})` (a pure factory of fresh responders, as `Bank.apply`). Each value on `in` creates
  `make(request)` in a free slot. When all slots are busy, requests wait in FIFO order.
  Responses of one tag leave on `out: Output[Vector[O]]` in slot order. A responder is deleted
  one microstep after it responds, and its slot is reused.
- Why slots: a static reaction cannot read a dynamic set of ports, and one port takes one
  source. So responders connect to the channels of a static multiport `Gather`, and the bank's
  capacity is the multiport width. The request goes to the constructor, so a responder needs no
  input connection.
- One mutation (triggered by `in` and the `release` action), one reaction (gather → `out`,
  schedule `release`). Same pattern as the Sieve: no mutation is triggered by a child.

## LF syntax and examples

- `mutation(triggers) -> effects {= (s, v) => ... =}` in a `target Scala` file. The code is a
  `(S, View) => (S, Mutation[?])` lambda, like a reaction body; created reactors are kept in the
  state from `m.value`.
- `modules/examples-common/lf/Sieve.lf` (Savina Sieve) and `ActorCreation.lf` (Savina
  fork-join create: one actor per tick that answers at startup and is deleted at the next tick).
  Feature 027 (`features/027-examples/`) checks their outputs and the Scala → LF round trip;
  feature 028 checks that both runtimes give the reference trace.
- **Gotcha (round trip):** start a multi-line lambda on the `{=` line (`{= (s, v) =>`). The
  exporter takes the code from `SourceText`, which drops the relative indentation of the body
  when `(s, v) =>` is on its own line. `Code.normalize` then sees a different text.
- **Gotcha (name clash):** a top-level `reactors.Gather` in `core` silently replaced a test class
  of the same name in package `reactors` (`StructureSuite`). It compiled, but two tests got empty
  output. Helper reactors of library combinators now live in the companion
  (`DynamicBank.Gather`).

## Tests

- Since 2026-12-06: Gherkin scenarios `features/012-mutations/mutations.feature` (spec
  `features/012-mutations/012-mutations.allium`, document `features/012-mutations/012-mutations.md`), run on both families.
  The test programs (`Worker`, `Spawner`, `LazyTop`, `Rewire`, `Sieve`, `BankTop`, ...) are in
  `modules/core/test/src/reactors/MutationPrograms.scala`. The scenarios replace the old
  `MutationContract` (and its `TypelevelMutationSuite`, `ZioMutationSuite`) and add rejections:
  duplicate child name, delete of a grandchild or a bank member, a second source for a port,
  disconnect of a missing connection. Old coverage: startup at the creation tag; shutdown at the
  deletion tag, then the reactor is gone; a new connection carries a present value; connect
  then disconnect; causality-loop rejection; undeclared own output; L7 loop at assembly;
  `workers` 2/4/8 give the trace of 1 (property); Sieve primes up to 61 (also with 4 workers);
  dynamic bank FIFO order and slot reuse with a hand-checked timeline. New: at most `capacity`
  responders are alive at any tag (from startup tag to response tag, read off the trace).
- 2026-12-06: `WorkersDoNotChangeTrace` ran only `Spawner` (create/delete). It now runs random
  scripts of `Op`s (the generator of `ReassembleEqualsAssemble`) through `MutScript`: one change
  per 5 ms tick, workers fed by a ticker, undelayed connections only forward (no loop). Checked
  that it can fail: an engine bug that skips disconnects when `workers > 1` fails it within 60
  cases; the old `Spawner` property cannot see that bug. A bug that skips the propagation of new
  connections is not seen: the mutation runs before every contained reaction (L7), so no value is
  present yet when a ticker-fed connection is made.

## Alternatives rejected

- **Imperative mutation sandbox (reactor-ts `MutationSandbox`).** Changes happen during the
  body, so with `workers > 1` their order would depend on thread timing, unless the engine
  serializes mutations. A pure description is interpreted at one deterministic point.
- **Free monad / deferred construction with handles resolved later.** Not needed: a Scala
  reactor is a plain object that declares its elements in its constructor, so the created
  instance is the handle. A writer (value + changes + effects) is enough.
- **Context-function capability (`Mutator ?=> ...`) for `create`/`connect`.** Descriptions are
  inert values, so a capability would protect nothing that the result type does not already
  protect.
- **Apply changes at the end of the tag; start created reactors at the next microstep.**
  Simpler, but it breaks the thesis: created reactors start at the creation tag, and every
  contained reactor reacts to events present at that tag.
- **Global re-check per change (reactor-ts) or full rebuild (reactor-cpp).** Correct but does not
  scale (reactor-ts #137). Replaced by per-reactor contributions plus `Dag.update`.
- **Casting ports to writable in a mutation (reactor-ts #223).** Not possible: a mutation writes
  ports only through declared effects, and every connection becomes a graph edge that is checked.

## See Also

- [Dynamism, Location Transparency and Supervision](../concurrency/dynamism-location-supervision.md)
- [Precedence Graph](precedence-graph.md)
- [LF Advanced Features](lf-advanced-features.md) (Mutations)
- [Runtime Implementation](../project/runtime-implementation.md)
- [reactor-ts Runtime](../scheduling/reactor-ts-runtime.md)
- [Reactor Formalization](../determinism/reactor-formalization.md)
