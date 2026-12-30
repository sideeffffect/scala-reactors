# Reactions

A reactor is a component with ports, state and an ordered list of reactions. A reaction runs at a
tag when at least one of its **triggers** is present. It can read its triggers, its **sources**
(`uses`) and its **effects**, and it writes only its effects. Reactions of one reactor never run
at the same time: at one tag they run in declaration order. So the state of a reactor has no data
races, and the result of a program does not depend on threads.

| Artefact | Path |
|---|---|
| Spec | [`features/002-reactions/002-reactions.allium`](002-reactions.allium) |
| Scenarios | [`features/002-reactions/reactions.feature`](reactions.feature) |
| Code | `modules/core/src/reactors/Model.scala` (`Reactor`, `Stateless`, `Reaction`, `Body`), `Rec.scala` (`Rec`, `Rec.of`), `Context.scala` (`View`, `Effects`), `Engine.scala` (`commit`), `Meta.scala` (`SourceText`, `Code.strip`, `Code.dedent`) |
| ADR | [0004 Define reactors as immutable values](../../docs/adr/0004-define-reactors-as-immutable-values.md) |
| Wiki | [Reactor Model](../../wiki/reactors/reactor-model.md), [Runtime Implementation](../../wiki/project/runtime-implementation.md), [Scala 3 Features for a Reactor DSL](../../wiki/scala/scala3-features-for-reactor-dsl.md) |

## Reactors and their hierarchy

The main reactor is `main`. A child gets the name of the field that holds it, so names are
`main`, `main.c`, `main.c.out`. A reaction without a label is `reaction_N`, where N is its
position in its reactor.

```scala
final class Counter extends Reactor:
  type S <: Rec { val count: Int; def withCount(c: Int): S }
  def initial: S = Rec.of[S](count = 0)
  val out: Output[Int] = Output[Int]
  val t: Timer = Timer(Duration.Zero, 1.sec)
  override def outputs = Vector(out)
  override def timers = Vector(t)
  override def reactions = Vector(
    Reaction[S].on(t).effects(out) { (s, _) =>
      (s.withCount(s.count + 1), out := s.count + 1)
    }
  )

final class Top extends Stateless:
  val c: Child.One[Counter] = Child(Counter())   // main.c, its reaction is main.c.reaction_1
  override def children = Vector(c)
```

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
  end
  T -->|read| R((reaction))
  S -->|read| R
  E -->|read back| R
  R -->|write| E
  R -->|read, write| ST["state of its own reactor"]
  R -.->|any other port or state| X["compile error"]
```

- **ReactionTriggered**: a reaction runs at a tag where one of its triggers is present. A
  present source does not start it.
- **ReactionReadsPort**: a reaction reads its triggers, its sources and its effects (an effect
  reads the value that an earlier reaction wrote at this tag; a pure body does not see its own
  writes, because they are its result). A body that reads another port does not compile: the
  body is a function whose capture set holds only the declared elements, so the compiler reports
  `->{BadRead.this.out, BadRead.this.in}` against the allowed set.
- **ReactionWritesPort**: writing an effect makes the port present with the value. A body that
  writes another port does not compile: its result `Effects^{BadWrite.this.out}` is not within the
  declared effects.
- **ReactionWritesState**: a reaction reads and writes only the state of its own reactor. A body
  returns the new state of its own reactor, of type `S`; the compiler rejects a body that returns
  the state of another reactor (a child's state has another type).
- **StateStartsWithInitialValue**: state starts at its initial value and keeps its value from tag
  to tag.
- **FailingReactionFailsRun**: an exception in a body fails the run, unless a supervisor handles
  the fault (see [Supervision](../013-supervision/013-supervision.md)).
- **ReactionDeclared**: a reaction gets the next index of its reactor. Its body source is kept,
  without outer braces and common indentation, for the LF exporter and the diagrams.
- **StateDeclared**: the state of a reactor is one record (`Rec`) whose fields have names and
  initial values (`count = 0`). An LF program keeps the type and the initial source of each state
  variable in its AST, and the generated reactor records them as `LfExtra.State` (`state count:
  Int = 0` in `HelloWorld.lf`); the Scala DSL keeps only the record.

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

- **ReactionsOfOneReactorRunInDeclarationOrder**: at one tag, the reactions of one reactor run
  one after the other, in declaration order.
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

## Pure reactions

Every body is pure: a function from the reactor's state and a read-only snapshot (`View`) to a new
state and a list of effects. The imperative form (writes through a reaction context) is removed
(see [Functional DSL](../../wiki/project/functional-dsl-proposal.md)).

```scala
Reaction[S].on(in).effects(out)((s, v) => (s, out := v.get(in) * 2))
Reaction[S].on(in).effects(out) { (s, v) =>   // counts in its state
  v(in).fold((s, Effects.none))(x => (s.withN(s.n + 1), out := x * 2))
}
```

There is no invariant that compares pure and imperative reactions: since the functional DSL
(decision D6), every body is pure.

## Deviations from upstream

- **Undeclared access is a compile error, by capture checking.** In LF the code generator scopes
  the body: an undeclared port is not in scope, so the program does not compile. An embedded Scala
  DSL cannot scope a closure this way; instead each element is a capability, and the typed builder
  (`Reaction[S].on(..).uses(..).effects(..)`) accepts only a body whose capture set holds the
  declared elements and whose result has effects only on the declared effects. The scenarios
  compile such a body with the Scala compiler and check the error. The assembly still uses the
  declarations for the precedence graph, as in LF.
- **A failing reaction fails the run.** C has no exceptions (a crash ends the process); this
  project turns an exception into a `ReactorError` of the run, or into a fault for a supervisor
  (this project only: LF has no supervision).
- **Pure reactions** do not exist in LF: LF bodies are imperative target code. Here every body is
  pure, so a body cannot read back its own writes, and writing the state of another reactor is a
  compile error, not a run-time error.
- **Body source and metadata** (names and types of ports, body source) are captured with Scala 3
  macros (`SourceText`, `TypeName`, `ValName`). LF has them in its source text; this project needs
  them to export Scala to LF. State is a record of names and values, without type names.
- **Absent inputs** read as `None` (`getOption`) or fail on `get`. In C, inputs are persistent
  (an absent input keeps the last value). The reactor model only defines present values, so this
  is a target choice, not a semantic change.
