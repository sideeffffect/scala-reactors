# Centralized Coordination, the RTI and Stop Consensus

In **centralized** coordination a server, the **RTI** (runtime infrastructure), controls time.
Every link message goes through the RTI. A federate may start a tag only when the RTI grants it.
**TAG(g)** promises that no message at or below g can still come. **PTAG(g)** promises only "none
below g"; it lets a zero-delay cycle between federates progress, and only such a cycle gets it. In both coordinations the RTI
fixes the start time and runs **stop consensus**, so that all federates end at one tag.

| Artefact | Path |
|---|---|
| Spec | [`specs/017-federation-centralized.allium`](../../specs/017-federation-centralized.allium) |
| Scenarios | [`features/017-federation-centralized/`](../../features/017-federation-centralized/) |
| Code | `modules/core/src/reactors/Rti.scala` (`Rti`: `grants`, `eot`, `stopReady`), `Engine.scala` (`Coordinator`), `Transport.scala` (`Frame`) |
| Steps | `modules/features/test/src/reactors/features/steps/CentralizedSteps.scala` (`CaptureTransport` feeds the RTI by hand) |
| Wiki | [Federation Implementation](../../wiki/project/federation-implementation.md), [Federated Execution](../../wiki/scheduling/federated-execution.md) |

## Declaring centralized coordination

```lf
target C { coordination: centralized }
federated reactor Loop { cp = new CountPrint(); d = new Doubler()
  cp.req -> d.in
  d.out -> cp.resp }
```

```scala
final class Loop extends Federation(Coordination.Centralized):
  val cp = federate(CountPrint())
  val d  = federate(Doubler())
  link(cp.out(_.req), d.in(_.in))
  link(d.out(_.out), cp.in(_.resp))
```

## What the RTI knows

Per federate f the RTI keeps:

| Name | Frame | Meaning |
|---|---|---|
| NET | `Net(f, tag)` | next event tag: the earliest tag in f's queue |
| LTC | `Ltc(f, tag)` | latest tag completed: f has sent every output up to it |
| in transit | (forwarded `Msg`) | tags of messages forwarded to f and not yet completed there |
| EIMT | (computed) | earliest tag at which an upstream may still send to f |

EOT(f) = min(NET(f), in-transit tags of f, EOT(upstream) + delay), a fixed point over the static
upstream sets. EIMT(f) = min over upstreams u of EOT(u) + delay(u → f).

```mermaid
flowchart TD
  A[frame arrives: Hello, Net, Ltc, Msg, Done] --> B[update NET / LTC / in-transit]
  B --> C[compute EOT fixed point]
  C --> D{for each federate f with NET g}
  D -->|"all upstream LTC + delay ≥ g, or EIMT > g"| T["TAG(g) if not granted yet"]
  D -->|"EIMT = g, f in a zero-delay cycle,<br/>strict EIMT > g"| P["PTAG(g) if not granted yet"]
  D -->|"else"| W[no grant: wait]
```

## Messages in transit

A NET that a federate sent before a message reached it must not hide that message. So the RTI
keeps the tag of each forwarded message until the receiver's LTC passes it (reactor-c
`in_transit_message_tags`).

```mermaid
sequenceDiagram
  participant Src as src
  participant RTI
  participant Relay as relay
  participant Sink as sink
  Src->>RTI: NET 50 ms
  Src->>RTI: Msg for 10 ms (to relay)
  RTI->>Relay: Msg for 10 ms (in transit: 10 ms)
  Relay->>RTI: NET 100 ms (sent before the Msg arrived)
  Sink->>RTI: NET 20 ms
  Note over RTI: EOT(relay) = min(100, 10, 50) = 10 ms<br/>EIMT(sink) = 15 ms < 20 ms: no grant
  Relay->>RTI: LTC 10 ms
  Note over RTI: in transit cleared; EIMT(sink) = 55 ms
  RTI->>Sink: TAG 20 ms
```

## Start and stop

- **Start.** Each federate sends `Hello(clock)`. When all have, the RTI sends
  `Start(max(clocks) + startDelay)` once.
