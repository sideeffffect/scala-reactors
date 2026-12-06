# Federated Execution

> Sources: lf-lang.org handbook, 2026; Bateni et al. (Xronos), 2022-07-19; Lee et al., 2023-02-15; Lee, 2025; Paladino, Li, Lee, 2026-01-29; reactor-c (lf-lang), 2026; LF blog, 2025-10-14
> Raw: [LF handbook: distributed execution](../../raw/distributed/lf-handbook-distributed-execution.md); [LF handbook: transient federates](../../raw/distributed/lf-handbook-transient-federates.md); [LF handbook: security](../../raw/distributed/lf-handbook-security.md); [Xronos](../../raw/distributed/2022-07-19-bateni-xronos.md); [CAL, Intelligent Computing](../../raw/distributed/2023-02-15-lee-cal-tiered-heterogeneous.md); [Logical time in actor systems](../../raw/distributed/lee-logical-time-in-actor-systems.md); [Maxwait paper](../../raw/distributed/2026-01-29-paladino-maxwait.md); [reactor-c net_common.h](../../raw/distributed/reactor-c-net-common-h.md); [reactor-c rti_common.h](../../raw/distributed/reactor-c-rti-common-h.md); [PR #583: maxwait default](../../raw/distributed/2026-06-06-reactor-c-pr583-maxwait-default-forever.md); [Blog: decentralized consistency](../../raw/distributed/2025-10-14-lf-blog-decentralized-consistency.md)

## Overview

A distributed Lingua Franca (LF) program is a **federation**. Each reactor instance directly inside
the `federated reactor` is a **federate**. The compiler makes one program per federate. The goal
is to keep reactor semantics across processes and hosts: every federate processes events in tag
order, so the distributed program has the same behavior as the single-process program. Two
coordinators do this. The **centralized** coordinator uses a server, the **RTI** (runtime
infrastructure), that grants tag advances. The **decentralized** coordinator uses synchronized
physical clocks and latency bounds (a PTIDES technique). Both give determinism only under
assumptions. When an assumption fails, the program gets a **fault**, not silent nondeterminism:
a deadline violation (centralized) or a **tardy** message (decentralized). The research
prototype was named **Xronos** (2022). The trade-off between the two coordinators is an instance of
the [CAL theorem](../determinism/cal-theorem.md).

## Vocabulary

| Term | Meaning |
|------|---------|
| Federation | The whole distributed program (`federated reactor X { ... }`). |
| Federate | One top-level reactor instance. One OS process. Can be in another target language. |
| RTI | Runtime infrastructure. A separate program. Coordinates startup, shutdown, clock sync; in centralized mode it also forwards all messages and grants tag advances. Name taken from HLA (IEEE 1516). |
| Logical connection `->` | Timestamps are preserved across the network (tag at receiver = tag at sender + `after` delay). |
| Physical connection `~>` | Sender's tag is discarded. Receiver assigns a new tag from its local physical clock, like a physical action. Nondeterministic. |
| Tardy message | A message with tag g that arrives after the receiver has already processed tag g or a larger tag. |
| STP violation | "Safe-to-process" violation: the handling of a tardy message. |

Targets (handbook, 2026): C, CCpp, Python and uC support federations. TypeScript supports only
centralized coordination. The uC (micro-LF) target has no RTI. It uses peer-to-peer gossip for
start time and clock sync, and only decentralized coordination.

## Startup, shutdown, membership

- **Start tag.** Each federate syncs its clock with the RTI, then sends a reading of its physical
  clock. The RTI takes the maximum, adds an offset (handbook: 1 s; Xronos paper: a value d based on
  measured delays and federation size) and broadcasts it. Each federate waits until its local
  clock reaches the start time. Option `-m <time>` rounds the start up to a multiple.
- **Shutdown** is a logical consensus. A federate that calls `lf_request_stop()` sends
  `STOP_REQUEST` with a tag. The RTI forwards it. Each federate answers with the same or a larger
  tag. The RTI broadcasts the maximum (`STOP_GRANTED`). All stop at that tag.
- **Federation ID** (`-i`): several federations can share hosts. The RTI rejects federates with a
  different ID.
- **Transient federates** (C, Python; 2026): mark an instance `@transient`. It need not be present
  at startup and can leave (`lf_stop()` stops only this federate) and rejoin. At least one federate
  must be persistent. The RTI computes an **effective start tag** for a late joiner (centralized:
  max of its join time, the federation start tag, one microstep after its last completed tag, one
  microstep after the last grant to any downstream federate, one microstep after the last message
  addressed to it). Timers in a transient federate are aligned to its effective start tag, not to
  the federation start. Use cases: devices that come and go, restart after a crash, hot swap.

## Centralized coordination (default)

Rule: a federate may not advance to tag g until the RTI promises that no message with a tag
less than g (or less than or equal to g, see below) will arrive. All messages on logical
connections go through the RTI. This makes the RTI a bottleneck and a single point of failure.

State kept by the RTI per federate f (Xronos paper, section IV-B):

- **LTC_f** (latest tag complete): f finished tag LTC_f and sent all outputs with tags up to it.
- **NET_f** (next event tag): earliest tag in f's event queue (∞ if empty, or the timeout).
- **TAG_f** (tag advance grant): the largest grant already sent to f.

Protocol:

1. f sends `NET` and `LTC` (originally one `NMR` message) at start and after each tag.
2. The RTI computes the **earliest incoming message tag**
   `EIMT_f = min over upstream u of ( min(EIMT_u, NET_u) + a_uf )`, where `a_uf` is the minimum
   `after` delay on connections u → f. With cycles this is a fixed-point equation; the RTI
   iterates to the maximal solution (exists when all `a_uf ≥ 0`).
3. If `EIMT_f ≥ NET_f` the RTI sends `TAG(NET_f)` (Xronos paper wording). Also, when f reports
   LTC, each downstream d may get `TAG(min_u(LTC_u + a_ud))`.
4. **TAG(g)** promises: no later message to f has a tag ≤ g. **PTAG(g)** (provisional TAG) is a
   weaker promise: no later message has a tag *< g*, but a message *at* g may still come. PTAG is
   needed for zero-delay cycles between federates. (Own reading, to verify in `rti_remote.c`: with a
   PTAG a federate may start tag g but must wait on inputs whose status at g is unknown, resolved
   by a message or a `PORT_ABSENT`.)
5. Current reactor-c (2026) details: the RTI keeps an all-pairs **minimum-delay matrix**
   (`min_delays`, rows upstream, columns downstream; FOREVER = no path) instead of only direct
   delays, computes EIMT as "smallest upstream NET plus least delay", and sends **DNET**
   (downstream next event tag) so a federate can skip NET messages that no downstream federate
   needs. The same RTI code is reused as a *local* RTI for **enclaves** (multiple coordinated
   schedulers inside one process).

Federates with physical actions cannot promise a NET ahead of their physical clock. They must
send NET messages repeatedly as physical time advances. This trades bandwidth for time
granularity.

Latency effect (handbook): let L be network latency, E clock offset, a the `after` delay. If
`E + L > a`, the receiver lags physical time by at least `E + L − a`. Local events at the
receiver are delayed too, which can break deadlines. Advice: make `after` delays on inbound
connections larger than the expected `E + L`. Without clock sync, logical time at a federate
slows to the slowest upstream clock.

Wire protocol (reactor-c `net_common.h`): one-byte message types over TCP, for example
`FED_IDS`=1, `TIMESTAMP`=2, `TAGGED_MESSAGE`=5, `NEXT_EVENT_TAG`=6, `TAG_ADVANCE_GRANT`=7,
`PROVISIONAL_TAG_ADVANCE_GRANT`=8, `LATEST_TAG_CONFIRMED`=9, `STOP_REQUEST`=10..12,
`P2P_TAGGED_MESSAGE`=18, clock sync `T1/T3/T4`=19..21 plus a coded probe (22),
`PORT_ABSENT`=23, `NEIGHBOR_STRUCTURE`=24. Tags are 8-byte time plus 4-byte microstep. At
startup each federate sends its neighbor structure (upstream IDs with minimum delays, downstream
IDs). Default RTI port 15045.

## Decentralized coordination

Federates send messages directly to each other (peer-to-peer sockets). The RTI only handles
startup, shutdown and clock sync. The technique extends **PTIDES** (see [PTIDES](ptides.md)),
which Google Spanner reinvented independently.

### Xronos formulation: safe-to-process (STP) offset

A federate f_i may advance to tag g = (t, m) only when its physical clock T_i ≥ t + S_i. Given
per-pair bounds:

- D_ij launch deadline (reaction that sends to j runs before t + D_ij),
- L_ij = D_ij − S_i launch lag,
- N_ij network latency bound,
- E_ij clock synchronization error bound,
- α_ij minimum `after` delay from i to j (∞ if no connection),

let `X_ij = L_ij + N_ij + E_ij − α_ij`. Then `S_j = max(0, max_i(S_i + X_ji))` (the paper writes X_ji; from
`M_ji = max(0, S_i + X_ij)` it should be X_ij). In max-plus
algebra this is `S = O ⊕ X S`, with solution `S = X* O` (Kleene star) when every cycle of X has
negative weight. Nonpositive cycle weight gives a unique minimal solution. The same max-plus form
reappears in the [CAL theorem](../determinism/cal-theorem.md).

### Current formulation: maxwait and absent_after (2025-2026)

The STP offset was renamed **STA** (safe to advance) and then **`maxwait`**. A second attribute,
**STAA**, became **`absent_after`**.

- An input is **known** up to tag g if a message with tag ≥ g arrived on it, or it is not connected.
- A federate may advance to g = (t, m) when (1) physical clock ≥ t and all inputs are known up to
  g, or (2) physical clock ≥ t + maxwait. In case (2) unknown inputs are assumed absent.
- Syntax: `@maxwait(10 ms)` before the instantiation; `@maxwait(forever)`; dynamic change with
  `lf_set_fed_maxwait(interval)` / `lf_get_fed_maxwait()` from a reaction.
- `@absent_after(d)` is put on a connection. After the federate has advanced to t, an input on
  that connection still unknown after d is assumed absent at t. It delays only the reactions that
  depend on that input. This enables request/response (RPC with futures) inside one tag.
- The microstep is ignored when deciding the timeout. Avoid microsteps on federate-to-federate
  connections.
- **Default changed.** Up to mid-2026 the default maxwait was 0. reactor-c PR #583 (merged
  2026-06-06) made the default `forever`, so that decentralized mode behaves like centralized mode
  by default. The default `absent_after` stays 0. Older papers and the 2026-04 maxwait blog say
  "default 0"; the current handbook says "default forever".
