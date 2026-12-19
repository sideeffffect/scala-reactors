# Connections

A connection carries the value of a port to another port. It is declared in a container reactor
and spans one level of hierarchy. A **direct** connection (`->`) delivers the value at the tag it
was written. A **delayed** connection (`after d`) delivers it at a later tag. A **physical**
connection (`~>`) delivers it at a tag taken from the physical clock. A port has at most one
source.

| Artefact | Path |
|---|---|
| Spec | [`specs/003-connections.allium`](../../specs/003-connections.allium) |
| Scenarios | [`features/003-connections/`](../../features/003-connections/) |
| Code | `modules/core/src/reactors/Model.scala` (`Input`, `Output`, `Connection`, `Reactor.connect`, `connectPhysical`, `broadcast`, `connectAll`), `Assembly.scala` (`ChannelEdge`, direction check, "at most one source" check), `Engine.scala` (`setPort`, `flushDelayed`, `pileUp`) |
| Wiki | [Reactor Model](../../wiki/reactors/reactor-model.md), [LF Advanced Features](../../wiki/reactors/lf-advanced-features.md), [Runtime Implementation](../../wiki/project/runtime-implementation.md) |

## Declaring connections

```scala
final class Counter extends Reactor:
  val t: Timer^ = timer(Duration.Zero, 1.ms)
  val n: State.Of[Int, this.type]^ = state(0)
  val out: Output[Int]^ = output[Int]
  reaction(t).effects(out).writes(n) { n.update(_ + 1); out.set(n.get) }

final class Doubler extends Reactor:
  val in: Input[Int]^ = input[Int]
  val out: Output[Int]^ = output[Int]
  reaction(in).effects(out)(out.set(in.get * 2))

final class Sink extends Reactor:
  val in: Input[Int]^ = input[Int]
  reaction(in)(())

final class Pipeline extends Reactor:
  val c: Counter^ = child(Counter())
  val d: Doubler^ = child(Doubler())
  val s: Sink^ = child(Sink())
  connect(c.out, d.in)              // c.out -> d.in
  connect(d.out, s.in, 10.ms)       // d.out -> s.in after 10 ms
  // connectPhysical(d.out, s.in)   // d.out ~> s.in
  // broadcast(e.out, g.in)         // (e.out)+ -> g.in
```

```lf
main reactor {
  c = new Counter(); d = new Doubler(); s = new Sink()
  c.out -> d.in
  d.out -> s.in after 10 ms
}
```

## Where a connection may go

```mermaid
flowchart TB
  subgraph container["container (declares the connection)"]
    ci["input x"]
    co["output y"]
    subgraph a["child a"]
      ai["input"]
      ao["output"]
    end
    subgraph b["child b"]
      bi["input"]
      bo["output"]
    end
  end
  ci -->|down| ai
  ao -->|across| bi
  bo -->|up| co
```