- **Stop consensus.** A `StopRequest(t)` opens one round: the RTI sends `StopQuery(t)` to every
  live federate. Each answers with a tag at or after t and after what it has already begun, and
  from then on does not reach its answer before the grant (reactor-c tag barrier,
  `_lf_increment_tag_barrier_locked`); the requester does not reach its own proposal either. When
  every live federate has replied, the RTI sends `StopGranted(max)`. A second request during the
  round, or after the grant, opens no new round. A federate that has resigned (`Done`) need not
  reply.

```mermaid
sequenceDiagram
  participant F0 as federate 0
  participant RTI
  participant F1 as federate 1
  participant F2 as federate 2
  F0->>RTI: StopRequest(20 ms)
  RTI->>F0: StopQuery(20 ms)
  RTI->>F1: StopQuery(20 ms)
  RTI->>F2: StopQuery(20 ms)
  F0->>RTI: StopReply(20 ms)
  F1->>RTI: StopReply(25 ms)
  F2->>RTI: StopReply(20 ms)
  RTI->>F0: StopGranted(25 ms)
  RTI->>F1: StopGranted(25 ms)
  RTI->>F2: StopGranted(25 ms)
```

## Rules

- **RtiFixesStartTime**: the start is the latest clock plus the start delay, sent once, after
  every federate has said hello.
- **RtiCountsMessagesInTransit**, **LtcClearsMessagesInTransit**: forwarded messages count for
  EOT until the receiver completes their tag (tag order: LTC (t, 0) keeps a message for (t, 1)).
- **RtiGrantsTag**: TAG(g) when every upstream has LTC + delay ≥ g or EIMT > g; once per tag;
  only in centralized coordination. All comparisons are on whole tags (reactor-c
  `lf_tag_compare`), not on times.
- **RtiGrantsProvisionalTag**: PTAG(g) when EIMT = g, the federate is on a cycle of links
  without `after` (reactor-c `is_in_zero_delay_cycle`), and the strict EIMT (over upstreams
  outside such cycles, reactor-c `eimt_strict`) is above g; once per tag; only centralized. A
  pipeline relay with EIMT = NET gets no PTAG; it waits for its upstream's LTC and then gets TAG.
  Ported LF test: `LoopDistributedCentralizedPrecedence.lf` (period 10 ms here), fast and real
  time: in the cycle, reaction(in) runs before the later reaction(t) at every tag.
- **StopRequestOpensRound**, **StopGrantedAtLargestReply**: stop consensus, both coordinations.

Invariants:

- **CentralizedEqualsTwin**: a centralized federation gives the trace and final tags of the
  program without federates, also in real time and for zero-delay cycles. Ported LF test:
  `DistributedLoopedAction.lf` (ten values per time in superdense time cross the RTI with their
  microsteps), fast and real time.
- **FederatesStopAtOneTag**: after a stop request every federate ends at one tag, never before
  the twin's. Centralized, or without `after` delays: exactly the twin's. Ported LF tests:
  `DistributedStop(Decentralized).lf` ends both federates at (1 us, 1),
  `DistributedStopZero(Decentralized).lf` at (0, 1), in both coordinations, fast and real time.
  Decentralized with `after d`: from the twin's final tag (t, m) up to (t + d, m), because a
  receiver may begin a tag up to d past the stop tag before the query reaches it and then replies
  with that tag plus one microstep (reactor-c counteroffer). The trace up to the twin's final tag
  is the twin's. A stop that is ignored ends at the timeout and fails every check.

## Deviations from upstream

- **TAG value.** This RTI grants TAG(NET). reactor-c grants the tag just before the EIMT
  (`lf_tag_latest_earlier(t_d)`), which can be later, so a federate may need fewer grant frames
  there. Same tags.
- **No minimum-delay matrix and no DNET.** Current reactor-c keeps an all-pairs minimum-delay
  matrix and sends downstream-next-event-tags so that federates skip useless NETs. This RTI
  computes EOT as a fixed point over the direct upstream sets each time. Same grants, more work.
- **Start delay 0 in tests.** LF waits about 1 s after the latest clock. Tests use 0 because all
  nodes share one clock.
- **No clock synchronization, no federation id, no transient federates.**
- **Stop cap.** While a stop is pending, a federate caps its horizons and NET at the stop bound so
  that zero-delay paths cannot run past it. reactor-c has no such cap; it reduces how far past the
  twin's stop tag a decentralized federation may end.