- STA vs. STP (CAL paper): STA is a threshold to *commit* to a tag advance. At that point the
  federate assumes it has seen all messages with tags *less than* g, but not necessarily all at g.
  STP (PTIDES) means all messages up to and including g. The distinction matters for replicated
  data stores.

Guidance from the handbook:

- `forever` is safe if the federate has no inputs, or one upstream federate and no local
  timers/actions, or if waiting for every input is acceptable. It is deterministic but blocks
  forever if an upstream federate dies.
- `0` is safe if there are no inputs, or every inbound connection has a large `after`, or only one
  input port and no local timers/actions.
- LET-like style: if each `after` exceeds E + L + D (D = sender lag, enforceable with a
  `deadline`), messages arrive before they are needed and `@maxwait(0)` is enough.

### Tardy messages and fault handling

```lf
reaction(in) {= /* normal */ =} tardy {= /* in->intended_tag has the original tag */ =}
```

A tardy message is delivered at the earliest possible tag, usually one microstep after the
current tag. Without a `tardy` handler the runtime prints an error and processes it anyway. An
empty `tardy` clause suppresses the error. Detection of a *missing* message in bounded time needs
a timer at the expected tag plus a finite maxwait: the timer reaction then checks `is_present`.

## Physical connections

`a.out ~> b.in` discards the sender's tag. The receiver tags the message with its local physical
time (plus `after` if given). No coordination is needed. Throughput was up to 7x higher than
logical connections in the Xronos microbenchmarks. Behavior is nondeterministic, like plain
actors or pub/sub.

