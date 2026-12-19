# Reactions

A reactor is a component with ports, state and an ordered list of reactions. A reaction runs at a
tag when at least one of its **triggers** is present. It can read its triggers, its **sources**
(`uses`) and its **effects**, and it writes only its effects. It reads the state it declares with
`reads(s)` and reads and writes the state it declares with `writes(s)`. At one tag the reactions of
one reactor take effect in declaration order; two of them run at the same time only when their
declarations are separate ([004](004-precedence-and-levels.md#relaxed-priority-edges-and-par)). So
the state of a reactor has no data races, and the result of a program does not depend on threads.

| Artefact | Path |
|---|---|
| Spec | [`specs/002-reactions.allium`](../../specs/002-reactions.allium) |
| Scenarios | [`features/002-reactions/`](../../features/002-reactions/) |
| Code | `modules/core/src/reactors/cap/Reactor.scala` (`Reactor.reaction`, `dynamicReaction`), `cap/Builders.scala` (`ReactionBuilder`, `DynamicBuilder`), `Model.scala` (`Reactor`, `Reaction`, `State`, `Body`, `Decl`), `Context.scala` (`ReactionContext`, `View`, `Effects`), `Engine.scala` (`Ctx.read`/`write`/`stateSet`, `commit`), `Meta.scala` (`SourceText`, `Code.strip`, `Code.dedent`) |
| Wiki | [Reactor Model](../../wiki/reactors/reactor-model.md), [Runtime Implementation](../../wiki/project/runtime-implementation.md), [Scala 3 Features for a Reactor DSL](../../wiki/scala/scala3-features-for-reactor-dsl.md) |

## Reactors and their hierarchy

The main reactor is `main`. A child gets the name of the field that holds it, so names are
`main`, `main.c`, `main.c.out`. A reaction without a label is `reaction_N`, where N is its
position in its reactor.

```scala
import language.experimental.captureChecking
import reactors.cap.*

final class Counter extends Reactor:
  val out: Output[Int]^ = output[Int]
  val t: Timer^ = timer(Duration.Zero, 1.sec)
  val count: State.Of[Int, this.type]^ = state(0)
  reaction(t).effects(out).writes(count) {
    count.update(_ + 1)
    out.set(count.get)
  }

final class Top extends Reactor:
  val c: Counter^ = child(Counter())   // main.c, its reaction is main.c.reaction_1
```

A static reaction (the builder `reaction(...)`) needs a capture-checked source. Field types are
written out: the inferred type of a public field is not the type other files see.

```lf
reactor Counter {
  output out: int
  timer t(0, 1 s)
  state count: int = 0
  reaction(t) -> out {= self->count++; lf_set(out, self->count); =}
}
main reactor { c = new Counter() }
```

```mermaid
classDiagram
  class Reactor {
    name
    parent
    ports
    state
    reactions (ordered)
  }
  class Reaction {
    index
    label
    triggers
    sources
    effects
    body
  }
  Reactor "1" o-- "*" Reactor : children
  Reactor "1" *-- "*" Reaction
  Reactor "1" *-- "*" StateVariable
```

## What a reaction may do

```mermaid
flowchart LR
  subgraph declared["declared by the reaction"]
    T["triggers<br/>(start the reaction)"]
    S["sources / uses<br/>(read only)"]
    E["effects<br/>(write)"]
    SR["reads(s)<br/>(read only)"]
    SW["writes(s)<br/>(read, write)"]
  end
  T -->|read| R((reaction))
  S -->|read| R
  SR -->|read| R
  E -->|read back| R
  R -->|write| E
  R -->|read, write| SW
  R -.->|"anything else, static"| C["compile error:<br/>not included in the<br/>allowed capture set"]
  R -.->|"anything else, dynamic"| X["ReactorError:<br/>the run fails"]
```

A **static** reaction is a context function whose capture set is exactly what the builder
declares: triggers, sources and `reads` state read-only (`in.rd`), effects and `writes` state in
full. A **dynamic** reaction (`dynamicReaction().trigger(t).effect(out)`, for programs built from
data) declares values at run time; the engine checks each access.

- **ReactionTriggered**: a reaction runs at a tag where one of its triggers is present. A
  present source does not start it.
- **ReactionReadsPort**: a reaction reads its triggers, its sources and its effects (an effect
  reads back the value it wrote). In a dynamic reaction, reading another port fails the run:
  `reads main.in, which it does not declare`.
- **ReactionWritesPort**: writing an effect makes the port present with the value. In a dynamic
  reaction, writing another port fails the run: `writes main.out, which is not among its effects`.
- **ReactionWritesState**: a reaction reads and writes only the state of its own reactor. A
  dynamic reaction that writes a child's state through a helper fails the run (`writes state`).
- **StaticAccessCheckedAtCompileTime**: the static form of the three rules above. An undeclared
  port, state or other element in a static body (also through a helper that takes it as an
  argument) does not compile: ``Reference `BadRead.this.in.rd` is not included in the allowed
  capture set``.
- **ReadOnlyStateWriteRejected**: state declared with `reads(n)` cannot be written:
  ``Reference `ReadsOnly.this.n` is not included in the allowed capture set``.
- **ForeignStateDeclarationRejected**: `reads` and `writes` take only state of the declaring
  reactor. A state carries its owner type (`State.Of[Int, this.type]`), so `writes(c.count)` of a
  child does not compile (`Required: ... { type Owner = (StateThief.this : StateThief) }`).
- **StateStartsWithInitialValue**: state starts at its initial value and keeps its value from tag
  to tag.
- **FailingReactionFailsRun**: an exception in a body fails the run, unless a supervisor handles
  the fault (see [Supervision](013-supervision.md)).
- **ReactionDeclared**: a reaction gets the next index of its reactor. Its body source is kept,
  without outer braces and common indentation, for the LF exporter and the diagrams.
- **StateDeclared**: a state variable keeps its name, its type and the source of its initial
  value (`count`, `Int`, `0`), for the same tools.

## Order at one tag

```mermaid
sequenceDiagram
  participant Q as reaction queue (tag g)
  participant R1 as main.reaction_1
  participant R2 as main.reaction_2
  participant R3 as main.reaction_3
  Q->>R1: run
  R1-->>Q: done (writes committed)
  Q->>R2: run
  R2-->>Q: done
  Q->>R3: run
  R3-->>Q: done
  Note over R1,R3: declaration order; no overlap (one reactor)
```

- **ReactionsOfOneReactorRunInDeclarationOrder**: at one tag, the reactions of one reactor take
  effect in declaration order. Reactions whose declarations interfere run one after the other.
  Reactions with separate declarations may run in parallel (a relaxed priority edge, 004); the
  engine commits their writes in declaration order, so readers see the same values.
- **LastWriteWins**: when several reactions write one port at one tag, readers see the last write
  in reaction order: the value of the write with the largest position. Example: three timer
  reactions write 1, 2, then 3; the reader sees 3.
- **ReactionRunsAtMostOncePerTag**: a reaction runs once at a tag, however many of its triggers
  are present. Two timers at startup run their common reaction once (LF `DoubleTrigger.lf`); two
  clocks into two inputs run it once per tag, with both values (`DoubleReaction.lf`). Triggers at
  two microsteps of one time are two tags, so two runs (`Microsteps.lf`).

```mermaid
flowchart LR
  t1["timer t1 (0, 0)"] --> r["reaction(t1, t2)<br/>runs once at (0, 0)"]
  t2["timer t2 (0, 0)"] --> r
  x["d.x at (0, 0)"] --> s["reaction(x, y)"]
  y["d.y at (0, 1)"] --> s
  s --> o["runs at (0, 0) and at (0, 1)"]
```

## Pure and imperative reactions

An imperative body reads and writes through the reaction context. A pure body reads (with the
context) and returns a list of effects; the engine applies them.

```scala
reaction(in).effects(out)(out.set(in.get * 2))            // imperative
reaction(in).effects(out).writes(n).pure {                 // pure
  if in.isPresent then (out := in.get * 2) ++ (n := n.get + 1) else Effects.none
}
```

- **PureReactionsEqualImperativeOnes**: a pure reaction gives the same writes and the same state
  as an imperative reaction with the same behaviour.

## Deviations from upstream

- **Undeclared access: compile time for static reactions, run time for dynamic ones.** In LF the
  code generator scopes the body: an undeclared port is not in scope, so the program does not
  compile. In the capability DSL (`reactors.cap`) a static reaction's body may use only the
  capabilities of its declaration (capture checking): an undeclared read, write or foreign state
  use does not compile. A `dynamicReaction` (programs built from data) declares its elements at
  run time; the engine checks each of its accesses and fails the run. The scenarios of these rules
  prove both: the step compiles the static form and expects the compile error, then runs the
  dynamic form and expects the run-time error. The assembly uses the declarations for the
  precedence graph, as in LF.
- **State is declared per reaction.** In LF every reaction of a reactor may read and write all of
  its state (`self->count`). Here a reaction declares the state it reads (`reads(s)`) and writes
  (`writes(s)`), and the compiler checks the body against it (owner decision, 2026-12-19).
  Argument: the declarations give each reaction a footprint, so the compiler can prove that two
  reactions of one reactor are separate, and the assembly can run them in parallel
  ([004](004-precedence-and-levels.md#relaxed-priority-edges-and-par)); a read-only declaration
  also documents intent. LF files stay as upstream: the LF generator infers the declarations from
  the body (`s.set`, `s.update`, `s.modify`, `s :=` are writes, any other use is a read; feature
  023). A dynamic reaction declares no state and may use all state of its reactor, as in LF.
- **A failing reaction fails the run.** C has no exceptions (a crash ends the process); this
  project turns an exception into a `ReactorError` of the run, or into a fault for a supervisor
  (this project only: LF has no supervision).
- **Pure reactions** do not exist in LF. They are a Scala addition; the invariant above makes them
  equal to imperative ones.
- **Body source and metadata** (names, types, initial value sources) are captured with Scala 3
  macros (`SourceText`, `TypeName`, `ValName`). LF has them in its source text; this project needs
  them to export Scala to LF.
- **Absent inputs** read as `None` (`getOption`) or fail on `get`. In C, inputs are persistent
  (an absent input keeps the last value). The reactor model only defines present values, so this
  is a target choice, not a semantic change.
