# Parallel Discrete-Event Simulation and Logical Clocks

> Sources: Lamport, 1978-07; Misra, 1986-03; Jefferson, 1985-07; Fujimoto, Bagrodia, Bryant, Chandy, Jefferson, Misra, Nicol, Unger, 2017-12; Bateni et al., 2022-07-19; Paladino, Li, Lee, 2026-01-29
> Raw: [Lamport 1978](../../raw/distributed/lamport-time-clocks-1978.md); [Misra 1986](../../raw/distributed/misra-distributed-discrete-event-simulation-1986.md); [Jefferson 1985](../../raw/distributed/jefferson-virtual-time-1985.md); [PDES: making of a field](../../raw/distributed/fujimoto-et-al-pdes-making-of-a-field-2017.md); [Xronos](../../raw/distributed/2022-07-19-bateni-xronos.md); [Maxwait paper](../../raw/distributed/2026-01-29-paladino-maxwait.md)

## Overview

Federated reactor execution solves an old problem: run a discrete-event (DE) program on many
processors and get the *same* result as a sequential run that processes events in timestamp
order. Parallel discrete-event simulation (PDES) has two classic answers. **Conservative**
(Chandy-Misra-Bryant, 1977-79): never process an event until it is safe; use null messages to
avoid deadlock. **Optimistic** (Jefferson's Time Warp, 1985): process speculatively, roll back on
a straggler, cancel sent messages with antimessages. LF's centralized RTI is conservative with a
central server (like HLA). LF's decentralized mode is conservative but uses *physical time* as a
source of knowledge (PTIDES). Lamport's 1978 logical clocks are the common root: timestamps that
respect causality.

## Lamport clocks (1978)

- **Happened-before** (→): smallest relation with (1) a → b if a precedes b in one process,
  (2) send(m) → receive(m), (3) transitivity. Concurrent events: neither a → b nor b → a.
- **Clock Condition**: a → b implies C(a) < C(b). The converse does not hold.
- Implementation rules: **IR1** increment the local clock between successive events. **IR2**
  timestamp each message with the sender's clock; on receipt set the clock to a value greater
  than both the local value and the message timestamp.
- **Total order**: order by clock value, break ties by an arbitrary total order of processes.
  Used for a distributed mutual-exclusion algorithm.
- Physical clocks: the paper also derives a bound on how far synchronized physical clocks can
  drift apart, and avoids "anomalous" orderings caused by communication outside the system.

Relation to reactors (own summary): LF tags satisfy the Clock Condition for logical connections
(receiver tag ≥ sender tag, strictly greater with `after` > 0 or a microstep). Unlike Lamport
clocks, tags carry *physical meaning* (they start from physical time at the source) and ties are
not broken arbitrarily: logically simultaneous events are processed together, in a deterministic
precedence order.

## Conservative: Chandy-Misra-Bryant (CMB)

- Chandy and Misra (1979) and Bryant (MIT master's thesis, 1977) found it independently.
- The simulator is a graph of **logical processes (LPs)** connected by FIFO channels. Each channel
  carries messages in increasing timestamp order.
- **Channel clock** = timestamp of the last message received on a channel. An LP may process
  events up to the minimum channel clock over all its inputs. This is "all inputs known up to t".
- **Deadlock**: a cycle of LPs, or an LP with an idle input, can block forever.
- **Null messages** (e, t, ∅): "nothing will come on channel e before t". They avoid deadlock. Bryant
  called them "time packets". Problem: many null messages that each move time a little.
- **Lookahead**: the minimum delay an LP adds between input and output. Good lookahead is the
  main factor in CMB performance (Fujimoto et al. 2017).
- Alternatives: deadlock detection and recovery (circulating marker), Bryant's probe-based
  termination and "time acceleration".

## Optimistic: Time Warp (Jefferson 1985)

- **Virtual time** abstracts real time as virtual memory abstracts memory.
- Each process has a local virtual time (LVT) and processes messages as they come.
- A **straggler** (message with timestamp < LVT) causes **rollback** to a saved state.
- Every sent message has an **antimessage** kept in the sender's output queue. On rollback the
  sender sends antimessages. A message and its antimessage in one queue annihilate. This cancels
  wrong work transitively.
- **Global virtual time (GVT)**: lower bound on all future rollbacks. States and messages older than
  GVT can be discarded (fossil collection). Output to the outside world can be committed only below GVT.
- Jefferson's argument: rollback costs at most the time a blocking scheme would have waited.

## HLA and the name "RTI"

The High Level Architecture (IEEE 1516) is a standard for distributed simulation. Its central
"runtime infrastructure" (RTI) grants time advances to federates. LF reuses the names
**federation**, **federate** and **RTI** from HLA (Xronos paper).

## Where LF sits

| Scheme | Knowledge used to advance | Blocking | Rollback | LF counterpart |
|--------|---------------------------|----------|----------|----------------|
| CMB without null messages | input channel clocks | yes, may deadlock | no | `@maxwait(forever)` |
| CMB with null messages | channel clocks + null messages | yes | no | `forever` + periodic "absent" messages from timers; LF runtime sends `PORT_ABSENT` |
| Centralized (HLA RTI) | grants from a server | yes | no | centralized coordination (TAG/PTAG) |
| PTIDES | physical clock + latency bounds | bounded | no | decentralized with finite maxwait |
| Time Warp | none (speculate) | no | yes, transparent | not supported; only app-level repair patterns |

## Relevance for a Scala 3 implementation

- A conservative runtime needs no state snapshots. This fits mutable reactor state. Time Warp
  would need snapshot or persistent (immutable) state for every reactor, plus antimessages. An
  immutable-state Scala design could make Time Warp feasible, but LF semantics does not need it.
  (Own assessment.)
- Lookahead in reactor terms is the minimum `after` delay on a path. The RTI's minimum-delay
  matrix is exactly a lookahead table.

## See Also

- [Federated execution](federated-execution.md)
- [PTIDES and Spanner](ptides.md)
- [Maxwait coordination patterns](maxwait-patterns.md)
- [Logical time](../determinism/logical-time.md)
- [Models of computation](../concurrency/models-of-computation.md)
