# Kahn Process Networks

> Sources: Kahn, IFIP, 1974; Kahn & MacQueen, IRIA RR-202, 1976-11; Brock, MIT thesis, 1983-08; Lee, UCB/ERL M94/53, 1994-07; Edwards & Tardieu, MEMOCODE, 2005; Wikipedia, "Kahn process networks", 2026-09-15
> Raw: [Kahn 1974](../../raw/determinism/kahn-1974-semantics-simple-language-parallel-programming.md); [Kahn & MacQueen 1976](../../raw/determinism/kahn-macqueen-1976-coroutines-networks-parallel-processes.md); [Brock 1983](../../raw/determinism/brock-1983-nondeterminate-dataflow-history-relations.md); [Dataflow process networks](../../raw/concurrency/lee-dataflow-process-networks-memo-1994.md); [Edwards & Tardieu 2005](../../raw/determinism/edwards-tardieu-deterministic-receptive-processes-kahn-2005.md); [Wikipedia: KPN](../../raw/determinism/2026-09-15-wikipedia-kahn-process-networks.md)

## Overview

A Kahn process network (KPN) is a set of sequential processes. They communicate only through
unbounded FIFO channels. Each channel has one writer and one reader. A read blocks until a token
arrives. A write never blocks. A process cannot test whether a channel is empty. Under these
rules, each process is a continuous function from input histories to output histories. The
network is the least fixed point of these functions. So the channel histories do not depend on
the schedule or on communication delays: a KPN is **determinate**. KPN is the classic
untimed deterministic model of concurrency. Reactors keep its idea (determinacy from a
fixed-point semantics, free schedule) and remove its main limit (no test for absence) with
logical time.

## The rules

From Kahn 1974 (§1, §2) and Kahn & MacQueen 1976 (§2.3, §2.4):

1. Channels are the only way processes communicate.
2. A channel delivers each item in an unpredictable but finite time.
3. At any time, a process is either computing or waiting on **one** input channel. It cannot
   wait on "this channel or that one". This is the same as "no two processes send on the same
   channel".
4. Each process is a sequential program. Its memory need not be finite.
5. **No test for empty.** Kahn & MacQueen: "Availability of an item at an input port cannot be
   tested. This is not an oversight but a deliberate decision to exclude time-dependent
   input/output behaviour." Adding such a primitive "changes drastically the mathematical
   semantics".
6. One producer per channel at any time. Several consumers may share a line; each sees the
   full sequence.

## Semantics: histories and fixed points

- The **history** of a channel is the (possibly infinite) sequence of items sent on it.
  Histories are ordered by prefix; they form a complete partial order (CPO).
- A process is not a function of its current inputs, because it has memory. It is a function
  from input histories to output histories (Kahn 1974, §2.2.1).
- Kahn requires these functions to be **continuous** (§2.2.4–2.2.5). Continuous implies
  **monotone**: "receiving more input at a computing station can only provoke it to send more
  output". This allows pipelining: future input affects only future output. Continuity also
  forbids output that waits for an infinite amount of input.
- A program gives a system of fixed-point equations over sequence domains. By the Kleene /
  Knaster–Tarski theorem it has a unique **least** solution. That solution is the vector of
  channel histories (Kahn 1974, §3). Edwards & Tardieu 2005 restate this as: blocking reads
  make each process a continuous function, so the system "has exactly one behavior".
- Kahn's own summary of the gain: no global state vector, proofs grow linearly with the number
  of processes, and the concept is closed under composition and recursion (§6).
- KPNs are **untimed**: events on one channel are totally ordered, but there is no order
  between events on different channels (Wikipedia, "Monotonicity").

## Determinacy, not determinism of the schedule

Kahn & MacQueen define the term: a parallel program is **determinate** if "the history of every
communication variable is determined by the value of the program's parameters". Scheduling
ranges "from pure coroutine execution where a single process is active at any time to full
parallelism"; all strategies "yield the same input/output behavior" (§3.1). So the schedule is
free and only the histories are fixed. This is the I/O sense of the word; see
[Determinate vs Deterministic](../determinism/determinate-vs-deterministic.md).

## Execution and boundedness

- **Demand-driven (Kahn & MacQueen).** A driver process demands input. A read on an empty
  channel marks it "hungry" and activates its producer. A write to a hungry channel suspends the
  writer and resumes the reader. If a read suspends and the producer is already waiting for
  input, deadlock is detected (Lee 1994 memo, §2.5.2). The network may reconfigure at run time
  (recursive process definitions, sieve of Eratosthenes). Each suspend/resume is a context switch,
  so processes should be coarse.
