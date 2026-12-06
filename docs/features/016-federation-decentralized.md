# Federation and Decentralized Coordination

A **federation** is a distributed reactor program. Each top-level instance is a **federate**. A
federate runs as its own program, on its own host. Values cross between federates only through
**links**. A link keeps the tag: the receiver sees a value at the sender's tag plus the `after`
delay. In **decentralized** coordination the federates send messages directly to each other. A
federate waits for its inputs up to its **maxwait**. A message that comes later is **tardy**.

| Artefact | Path |
|---|---|
| Spec | [`specs/016-federation-decentralized.allium`](../../specs/016-federation-decentralized.allium) |
| Scenarios | [`features/016-federation-decentralized/`](../../features/016-federation-decentralized/) |
| Code | `modules/core/src/reactors/Federation.scala` (`Federation`, `Federate`, `link`, `Codec`), `FederateLink.scala`, `Engine.scala` (`Coordinator`), `LfOptions.scala` (`federationRole`, `federateIndex`); drivers `runFederation`, `runFederate` in `modules/runtime-typelevel/src/reactors/typelevel/Runtime.scala` and `modules/runtime-zio/src/reactors/zio/Runtime.scala` |
| Steps | `modules/features/test/src/reactors/features/steps/FederationSteps.scala` |
| Wiki | [Federation Implementation](../../wiki/project/federation-implementation.md), [Federated Execution](../../wiki/scheduling/federated-execution.md), [Maxwait Coordination Patterns](../../wiki/scheduling/maxwait-patterns.md) |

Related features: [017 Centralized coordination](017-federation-centralized.md) (the RTI, stop
consensus), [018 Transports](018-transports.md), [019 Feature interplay](019-feature-interplay.md).

## Declaring a federation

```lf
target C { coordination: decentralized }
federated reactor Pipeline {
  src = new Source()
  relay = new Relay() at 10.0.0.2
  @maxwait(10 ms) sink = new Sink()
  src.out -> relay.in
  @absent_after(2 ms) relay.out -> sink.in after 5 ms
}
```

```scala
final class Pipeline extends Federation(Coordination.Decentralized):
  val src   = federate(Source())
  val relay = federate(Relay(), at = Host("10.0.0.2"))
  val sink  = federate(Sink(), maxwait = Some(10.ms))   // None = forever (the default)
  link(src.out(_.out), relay.in(_.in))                  // needs a given Codec[Int]
  link(relay.out(_.out), sink.in(_.in), after = Some(5.ms), absentAfter = 2.ms)
```

- A federate's ports are reachable only through `out(_.port)` and `in(_.port)`. A plain
  `connect` between two federates is an assembly error ("use `link`").
- A link needs a `Codec[T]` at compile time. Givens exist for `Int`, `Long`, `Double`, `Boolean`,
  `String` and `Unit`; `Codec.via` builds one through another type.
- A plain `run` of a federation is an error. Use `runFederation` (all federates and the RTI in
  one process) or `runFederate` (one federate).

```mermaid
flowchart LR
  subgraph src [federate src]
    S[Source]
  end
  subgraph relay [federate relay]
    R[Relay]
  end
  subgraph sink [federate sink, maxwait 10 ms]
    K[Sink]
  end
  S -- "link, Codec[Int]" --> R
  R -- "link after 5 ms, absent_after 2 ms" --> K
```

## When a federate may start a tag

A federate may start tag g = (t, m) when every input is **known** up to g: a message at or after
g came, or the sender said "absent". In real time it may also start when physical time passes
t + maxwait. Then it assumes the unknown inputs absent. Inside a tag, a link input read at a
level must be known, or its deadline t + maxwait + max(0, absent_after − after) must pass.

```mermaid
stateDiagram-v2
  [*] --> Waiting: next event at tag g
  Waiting --> Running: every input known below g
  Waiting --> Running: real time and physical ≥ t + maxwait\n(unknown inputs assumed absent)
  Running --> Running: link input known at g,\nor its absent_after deadline passed
  Running --> [*]: tag done; outputs sent per level
```

