# PTIDES and Spanner

> Sources: Zhao, Liu, Lee, 2007; Corbett et al. (Google), 2012; Bateni et al., 2022-07-19; Lee, 2025
> Raw: [PTIDES, RTAS 2007](../../raw/distributed/zhao-liu-lee-ptides-rtas2007.md); [Spanner, OSDI 2012](../../raw/distributed/corbett-spanner-osdi2012.md); [Xronos](../../raw/distributed/2022-07-19-bateni-xronos.md); [Logical time in actor systems](../../raw/distributed/lee-logical-time-in-actor-systems.md)

## Overview

**PTIDES** (Programming Temporally Integrated Distributed Embedded Systems; Zhao, Liu, Lee, RTAS
2007) is a distributed execution strategy for discrete-event (DE) models. It keeps DE semantics
(every actor sees events in timestamp order) without a central coordinator, without null
messages and without rollback. It needs two assumptions: clocks synchronized to a known bound,
and network latency bounded. Then "time passing" on the local clock proves that no earlier
message can still arrive. Google **Spanner** (OSDI 2012) uses the same idea with its TrueTime
API. Lee's group says Spanner reinvented PTIDES independently. LF's decentralized coordinator is
an extended PTIDES (see [Federated execution](federated-execution.md)).

## Model time vs physical time

- PTIDES uses t for model (logical) time and τ for physical time.
- Model time is bound to physical time only at sensors and actuators. A sensor tags an event
  with the physical time of the measurement: t = τ at the sensor. An actuator must receive an
  event with tag t before τ = t, so it can act exactly at t ("real-time port").
- All other actors only manipulate model time. A `Delay` actor adds d to the timestamp. It has no
  real-time meaning, but it gives slack for execution.

## Relevant dependency and relevant order

- From causality interfaces, compute the **relevant dependency** d(q1, q2) between port groups:
  the minimum model-time delay on any path. Example: a path through `Delay(d)` gives d.
- **Relevant order**: e1 <r e2 iff t1 + d(q1, q2) < t2. This is a partial order. Events that are
  not ordered may run in any order, even out of timestamp order, without changing the result.
- An event e at port p with tag t is **safe to process** when it is minimal in the relevant order
  and the local physical time is at least
  `max over network ports p' of ( t − d(Q(p'), Q(p)) + Δ_p' )`, where Δ_p' is the latency bound
  of network port p'. With clock error bound ξ, wait until that time plus ξ.
- Consequence: if the delay d on a path is larger than the network bound, the actuator gets the
  event in time. A Chandy-Misra scheme cannot give this, and an optimistic scheme would need
  rollback.

## Spanner's TrueTime (same idea in a database)

- `TT.now()` returns an interval `[earliest, latest]` that contains true absolute time.
  `TT.after(t)`, `TT.before(t)` are wrappers.
- Uncertainty ε is a sawtooth, about 1 to 7 ms (about 4 ms most of the time) with 30 s polls to
  GPS/atomic-clock time masters and 200 µs/s assumed drift.
- **Commit wait**: the coordinator assigns commit timestamp s ≥ `TT.now().latest`, then waits until
  `TT.after(s)` before making data visible. This guarantees external consistency
  (linearizability by timestamp). Cost: about 2ε per write.
- **Safe time**: each replica tracks t_safe = min(Paxos safe time, transaction-manager safe time).
  A read at timestamp t is served if t ≤ t_safe. This is a PTIDES-style "all inputs known up to t"
  rule.
- Paxos leader leases are disjoint in time, also enforced with TrueTime.

## Mapping between the three systems

| Concept | PTIDES | Spanner | LF decentralized |
|---------|--------|---------|------------------|
| Logical time | model timestamp | commit timestamp | tag (time, microstep) |
| Clock bound | ξ (e.g. IEEE 1588) | ε from TrueTime | clock-sync error E |
| Waiting rule | wait until τ ≥ t − d + Δ + ξ | commit wait until TT.after(s) | wait until T ≥ t and all inputs known up to g, or T ≥ t + maxwait (then assume absent) |
| Safe to read/process | relevant order minimal + time | t ≤ t_safe | all inputs known up to g |
| Failure of assumption | not handled in 2007 paper | uncertainty grows, waits grow | tardy message → `tardy` handler |

## Relevance for a Scala 3 implementation

- A PTIDES scheduler only needs: a local clock with an error bound, per-input latency bounds,
  and the static minimum-delay matrix of the reactor graph. All three are data; the rule is a pure
  function. (Own conclusion.)
- PTIDES gives a principled way to run independent tags in parallel *inside* one process too
  (relevant order instead of a global tag barrier). This may be a research direction for a
  multicore Scala runtime. (Conjecture.)

## See Also

- [Federated execution](federated-execution.md)
- [Parallel discrete-event simulation](parallel-discrete-event-simulation.md)
- [CAL theorem](../determinism/cal-theorem.md)
- [Logical time](../determinism/logical-time.md)
- [Models of computation](../concurrency/models-of-computation.md)
- [Maxwait coordination patterns](maxwait-patterns.md)