- **Anticipation coefficient** (Kahn & MacQueen §3.3): how far a producer may run ahead of
  demand. 0 gives coroutine execution. It does not change the semantics.
- **Unbounded buffers.** Whether a KPN runs in bounded memory is **undecidable** in general, and
  the bound can depend on data (Wikipedia, "Boundedness of channels"). Options: derive bounds at
  design time (not always possible), grow buffers on demand, or block writes on full buffers.
  Blocking writes can cause **artificial deadlock**. Parks (1995) schedules with bounded buffers
  and grows a full buffer when an artificial deadlock occurs (Wikipedia;
  [Models of Computation](models-of-computation.md)).
- **Dataflow process networks** are a special case: a process is a sequence of atomic actor
  firings, guided by firing rules. A scheduler orders firings instead of switching threads.
  Firing rules must be **sequential** to keep the process continuous; a nondeterministic `amb`
  breaks this (Lee 1994 memo: §2.4.6 for the KPN relation; the `amb` example is later in the
  memo).

## Where Kahn semantics stops

- **Nondeterministic merge.** A merge that forwards tokens in arrival order is not a continuous
  function. Brock & Ackerman (Brock 1983, §3.3) show two networks with the same history
  relation that behave differently in a feedback context. So no semantics as abstract as history
  relations is compositional for nondeterminate dataflow. Their fix, **scenarios**, adds
  causality to histories. Details: [Classic Determinacy Theory](../determinism/classic-determinacy-theory.md).
- **Kahn admits extra primitives** if they keep output history continuous in input history.
  His example `WARN` sends `true` on each integer received on either of two inputs (Kahn 1974,
  §6).
- **Other deterministic models map to KPN.** Edwards & Tardieu 2005 prove that a
  divergence-free deterministic receptive process (Josephs, asynchronous circuits) is a Kahn
  process. LVars generalize Kahn's monotone histories from sequences to any join-semilattice
  ([Deterministic Parallel Programming](deterministic-parallel-programming.md)).

## KPN and reactors

| Aspect | KPN | Reactors |
|--------|-----|----------|
| Determinacy basis | Least fixed point of continuous functions on histories | Fixed point per tag over an acyclic precedence graph; tags ordered ([Fixed-Point Semantics](../determinism/fixed-point-semantics.md)) |
| Time | Untimed; partial order across channels | Tags (time, microstep) give a total order across all ports |
| Test for absence | Forbidden | Allowed per tag: a reaction can see that an input is absent at the current tag |
| Merge of two streams | Only nondeterministic (arrival order) | Determinate: events are merged by tag |
| Buffers | Unbounded FIFO; bounded memory undecidable | One value per port per tag; overload shows as lag behind physical time |
| Schedule | Free (coroutine to fully parallel) | Free within a level of the precedence graph |
| Modularity | Branch conditions must be replicated; a filtering `Relay` can make a reader block forever ([Deterministic Concurrency](../determinism/deterministic-concurrency.md)) | Absent inputs need no extra tokens |

The main extension of Kahn semantics by reactors is the per-tag notion of absence (own reading,
consistent with [Classic Determinacy Theory](../determinism/classic-determinacy-theory.md),
lesson 3).

## Notes for a Scala 3 runtime (own notes, conjecture)

- fs2 streams with one-writer/one-reader queues and no `tryTake` are close to a KPN. A
  KPN-style pipeline inside a reactor program would need bounded buffers and a rule for when the
  pipeline's output gets a tag. This is the open question in
  [Models of Computation](models-of-computation.md).
- A determinism test for a KPN compares channel histories only; for reactors it compares tagged
  port values. Both are I/O observers, not schedule traces.

## See Also

- [Classic Determinacy Theory](../determinism/classic-determinacy-theory.md)
- [Models of Computation](models-of-computation.md)
- [Deterministic Concurrency](../determinism/deterministic-concurrency.md)
- [Determinate vs Deterministic](../determinism/determinate-vs-deterministic.md)
- [Deterministic Parallel Programming](deterministic-parallel-programming.md)
- [Tagged Signal Model](tagged-signal-model.md)
- [Synchronous Languages](synchronous-languages.md)
- [Fixed-Point Semantics](../determinism/fixed-point-semantics.md)