## Clock synchronization

- Both coordinators depend on clocks: centralized for the start time and deadlines; decentralized
  for correctness of maxwait/STP.
- Options: host NTP (error can be hundreds of ms), PTP (hardware; preferred if available), or LF's
  built-in software sync with the RTI (`clock-sync: off | initial | on`). Built-in sync uses the
  technique of Geng et al. (coded probes). Options: `period` (default 5 ms), `trials` (10),
  `attenuation` (10), `test-offset`, `local-federates-on`.
- Xronos measured built-in clock-sync error generally below 10 µs on a LAN.
- A key fact from the CAL paper: for one-way communication, clock synchronization error is
  indistinguishable from network latency.

## Security

Default: no authentication, no encryption. C and Python targets have pluggable secure backends
(TLS, SST) that authenticate federates and encrypt messages.

## Measured costs (Xronos, 2022)

- Autoware.Auto (ROS 2) case study: ROS 2 pub/sub showed node-to-node and multi-node
  inconsistency (for example, the MPC controller saw on average 2.48 kinematic-state messages per
  trajectory and had to realign frames). Xronos removed these by tag alignment.
- End-to-end latency: centralized coordination was much higher; decentralized was "manageable,
  but not negligible", about the same as all-physical connections.
- Microbenchmarks vs ROS 2 and MQTT (PC, Jetson AGX Xavier, two-node system): decentralized
  Xronos matched or exceeded throughput, except one pattern (S3, strict alignment at the sink)
  where MQTT was higher. Centralized was slower (extra control messages, RTI bottleneck).
