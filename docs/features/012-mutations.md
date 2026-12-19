# Mutations

A **mutation** is a reaction that changes the structure of the program while it runs. It creates
and deletes child reactors, and it adds and removes connections. The body of a mutation is direct
style: it calls `Mut.create`, `Mut.connect`, ... and `Mut` records each change. The runtime applies
the recorded changes at the tag of the mutation, after the mutation's level. Then it reassembles the program and keeps all
run-time state. Any number of workers gives the same trace.

| Artefact | Path |
|---|---|
| Spec | [`specs/012-mutations.allium`](../../specs/012-mutations.allium) |
| Scenarios | [`features/012-mutations/`](../../features/012-mutations/) |
| Code | `modules/core/src/reactors/cap/Contexts.scala` (`Mut`), `cap/Reactor.scala` (`Reactor.mutation`), `cap/Builders.scala` (`MutationBuilder`), `Mutation.scala` (`Change`), `Engine.scala` (`restructure`, `applyChanges`, `finishMutations`, `remap`), `Assembly.scala` (`reassemble`), `Dag.scala` (`Dag`, `DagDelta`); `modules/library/src/reactors/cap/DynamicBank.scala` (`DynamicBank`, `Responder`) |
| Test programs | `modules/core/test/src/reactors/MutationPrograms.scala` (`Spawner`, `LazyTop`, `Rewire`, `Sieve`, `BankTop`, ...) |
| Wiki | [Mutations in the Scala Runtime](../../wiki/reactors/mutations.md), [Dynamism, Location Transparency and Supervision](../../wiki/concurrency/dynamism-location-supervision.md), [Feature Interplay](../../wiki/project/feature-interplay.md) |

## Writing a mutation

```scala
import language.experimental.captureChecking
import reactors.cap.*

final class Worker(val i: Int) extends Reactor:
  val out: Output[Int]^ = output[Int]
  reaction(startup).effects(out)(out.set(i))

final class Sink extends Reactor:
  val in: Input[Int]^ = input[Int]
  reaction(in)(())

final class Spawner extends Reactor:
  val t: Timer^ = timer(Duration.Zero, 10.ms)
  val n: State.Of[Int, this.type]^ = state(0)
  val sink: Sink^ = child(Sink())
  mutation(t).changes(sink.in).writes(n) {
    val w = Mut.create(s"w${n.get}", Worker(n.get)) // a fresh reactor: wired without a declaration
    Mut.connect(w.out, sink.in)                      // sink.in is declared in `changes`
    n.set(n.get + 1)                                 // ordinary effects, as in a reaction
  }
```

```lf
target Scala
reactor Spawner {
  timer t(0, 10 ms)
  state n: Int = 0
  sink = new Sink()
  mutation(t) -> sink.in {=
    val w = Mut.create(s"w${n.get}", Worker(n.get))
    Mut.connect(w.out, sink.in)
  =}
}
```

| Change | What it does |
|---|---|
| `create(name, r)` | `r` becomes a child of the mutation's reactor; startup runs at this tag |
| `delete(r)` | `r` (a local, consumed) and every reactor inside it run shutdown at this tag and are gone after it |
| `deleteChild(r)` | the same for a child held in a field (a field cannot be consumed) |
| `connect(a, b)` (also `after`, `connectPhysical`) | adds a connection in the mutation's reactor |
| `disconnect(a, b)` | removes that connection |
| `out.set(v)`, `a.schedule(v)`, `s.set(v)` | ordinary effects, as in a reaction; only declared ones compile (034 `UndeclaredMutationEffectRejected`) |

The body is direct style, like a reaction body. It gets a `Ctx` and a `Mut`, which permits the
structural changes above (`Mut.create`, `Mut.delete`, `Mut.deleteChild`, `Mut.connect`, ...).
`changes(...)` declares the children and ports that the body deletes or connects, `effects`,
`reads` and `writes` the rest, as in a reaction. Each change call adds one `Change` to a buffer;
the engine applies the buffer after the level, in call order. A reaction gets no `Mut`, so a
structural change there does not compile (034 `StructuralChangeOutsideMutationRejected`). If the body throws,
the whole buffer is dropped: a mutation applies all its changes or none.

