# Centralized Coordination, the RTI and Stop Consensus

In **centralized** coordination a server, the **RTI** (runtime infrastructure), controls time.
Every link message goes through the RTI. A federate may start a tag only when the RTI grants it.
**TAG(g)** promises that no message at or below g can still come. **PTAG(g)** promises only "none
below g"; it lets a zero-delay cycle between federates progress, and only such a cycle gets it. In both coordinations the RTI
fixes the start time and runs **stop consensus**, so that all federates end at one tag.

| Artefact | Path |
|---|---|
| Spec | [`features/017-federation-centralized/017-federation-centralized.allium`](017-federation-centralized.allium) |
| Scenarios | [`features/017-federation-centralized/federation-centralized.feature`](federation-centralized.feature) |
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
  val cp = Federate(CountPrint())
  val d  = Federate(Doubler())
  override def children = Vector(cp, d)
  override def connections = Vector(
    link(cp.out(_.req), d.in(_.in)),
    link(d.out(_.out), cp.in(_.resp))
  )
```

Centralized is the default, as in upstream LF (since 2026-12-07): `coordination` may be left out
in LF, and `Federation()` in the DSL is centralized.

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
  C --> D{for each federate f with NET n}
  D -->|"no upstream connected"| F["TAG(forever)"]
  D -->|"LTC bound b = min strict(LTC + delay) ≥ n"| L["TAG(b)"]
  D -->|"EIMT > n"| T["TAG(latest tag before EIMT)"]
  D -->|"EIMT = n, f in a zero-delay cycle,<br/>strict EIMT > n"| P["PTAG(n)"]
  D -->|"else"| W[no grant: wait]
  L & T & P & F --> S{"above the last TAG<br/>and the last PTAG?"}
  S -->|yes| G[send]
  S -->|no| W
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
  RTI->>Sink: TAG (55 ms - 1 ns, largest microstep)
```

## Physical actions and the NET

A federate with a physical action may produce an output at any physical time. An event of the
action reaches an output link no earlier than the least delay d on a path from the action to that
output (min delays of physical and logical actions, `after` of local connections). So its NET is
at most (clock + d - 1 ns, 0) (reactor-c `bounded_NET` with
`min_delay_from_physical_action_to_federate_output`). The federate republishes it on demand (see
below). A physical action without a path to an output does not bound the NET: the federate claims
its next queued event. A watchdog expiry and the input of a physical link are physical sources too
(d from them on). Decentralized federates bound the horizons of their outputs the same way.

```mermaid
flowchart LR
  P["physical action<br/>min delay 30 ms"] --> R[reaction] --> O[output link]
  O -. "NET ≤ clock + 30 ms - 1 ns" .-> RTI
```

**NET on demand.** When the RTI cannot grant a federate its NET, it sends `PullNet(needed)` to each
upstream federate with such a floor whose NET is below the tag that the grant needs (the NET plus
one microstep, less the link delay), and on to the federates upstream of those. The federate
republishes its NET at once and arms one republish at the physical time when its floor reaches
the tag. A federate without a floor is never pulled: its NET moves only with logical progress,
which sends it anyway. This replaces a 5 ms heartbeat (decision 2026-12-07): with an idle sender
and a receiver that waits only at the timeout tag, 5 NETs and 7 horizons in 100 ms instead of 23
and 23.

```mermaid
sequenceDiagram
  participant P as federate 0 (idle, physical action)
  participant RTI
  participant S as federate 1 (timer 10 ms)
  S->>RTI: NET 30 ms
  Note over RTI: EIMT(1) = NET(0) ≤ 30 ms: no grant
  RTI->>P: PullNet(30 ms + 1 µstep)
  P->>RTI: NET (clock - 1 ns), then at the armed time NET above 30 ms
  RTI->>S: TAG
```

A physical event scheduled later gets a tag at or above every bound the federate already
claimed: reactor-c reads the clock for `lf_schedule` under the mutex that `bounded_NET` holds. This
runtime records the claimed bound under the coordinator lock. It stamps each physical event no
lower, and counts events drained from the inbox but not yet in the NET.