- **ConnectionAccepted**: the source is an input of the container or an output of a child. The
  destination is an output of the container or an input of a child. A destination has at most one
  source: one connection, or the reactions of one reactor.

  `connect`, `connectPhysical` and `broadcast` check the value types at **compile time** (feature
  [034](034-safe-dsl.md), rule `ConnectionTypeMismatchRejected`). The direction and the level are
  checked by the assembly, with the errors below, for every connection (034 rule
  `ConnectionLevelRejected`). `connectDynamic` takes untyped ends, for programs built from data
  (the LF elaborator, random networks). The scenarios of this feature use `connectDynamic`.
  - `connectDynamic(Vector(s.in), Vector(t.in), ...)`: `main.s.in cannot be a source here`.
  - `connect(a.out, b.out)` through `connectDynamic`: `main.b.out cannot be a destination here`.
  - two connections into `s.in`: `port main.s.in has 2 sources; at most one is allowed`.
  - `e.out` to `m.d.in` (a grandchild's input): `main.m.d.in cannot be a destination here`.
    A connection never skips a level; the composite `m` must pass the value on.

A composite passes a value down and up at the same tag (LF `Hierarchy.lf`, `SendingInside.lf`):

```mermaid
flowchart LR
  e["main.e.out"] --> mi
  subgraph m["main.m"]
    mi["m.in"] --> di["m.d.in"]
    subgraph d["m.d (Doubler)"]
      di --> do["m.d.out"]
    end
    do --> mo["m.out"]
  end
  mo --> r["main.r.in"]
```

```scala
final class Middle extends Reactor:
  val in: Input[Int]^ = input[Int]
  val out: Output[Int]^ = output[Int]
  val d: Doubler^ = child(Doubler())
  connect(in, d.in)   // down: container input -> child input
  connect(d.out, out) // up: child output -> container output
```

Different widths on the two sides of a connection are a warning, as in LF; the surplus channels
stay unconnected (`WidthMismatchWarns` in [Banks and multiports](011-banks-and-multiports.md)).

## When the value arrives

```mermaid
sequenceDiagram
  participant W as writer (tag g)
  participant D as direct ->
  participant A as after d
  participant P as physical ~>
  W->>D: value at g
  D-->>D: present at g, readers run at g
  W->>A: final value at end of g
  A-->>A: present at g.delay(d)
  W->>P: value at g, physical time T
  P-->>P: present at (T + d, 0),<br/>or (g.time, g.microstep + 1) if that is not later
```

- **DirectConnectionDelivers**: the destination is present at the same tag, with the same value.
  Its reactions run at that tag, after the writer (see
  [Precedence and levels](004-precedence-and-levels.md)).
- **DelayedConnectionDelivers**: `after d` delivers the final value of the source at
  `tag.delay(d)` (see [Logical time](001-logical-time.md)). `after 0` is one microstep later.
  When two reactions write the port at one tag, the last write is delivered. Several messages can
  be in flight on one connection: with a counter every 1 s and `after 2 s`, the values arrive at
  2 s, 3 s, 4 s, ... in order (LF `AfterOverlapped.lf`).
- **PhysicalConnectionDelivers**: `~>` delivers at the physical time of sending plus the delay, at
  microstep 0. The tag is not deterministic. If that tag is not after the sending tag (fast mode
  runs ahead of the clock), the value comes one microstep later. The scenarios prove that the
  physical clock is used: a sender that is busy for 30 ms at startup (logical tag `(0, 0)`)
  records the physical time of sending, and the value arrives no earlier than that time plus the
  delay; a direct connection from the same sender still delivers at `(0, 0)`. In fast mode, a
  value sent at 10 s arrives at `(10 s, 1)`, not at `(10 s + d, 0)`.
- **PortsAreAbsentAtTheNextTag**: a port is present only at the tag of its value. A value that no
  reaction reads at that tag is lost.

```mermaid
gantt
  title Counter -> Doubler: direct vs after 10 ms (values 2, 4, ...)
  dateFormat x
  axisFormat %L ms
  section direct
  2 at (0, 0) :milestone, 0, 0
  4 at (1000, 0) :milestone, 1000, 0
  section after 10 ms
  2 at (10, 0) :milestone, 10, 0
  4 at (1010, 0) :milestone, 1010, 0
```

Invariants:

- **OneSourcePerPort**: two connections never share a destination.
- **FanOutDeliversOneValueAtOneTag**: one output connected to many inputs (or broadcast to all
  channels of a multiport) gives all of them the same value at the same tag.
- **DelayedMessagesArriveLater**: a delayed or physical connection never delivers at or before
  the sending tag.

## Deviations from upstream

- **Physical connection in fast mode.** The handbook says the physical time "will always exceed
  the logical time of the sender (unless fast is set to true)". With fast mode, this project
  moves a tag that is not later than the sending tag to the next microstep, so tags still
  increase. reactor-c `_lf_schedule` moves an event at the current time to the next microstep;
  it does not specify a physical tag that is before the current tag. This project treats both
  cases the same way.
- **Two events at one tag on one delayed connection** pile up to later microsteps, as for actions
  (see [Action Collision Semantics](../../wiki/reactors/action-collision-semantics.md) and
  [Logical actions](006-logical-actions.md)).
- Otherwise none: one source per destination, one level of hierarchy, `after 0` = one microstep
  and the physical tag rule are those of the LF handbook and the thesis.