## Static and dynamic mutations

```mermaid
flowchart LR
  body["mutation body"] --> q{"static (capture-checked)?"}
  q -- yes --> cc["compile time:<br/>only declared or created<br/>elements (StaticMutationChangesDeclared);<br/>no use after delete (DeletedReactorConsumed)"]
  q -- "no: dynamicReaction(...).mutation" --> rt["run time:<br/>own output must be a declared<br/>effect (ConnectionAdded)"]
  cc --> apply["changes applied after the level"]
  rt --> apply
```

- **StaticMutationChangesDeclared**: a static mutation names only what its builder declares
  (`changes` for children and ports it connects, disconnects or deletes; `effects`, `reads`,
  `writes`) and the reactors it creates (`Mut.create` returns a fresh reactor). Anything else is a
  capture-checking error: ``Reference `R.this.w0.out.rd` is not included in the allowed capture
  set {R.this.startup.rd}``. This is stricter than the run-time rule (only own outputs): every
  structural change is visible in the declaration.
- **DeletedReactorConsumed**: `Mut.delete(w)` consumes `w`. With separation checking, a later use
  of `w` or its ports does not compile ("Illegal access to w.in.rd, which was passed as a consume
  parameter to method delete").
- A dynamic mutation (`dynamicReaction().trigger(t).mutation { ... }`, used for programs that keep
  created reactors in state) is checked at run time, as below.

## When the changes apply

```mermaid
sequenceDiagram
  participant M as mutation (level k)
  participant E as engine
  participant C as created reactor
  participant D as deleted reactor
  Note over M,D: tag (t, m)
  M->>E: Mutation value (changes + effects)
  E->>E: after level k: apply changes in reaction order,<br/>reassemble, move state to the new ids
  E->>C: startup reactions at (t, m)
  E->>E: new connections carry values already present
  E->>D: shutdown reactions at (t, m)
  Note over E,D: end of tag: D and its connections are gone
```

## Priorities

In each reactor, mutations come before its reactions. Every reaction of a reactor also comes after
the last mutation of its nearest ancestor that has mutations (thesis Remark 4 and Algorithm 9,
rule L7). So a mutation runs before every reaction of every reactor it contains, including the
reactors it creates.

```mermaid
flowchart TD
  m["main: mutation (level 0)"] --> r1["main: reaction"]
  m --> c1["child g: reaction"]
  m --> c2["created w: startup reaction"]
  c1 -. "mutation(g.out) would need g before m" .-> loop["causality loop"]
```

A consequence: a mutation cannot be triggered by an output of a contained reactor. Put a reaction
in between that schedules a logical action, and trigger the mutation with the action (the Sieve
does this).

## Checks and rejection

A change that breaks the program fails the run with an error that names the mutation and the tag:

- a child name that is already taken;
- deleting a reactor that is not a direct child, or a member of a bank;
- an own output as a destination that the mutation does not declare as an effect (dynamic
  mutations only: a static one does not compile);
- a connection that closes a causality loop, or a second source for a port;
- disconnecting a connection that does not exist.

## Incremental levels

After a change, the runtime does not recompute all levels. The precedence graph is a DAG over
reactions (weight 1) and ports (weight 0). `Dag.update` re-levels only the nodes that the change
can reach. `Assembly.reassemble` recomputes only the contributions of the reactors that changed.

```mermaid
flowchart LR
  subgraph untouched["unreachable: levels kept"]
    a((a)) --> b((b))
  end
  subgraph changed["reachable from the change: re-levelled"]
    x((x)) ==>|added edge| y((y)) --> z((z))
  end
  b --> x
```

Three "for any" scenarios (300 cases each) check this: `Dag.update` equals `Dag.build` on random
graphs and changes; nodes the change cannot reach keep their levels; `Assembly.reassemble` equals
`Assembly.of` after random create / connect / disconnect / delete sequences.

## Dynamic bank

`DynamicBank(capacity, make)` spawns one responder per request, actor style, but deterministic. At
most `capacity` responders live at once; later requests wait in FIFO order. Responses of one tag
leave in slot order. A responder is deleted one microstep after its response.

```mermaid
gantt
  title DynamicBank(capacity 2), requests 3, 0, 2, 1, 0, 4, 0 (one per ms)
  dateFormat x
  axisFormat %L
  section slot 0
  req 3 :0, 3
  req 1 :3, 4
  req 0 :milestone, 4, 0
  req 4 :5, 9
  section slot 1
  req 0 :milestone, 1, 0
  req 2 :2, 4
  req 0 :milestone, 6, 0
```

## Rules

- **CreatedReactorStartsAtTag**: a created reactor starts at the creation tag; the name must be
  free.
- **DeletedReactorShutsDown**: a deleted child and every reactor inside it run shutdown at the
  deletion tag and are gone after it (recursive, thesis Algorithm 6); only direct children outside
  banks.
- **ConnectionAdded**: a new connection carries a value already present; own outputs must be
  declared; no causality loop; one source per port.
- **ConnectionRemoved**: only an existing connection can be removed.
- **StaticMutationChangesDeclared**, **DeletedReactorConsumed**: the compile-time checks above.
- **RequestSpawnsResponder**, **RequestWaits**, **ResponderReleasesSlot**: the dynamic bank.

Invariants: **MutationsBeforeContainedReactions** (priorities), **WorkersDoNotChangeTrace** (a
"for any" scenario runs random create / connect / disconnect / delete scripts with 1 and with 2, 4
or 8 workers and compares the traces),
**IncrementalLevelsEqualFull**, **UnreachableLevelsUntouched**, **ReassembleEqualsAssemble**,
**StateSurvivesReassembly** (states and values move to the new ids), **AtMostCapacity**.

## Deviations from upstream

LF has mutations only in the TypeScript target and on a reactor-cpp branch; the Lohstroh thesis
defines the semantics. This runtime deviates where the argument is recorded in
[Mutations in the Scala Runtime](../../wiki/reactors/mutations.md):

- **Recorded changes, not a sandbox.** reactor-ts changes the program while the mutation body
  runs. With parallel workers the order of such changes would depend on thread timing. Here `Mut`
  records the changes and the engine applies them at one deterministic point (after the level,
  in priority order).
- **Compile-time declaration check.** The thesis states the declaration rule as a run-time
  condition. A static mutation here is checked by capture checking, and it must declare every
  existing element it changes (stricter than the run-time rule). Argument: the declaration then
  shows the whole structural footprint, and the compiler proves it; dynamic mutations keep the
  thesis rule at run time.
- **Consume on delete.** `Mut.delete` consumes the deleted reactor, so a body cannot wire it after
  deleting it (separation checking). reactor-ts leaves the handle usable.
- **Declaration rule.** The thesis lets a mutation connect only ports among its sources and
  effects or of reactors it created. Here only an own output as a destination must be declared.
  By rule L7, declaring a child output as a source is always a causality loop, so the thesis rule
  would forbid wiring static children at all.
- **Global acyclicity.** The check after a change is "the new program has no causality loop", not
  "the causality interface is unchanged": the runtime reanalyses the whole program.
- **Created reactors start at the creation tag**, as in the thesis (not one microstep later).
- **Delete takes a direct child outside a bank.** The thesis deletes a reactor "from its
  container": a mutation changes the contained reactors of its own reactor. reactor-ts `delete`
  takes any reactor and checks nothing (and its recursion over contained reactors is commented
  out). Bank members cannot be deleted: a bank has a fixed width (the thesis has no banks; use
  `DynamicBank` for a varying number). Deletion is recursive, as in thesis Algorithm 6: the
  reactors inside the deleted child shut down at the same tag.

## End of a run

A run whose last event is before the timeout ends at that tag plus one microstep: events past the
timeout are dropped, then the program starves. In the `DeletedReactorShutsDown` scenario the last
worker shuts down at `(20 ms, 1)` with timeout 25 ms. See
[008 Startup, shutdown and stop](008-startup-shutdown-stop.md).