```mermaid
sequenceDiagram
  participant T as action thread
  participant F as federate 1
  participant RTI
  participant G as federate 0
  T->>T: reads clock: 794 us
  F->>RTI: NET 835 us (clock)
  RTI->>G: PTAG 811 us (EIMT = its NET)
  T->>F: event: tag max(794, 835) = 835 us
  Note over F,RTI: without the floor the event got 794 us:<br/>the NET went back and the message to G was tardy
```

LF `StpViolation.lf` (two federates in a zero-delay cycle, each with a physical action that fires
ten times) hung that way before the fix, about every second run of the suite; now each receiver
gets all ten values.

A link whose destination has no reader must still be resolved before the federate completes the
tag (reactor-c: its network input reaction holds the tag). Else the federate sends an LTC past a
message on its way, and the RTI keeps that message in transit for good: LF
`DisconnectedInput.lf` hung so.

## Start and stop

- **Start.** Each federate first builds its program (schedulers, coordinator), then sends
  `Hello(clock)`, as reactor-c initializes its reactors before it connects to the RTI. When all
  have, the RTI sends `Start(max(clocks) + startDelay)` once. On `Start` the federate sets its
  start tag and its first events (startup, timers; reactor-c `_lf_initialize_start_tag`), then
  takes frames from the network and runs.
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
- **RtiGrantsTag**: as reactor-c `tag_advance_grant_if_safe`, in this order: TAG(forever) when
  no upstream is connected; TAG(b) when the LTC bound b (the least upstream LTC delayed strictly,
  `lf_delay_strict`: `after d` gives (LTC + d - 1 ns, largest microstep)) is at or above the NET;
  TAG(the latest tag before the EIMT, `lf_tag_latest_earlier`) when the EIMT is above the NET. The
  grant may be past the NET: the federate advances up to it without a new grant (sink: NET 20 ms,
  TAG just before 55 ms). A grant is sent only above the last TAG and the last PTAG (reactor-c
  `notify_tag_advance_grant`); only in centralized coordination. All comparisons are on whole
  tags (reactor-c `lf_tag_compare`), not on times.
- **RtiGrantsProvisionalTag**: PTAG(g) when EIMT = g, the federate is on a cycle of links
  without `after` (reactor-c `is_in_zero_delay_cycle`), and the strict EIMT (over upstreams
  outside such cycles, reactor-c `eimt_strict`) is above g; once per tag; only centralized. A
  pipeline relay with EIMT = NET gets no PTAG; it waits for its upstream's LTC and then gets TAG.
  Ported LF test: `LoopDistributedCentralizedPrecedence.lf` (period 10 ms here), fast and real
  time: in the cycle, reaction(in) runs before the later reaction(t) at every tag.
- **NetBoundedByPhysicalPath**: a federate with a path from a physical source to an output link
  claims as NET at most (clock + least delay on the path - 1 ns, 0); a min delay of 30 ms gives
  NETs above the clock and below clock + 30 ms. Without such a path, the NET is the next queued
  event (here the timeout).
- **NetOnDemand**: when a grant waits, the RTI pulls the NET of each upstream federate with a
  physical floor (and of those upstream of it); the federate republishes now and when its floor
  reaches the tag. A federate without a floor is never pulled (requires 1). The scenario runs
  without a timeout: the receiver stops the federation at its 100 ms tick, and without NET pulls
  the RTI never grants it its 10 ms tick, so the run blocks (checked with pulls off). It does not
  bound the receiver's lag, which CPU load alone can exceed.
- **PhysicalEventNotBelowClaimedNet**: a physical event gets a tag at or above every NET bound
  its federate claimed; the NET never goes back. A watchdog expiry counts as a physical event: its
  logical actions and its reaction stay at or above the bound. Ported LF test: `StpViolation.lf`.
- **StopRequestOpensRound**, **StopGrantedAtLargestReply**: stop consensus, both coordinations.

Invariants:

