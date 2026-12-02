# CAL Theorem (Consistency, Availability, apparent Latency)

> Sources: Lee, Bateni, Lin, Lohstroh, Menard, 2021-09-16; Lee et al. (Intelligent Computing), 2023-02-15; Lee, Akella, Bateni, Lin, Lohstroh, Menard, 2023-01-21; Paladino, Li, Lee, 2026-01-29; Lee, 2025
> Raw: [Quantifying and generalizing CAP](../../raw/distributed/2021-09-16-lee-quantifying-generalizing-cap.md); [CAL in tiered heterogeneous systems](../../raw/distributed/2023-02-15-lee-cal-tiered-heterogeneous.md); [Consistency vs availability in real-time systems](../../raw/distributed/2023-01-21-lee-consistency-availability-realtime.md); [Maxwait paper](../../raw/distributed/2026-01-29-paladino-maxwait.md); [Logical time in actor systems](../../raw/distributed/lee-logical-time-in-actor-systems.md)

## Overview

Brewer's CAP theorem says: under network **P**artition, a distributed system must give up
**C**onsistency or **A**vailability. Lee et al. replace the binary "partition" with a quantity,
**apparent latency L**, and also quantify C and A as time intervals. The result is the **CAL
theorem**: unavailability is a linear function (in max-plus algebra) of processing offsets,
latencies and tolerated inconsistency. A partition is just L = ∞. The theorem is the theoretical
basis of LF's coordination choices: centralized coordination and `maxwait = forever` keep
consistency and pay in availability; finite `maxwait` and `after` delays trade some consistency
for bounded unavailability. It also shows that **clock synchronization error is indistinguishable
from network latency**.

## Setting

- A trace of N sequential processes. Each event k has a tag g_k (logical time) and a physical
  time T_k (local clock reading when processing starts). Tags are nondecreasing and physical
  times increasing within a process.
- τ(g) maps a tag to a timestamp (in LF, τ((t, m)) = t).
- Event kinds: read, write (local update of shared variable x), send, accept (receive of a remote
  update). An external input gets a tag with τ(g) = local clock reading.
- Each process handles events in tag order. This gives **causal consistency** (Schwartz and
  Mattern causality = Lamport happened-before).

## Definitions (all values are time intervals)

1. **Inconsistency** C_ij: for each write on j with tag g_j and its accept on i with tag g_i,
   `C_ij = max(τ(g_i) − τ(g_j))`. C_ij = 0 for all pairs is **strong consistency**. Bounded C_ij is
   **eventual consistency** with a known bound. No accept event gives C_ij = ∞.
2. **Unavailability** A_i: for read events triggered by user requests,
   `A_i = max(T_i − τ(g_i))`: how long after the request the response is computed. This follows
   Kleppmann's critique: availability is a response time, not a percentage. A failed request has
   A = ∞.
3. **Processing offset** O_i: the same measure for write events triggered by local external
   inputs. It is the wait needed to process earlier-tagged events first.
4. **Apparent latency** L_ij: `max(T_i − τ(g_j))` from an external write on j to its accept on i.
   It mixes two clocks, so it can even be negative. It decomposes as
   `L_ij = O_j + X_ij + N_ij + E_ij` (execution time overhead, network latency, clock-sync error).
   The last three always appear as a sum, so they are indistinguishable.

## The theorem

Worst-case unavailability at process i:

```
A_i = max( O_i , max_j ( L_ij − C_ij ) )
```

Max-plus form. Let `Γ_ij = L_ij − C_ij − O_j = X_ij + N_ij + E_ij − C_ij`. With ⊕ = max and
⊗ = +, and I the max-plus identity (0 on the diagonal, −∞ elsewhere):

```
A = O ⊕ Γ O = (I ⊕ Γ) O
```

The proof follows directly from the definitions. Γ encodes the communication topology and the
heterogeneous latencies (TSN links, Wi-Fi, WAN, NTP vs PTP), each reduced by the tolerated
inconsistency on that link.

Reading of the formula:

- To cut unavailability on a link, you must raise tolerated inconsistency C_ij by the same amount
  or lower the latency. There is no third way.
- Partition (L_ij = ∞): either A_i = ∞ (keep consistency) or C_ij = ∞ (keep availability).
- If node j never writes, it does not affect A_i.

## Design method (Kuhn's ATM example)

- N replicated account managers (ATMs) broadcast deposits and withdrawals; each applies all
  updates in tag order.
- In LF, a logical `after D` delay on the broadcast connections sets C_ij = D (the update is
  recorded D later in logical time). Then `A_i = max(0, max_j(L_ij − D))` with O_i = 0.
- Example from the paper: requirement A_i ≤ 100 ms and C_ij ≤ 1 s gives D = 1 s and a derived
  requirement `L_ij ≤ 1.1 s`. This becomes a service-level target for network latency plus
  clock-sync error. Then choose the clock-sync technology and the network.
- When the assumed bounds fail in the field, the program must sacrifice one property. LF gives
  two mechanisms: centralized coordination keeps consistency (waits); decentralized coordination
  with finite STA/maxwait keeps availability and raises a detectable fault (tardy message).

## Relation to LF mechanisms

This table is my own summary of the papers, not a table from them.

| Mechanism | Effect in CAL terms |
|-----------|---------------------|
| Centralized RTI | C = 0; A grows with latency; partition → A = ∞ |
| `@maxwait(forever)` | C = 0 (logical-time consistency); A unbounded on failure |
| `@maxwait(d)` | bounds the processing offset O ≤ d plus overhead; excess latency → inconsistency (tardy) |
| `after D` on a connection | tolerated inconsistency C = D; reduces A |
| Physical connection `~>` | no coordination; no logical-time consistency at all |

The STA (now `maxwait`) is a *specification*; the processing offset O is a property of a *trace*.
The generated code guarantees O_i ≥ STA_i. (Intelligent Computing paper.)

## Two consistency notions (Maxwait paper, 2026)

- Model each node as a replicated deterministic state machine (S, s0, I, r).
- **Logical-time consistency**: all replicas go through the same state sequence (same input order).
- **Eventual consistency**: replicas that saw the same inputs end in the same state.
- A coordination function C maps a multiset of messages to the set of allowed sequences. The
  trivial one allows all permutations: then eventual consistency needs commutative updates (ACID
  2.0, CRDTs, CALM). The logical-time coordination function orders by timestamp, so it gives
  both. `maxwait` realizes it exactly when latency stays within bounds.

## Real-time systems extension

The real-time paper (arXiv 2301.08906, ACM TECS 2023) widens "consistency" to *physical* state
(for example, the state of an intersection shared by vehicles) and treats actuation delay as part
of availability. It applies the theorem to decide what runs on the device, the edge, or the cloud.

## Open questions

- The theorem is about worst-case bounds of one trace or a family of traces. How to get
  distributions (tail latency) instead of maxima? Not addressed in the sources.
- Can a Scala runtime compute Γ from a reactor graph plus measured latencies at runtime and adapt
  `maxwait` online? The `lf_set_fed_maxwait` API makes this possible manually. (Open idea.)

## See Also

- [Federated execution](../scheduling/federated-execution.md)
- [Maxwait coordination patterns](../scheduling/maxwait-patterns.md)
- [PTIDES and Spanner](../scheduling/ptides.md)
- [Logical time](logical-time.md)
- [Deterministic concurrency](deterministic-concurrency.md)
- [Actors vs reactors](../concurrency/actors-vs-reactors.md)