| maxwait | Fast mode | Real time |
|---|---|---|
| forever (`None`, default) | waits for all inputs | waits for all inputs: deterministic; blocks if a sender dies |
| `d` | ignored (forever) | waits at most d past the tag's time; later messages are tardy |
| `0` | ignored (forever) | does not wait; any latency makes messages tardy |

## Tardy messages

A message for a tag the receiver has already passed (or resolved) is tardy. The runtime delivers
it one microstep after the current tag. The receiving port knows the intended tag. A reaction with
a `.tardy { }` handler runs the handler instead of its body.

```scala
reaction(in).effects(seen, late)(seen.set(in.get))
  .tardy(late.set(intendedTag(in).get.relativeTo(startTime).time))
```

```mermaid
sequenceDiagram
  participant Src as relay (sender)
  participant Net as network (60 ms)
  participant Sink as sink (maxwait 0)
  Src->>Net: Msg for (10 ms, 0)
  Note over Sink: physical ≥ 10 ms + 0: start (10 ms, 0),<br/>input assumed absent
  Net->>Sink: Msg for (10 ms, 0) arrives at 70 ms
  Note over Sink: tardy: delivered at (current, +1),<br/>tardy handler sees intended (10 ms, 0)
```

## Process roles

A generated `main` of a federation runs all federates and the RTI in one process by default.
`--rti` runs only the RTI; `--federate <index|name>` runs one federate (over TCP). The other flags
(`-f`, `-o`, `-k`, `-w`, `--trace`) stay. `--rti` with `--federate` is an error; `--federate`
needs a value; an unknown name lists the federates.

## Rules

- **PlainConnectionBetweenFederatesRejected**: a plain connection between two federates is an
  assembly error.
- **PlainRunOfFederationRejected**: a federation runs only through the federated runners.
- **LinkKeepsTheTag**: the receiver sees the value at the sender's tag plus `after`.
- **UnknownInputAssumedAbsent**: in real time, with a finite maxwait, an input still unknown at
  t + maxwait (+ absent_after inside the tag) is assumed absent.
- **TardyMessageDeliveredLate**: a message for a passed tag is delivered one microstep after the
  current tag, with its intended tag; the `tardy` handler runs.
- **ProcessRoleFromFlags**, **FederateSelected**: the role flags of a generated `main`.

Invariants:

- **CodecRoundTrip**: the receiver reads the value the sender wrote.
- **DecentralizedEqualsTwin**: with maxwait forever or in fast mode, the federation gives the
  trace of the program without federates, and every federate ends at the twin's final tag.
- **TardyNotBeforeIntended**: a tardy message is handled at or after its intended tag.

## Deviations from upstream

- **Fast mode ignores maxwait.** In this runtime fast mode never reads the physical clock, so a
  finite maxwait has no meaning there; it acts as forever. Fast-mode runs are then exact (a
  scenario checks that no message is tardy). Upstream maxwait is defined only against the
  physical clock.
- **Tardy under a supervisor.** Without a handler, LF and this runtime run the body and report the
  tardy message on stderr. Under a supervisor (no upstream) the message is also a `Fault.Tardy`
  ([Feature interplay](019-feature-interplay.md)).
- **Horizons instead of STA expiry.** Decentralized federates also publish `Known(e, h)` horizons
  (null messages, Chandy–Misra) at the end of each tag and on a 5 ms heartbeat. reactor-c relies
  on STA/maxwait expiry and `PORT_ABSENT` only. This adds traffic but not behaviour: the tags
  and values are the same.
- **Default maxwait is forever**, as reactor-c since PR #583 (2026-06-06). Older papers say 0.
- **No clock synchronization.** All nodes share one host clock in the tests. LF has PTP-like
  synchronization with the RTI.
- **Codec at compile time.** LF serializes by the target type (C structs, protobufs); here a
  link needs a `Codec[T]` given, so a missing codec is a compile error.