- **CentralizedEqualsTwin**: a centralized federation gives the trace and final tags of the
  program without federates, also in real time and for zero-delay cycles. Ported LF tests:
  `DistributedLoopedAction.lf` (ten values per time in superdense time cross the RTI with their
  microsteps) and `DisconnectedInput.lf` (a federate loop where one input has no reaction), fast
  and real time. Also with deadline priority: in the receiving federate a reaction with a
  deadline at level 1 runs before an independent one at level 0 (20 ms per link message).
- **FederatesStopAtOneTag**: after a stop request every federate ends at one tag, never before
  the twin's. Centralized, or without `after` delays: exactly the twin's. Ported LF tests:
  `DistributedStop(Decentralized).lf` ends both federates at (1 us, 1),
  `DistributedStopZero(Decentralized).lf` at (0, 1), in both coordinations, fast and real time.
  Decentralized with `after d`: from the twin's final tag (t, m) up to (t + d, m), because a
  receiver may begin a tag up to d past the stop tag before the query reaches it and then replies
  with that tag plus one microstep (reactor-c counteroffer). The trace up to the twin's final tag
  is the twin's. Decentralized in real time, an input at a stop tag from a stop request may be
  assumed absent (016 rule InputAbsentAtRequestedStopTag; LF `DistributedStop.lf`'s receiver does
  not check it); then the trace before the stop tag is the twin's. A stop that is ignored ends at the timeout and fails every check. More ported
  tests, both coordinations, fast and real time: `PingPongDistributed.lf` (ten round trips in
  microsteps, both federates end at (0, 10)) and `StopAtShutdown.lf` (stop requests in shutdown
  reactions do not extend the run; it ends at the timeout). The program without federates of
  `StopAtShutdown` ends earlier, one microstep after its last event, because reactor-c forces
  `keepalive` only for federates; so that scenario has no twin check.

## Deviations from upstream

- **No minimum-delay matrix and no DNET.** Current reactor-c keeps an all-pairs minimum-delay
  matrix and sends downstream-next-event-tags so that federates skip useless NETs. This RTI
  computes EOT as a fixed point over the direct upstream sets each time. Same grants, more work.
- **Start delay 0 in most tests.** reactor-c waits `DELAY_START` (1 s) after the latest clock,
  and so does a generated program (`LfMain.startDelay`). Most scenarios use 0 because all nodes
  share one clock. The `StpViolation` port uses 100 ms: a JVM is slow at its first tags (class
  loading, JIT), and the delay absorbs that as `DELAY_START` does. Measured 2026-12-06 in a cold
  JVM: the build took 40-50 ms (now before the hello, so outside the start delay); the startup
  reaction still ran 40-90 ms after the start time (up to 254 ms under 16 CPU burners).
- **No clock synchronization, no federation id, no transient federates.**
- **More physical sources.** reactor-c computes the bound from physical actions only (LF
  `FederateInstance.findOutputsConnectedToPhysicalActions`). This runtime also counts watchdogs
  and inputs of physical links as sources: they schedule from a physical clock outside the event
  queue, as a physical action does. Without them the NET could pass a watchdog expiry. reactor-c
  also inserts dummy events every `ADVANCE_MESSAGE_INTERVAL`; this runtime republishes the NET when
  the RTI pulls it (`PullNet`, own frame) and when its floor reaches the pulled tag. Same tags.
- **Decentralized horizons.** LF generates the minimum delay only for centralized federates. This
  runtime also bounds the output horizons of decentralized federates by it, so that an output
  of a federate with a slow physical path is known absent sooner. Same tags.
- **Stop cap.** While a stop is pending, a federate caps its horizons and NET at the stop bound so
  that zero-delay paths cannot run past it. reactor-c has no such cap; it reduces how far past the
  twin's stop tag a decentralized federation may end.
- **A slow watchdog handler is a cost of the platform.** Handlers are pure: a handler cannot
  sleep (LF `lf_sleep`). The 8 ms of the handler of `WatchdogNet` is a cost of the platform
  (`BodyTime.Virtual`, by the watchdog's fqn): the handler thread waits it out under the owner's
  lock, so the owner's reactions stay excluded as for a handler that computes.
