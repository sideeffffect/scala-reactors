# Maxwait Coordination Patterns

> Sources: Paladino, Li, Lee, 2026-01-29; LF blog (fra-p, depetrol, eal), 2026-04-11; LF blog (fra-p, eal, rcakella), 2025-10-14; Lee, 2025
> Raw: [Maxwait paper](../../raw/distributed/2026-01-29-paladino-maxwait.md); [Blog: maxwait patterns](../../raw/distributed/2026-04-11-lf-blog-maxwait-patterns.md); [Blog: decentralized consistency](../../raw/distributed/2025-10-14-lf-blog-decentralized-consistency.md); [Logical time in actor systems](../../raw/distributed/lee-logical-time-in-actor-systems.md)

## Overview

The Maxwait paper (Paladino, Li, Lee, arXiv 2601.21146, 2026) claims that two attributes of LF
decentralized coordination, `maxwait` (per federate) and `absent_after` (per connection),
plus `after` delays and `tardy` handlers, can express many classic distributed-systems techniques
in one semantic framework: Chandy-Misra with or without null messages, Time Warp style
optimism, PTIDES, Lamport's time-based fault detection, CRDTs, LET, pub/sub, actors and RPC with
futures. The choice of values is an explicit point on the [CAL](../determinism/cal-theorem.md)
trade-off curve. Mechanism details are in [Federated execution](federated-execution.md).

## Pattern table

| Pattern | maxwait | absent_after | Other | What you get |
|---------|---------|--------------|-------|--------------|
| Chandy-Misra, no null messages | `forever` | — | — | Advance only when all inputs known. Logical-time consistency. Blocks forever if a sender dies. |
| Conservative with null messages | `forever` | — | producers send periodic "no data" messages from a timer | Progress bounded by null-message period plus latency. |
| ACID 2.0 / CRDT / CALM | `0` | — | empty `tardy` handler | Process on arrival; eventual consistency only if updates are associative, commutative, idempotent. |
| Optimistic with recovery | finite (e.g. 30 ms) | — | a separate consistent subsystem with `maxwait(forever)` feeds back a "true" state with `after 10 s` | Bounded response; inconsistencies detected and repaired. Not general rollback. |
| Sensor fusion, multirate | dynamic: 50 ms or `forever` when both sensors are due, `0` when only one is due | — | `lf_set_fed_maxwait()` in the reaction | Consistency at fusion instants and availability between them. |
| Fault detection in bounded time | finite | — | timer at expected instants; check `is_present` | Missing input detected within maxwait, even under full network failure. |
| LET | `forever` on slow estimator, `0` on fast loop | — | `after` = logical execution time | Deterministic data exchange; timing via `after`. |
| Pub/sub | `0` | — | — | Handle on arrival; tags and `intended_tag` still available. |
| Actors | `0` | — | — | "Process when something arrives"; no global order. |
| RPC with futures | `0` | `100 ms` or `forever` | two reactions: send request, then aggregate | Requests go out at once; aggregation waits for responses or timeout. |

## Worked examples

- **Aircraft door** (consistency first). Cockpit sends `open`; a camera sends `disarm` after
  vision processing. Same tag. `Door` declares `disarm` before `open`, so at equal tags disarm runs
  first. `open` arrives earlier in physical time. With `@maxwait(forever)` the door waits for both.
  Any finite maxwait could deploy the slide by mistake.
- **Automatic emergency braking** (both). Lidar every 50 ms, radar every 100 ms. At multiples of
  100 ms both are needed for fusion; at odd 50 ms only lidar. A static maxwait sacrifices one
  property. Toggle maxwait per invocation. Fault: if a lidar-only input is late enough that the
  next radar input arrives first, the late lidar input is tardy; the `tardy` handler sees
  `intended_tag`.
- **Distributed bank** (Lee 2025). Two account managers, London and Singapore. With physical
  connections and a commutative "add to balance" reaction, the system is a trivial CRDT. Add an
  overdraft rule ($30 penalty) and order matters; physical connections then give permanent
  disagreement. Logical connections plus tag order fix it, at the CAL price in availability.

## Notes

- The paper assumes reliable in-order delivery (TCP) and clock synchronization.
- `maxwait = forever` with zero-delay request/response cycles needs `absent_after(forever)` on
  the response path, or a deadlock-free structure, to match centralized behavior.
- Claim to check: "subsumes Time Warp". The LF pattern is detect-and-repair at application level.
  It is not transparent rollback with antimessages. (Own observation.)

## See Also

- [Federated execution](federated-execution.md)
- [CAL theorem](../determinism/cal-theorem.md)
- [Parallel discrete-event simulation](parallel-discrete-event-simulation.md)
- [Actors vs reactors](../concurrency/actors-vs-reactors.md)
- [Logical execution time](../concurrency/logical-execution-time.md)