- STP-offset experiment: no errors for periods down to 1 ms with a 5 ms offset; at periods of
  100 µs and below, the offset had to be several seconds for zero errors.
- Federated runtime ≈ 8100 lines of C, sockets.

## Relevance for a Scala 3 implementation

Conjectures and design notes (own assumptions, not from sources):

- Model federates as separate reactor graphs, each with its own scheduler, linked by
  "network sender/receiver" reactions. The LF code generator does exactly this: a receiver is a
  reaction triggered by a logical action scheduled on message receipt with the message's tag.
- The coordinator can be a pluggable strategy: `Centralized(rti)`, `Decentralized(maxwait,
  absentAfter)`, `Physical`. Tag-advance permission is a function from (input port status, physical
  clock) to "may advance to g".
- Start with an in-JVM transport (queues with injected latency) and a virtual clock. This gives
  deterministic tests of the coordination protocol itself (see
  [JVM reactor landscape](../scala/jvm-reactor-landscape.md) for TestControl-style simulated time).
- The RTI EIMT fixed point and the STP max-plus solution are small pure functions. They are easy
  to property-test.

## Open questions

- Exact current RTI algorithm for EIMT with zero-delay cycles and PTAG (the Xronos paper predates
  PTAG). Read `rti_common.c` before implementing.
- How should transient federates interact with a deterministic test harness?
- Can a JVM runtime get clock-sync error near the 10 µs Xronos figure, or does GC jitter dominate?

## See Also

- [Federation Implementation](../project/federation-implementation.md): the Scala runtime's version
- [PTIDES and Spanner](ptides.md)
- [Maxwait coordination patterns](maxwait-patterns.md)
- [CAL theorem](../determinism/cal-theorem.md)
- [Parallel discrete-event simulation](parallel-discrete-event-simulation.md)
- [Reactor model](../reactors/reactor-model.md)
- [LF advanced features](../reactors/lf-advanced-features.md)
- [Logical time](../determinism/logical-time.md)
- [Dynamism, location transparency and supervision](../concurrency/dynamism-location-supervision.md) (federate failure, transient federates)
- [Reactor runtimes](reactor-runtimes.md)
- [Actors vs reactors](../concurrency/actors-vs-reactors.md)
