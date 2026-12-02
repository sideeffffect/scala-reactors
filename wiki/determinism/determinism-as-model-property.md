# Determinism as a Property of Models (Lee, ICFP 2026)

> Sources: Edward A. Lee, ICFP 2026 talk "Deterministic Concurrency", 2026-09-22 (upload); Edward A. Lee, "Deterministic Concurrency" book draft v0.09, 2026-10-02
> Raw: [ICFP'26 talk transcript](../../raw/talks/2026-09-22-lee-deterministic-concurrency-icfp26.md); [book excerpts](../../raw/determinism/2026-10-02-lee-deterministic-concurrency-book-excerpts.md)

## Overview

Edward Lee's ICFP 2026 talk (65 min, video <https://www.youtube.com/watch?v=25x0UuSCKuU>) argues
three things. (1) Determinism is a property of a **model**, not of a physical system. (2)
Deterministic concurrency is valuable and possible, but practice (threads, pub/sub, actors, RPC)
still uses nondeterministic models. (3) Reactors give deterministic concurrency without a
performance penalty and make fault detection easier. The core proof is that a network of reactors
is a single endofunction on tuples of signals, and its behavior is a unique fixed point. The math is
in [Fixed-Point Semantics of Reactors](fixed-point-semantics.md). Timestamps below refer to the
video.

## The problem with the usual definitions [04:42]

- Classic CS literature defines concurrency as nondeterministic interleaving of atomic operations.
  Under that view "deterministic concurrency" is an oxymoron.
- Classic definition of nondeterminism: "observably different behavior given the same inputs".
- Lee: both definitions are "seriously problematic", because the answer depends on what you call
  *input* and *observable behavior*.
- Example 1 [05:30]: a single-threaded Fibonacci printer. If the print time is observable, every
  program is nondeterministic. So the definition is useless as stated.
- Example 2 [06:21]: C1 dispatches to C2 (prints `A B`) and C3 (prints `C D`). On one console there
  are 6 possible interleavings, so it is "nondeterministic". If behavior is a *pair of sequences*,
  it is deterministic.

## Definition [07:16]

> A model is deterministic if, given some initial state and the inputs, the model defines exactly
> one behavior.

- To make this rigorous you must define **state**, **inputs** and **behavior**. Without these
  definitions the question "is it deterministic?" has no answer [08:04].
- Lohstroh uses the same definition in his 2020 dissertation talk (see
  [Reactors as a Deterministic Coordination Layer](../reactors/deterministic-coordination-layer.md)).

## Scientific models vs engineering models [08:04]

| | Science | Engineering |
|---|---|---|
| Value lies in | how well the model matches the physical system | how well the physical system matches the model |
| Question | "Can I make a model for this thing?" | "Can I make a thing for this model?" |
| Slogan | "All models are wrong, but some are useful." | "All implementations are wrong, but some are useful." |

- If silicon does not follow the ISA, the silicon is flawed, not the model [08:51].
- No implementation conforms perfectly (overheating, salt water). So the right question is not "is
  the system deterministic?" but "can we build systems whose behavior matches a deterministic model
  with high confidence?" [10:46].
- Critique of real-time systems practice [11:35]: WCET analysis builds a *scientific* model of one
  hardware realization. Lee calls this "entirely backwards". LF instead specifies real-time behavior
  in the program and engineers the realization to deliver it.

## Value of deterministic models [12:24]

Deterministic models are more predictable; regression testing is useful (one correct answer);
analysis is tractable; simulation is meaningful; verification scales (smaller state space); fault
detection is possible (a correct behavior is defined). Nondeterministic models still have uses:
abstraction, uncertainty, deferring design decisions. Lee says the two uses are complementary and
often conflated [13:58].

## Deterministic MoCs exist; practice ignores them [13:58]

- History: Kahn process networks (1970s), dataflow (1970s), synchronous languages (1980s),
  discrete-event systems, logical execution time (2000s), reactors (now). See
  [Models of Computation](../concurrency/models-of-computation.md).
- Practice is nondeterministic: shared memory and threads; pub/sub (DDS, ROS, MQTT, Azure, Google
  Cloud); actors ("Akka, Erlang, Orleans, Rebeca, Scala"); SOA/RPC (Bond, Thrift) [15:37].

## Reactor model in one slide [16:30]

A reactor is like an object: it has local state. It also has local events (periodic, scheduled,
asynchronous), a notion of logical time, and a local physical clock. Clocks are never perfectly
synchronized ("physically impossible"). Input ports receive timestamped events. Instead of methods
there are **reactions**, triggered by events, producing events on output ports. Each reactor
processes events in timestamp order. Full model: [Reactor Model](../reactors/reactor-model.md).

## Demo: the Reflex Game [19:15]

- An LF program, C target. The main reactor `ReflexGame` contains `RandomSource`, `GetUserInput`
  and `User`. Diagrams in the IDE are generated from the code and update live when you add
  instances or connections [20:10].
- `User` timestamps keyboard input. `RandomSource` prompts after a random delay of **at least 2 s**.
  `GetUserInput` measures the time between prompt and response [21:00].
- Is it deterministic? Yes, if **inputs** = timestamps of the user's key presses + the RNG seed, and
  **behavior** = the timestamped event sequences on each connection [23:38]. Then the program is a
  deterministic *specification*; the LF compiler generates target code (C here); the hardware
  realizes it "with high confidence" [24:36].
- The fixed point of the reflex game is exactly the sequence of timestamped events exchanged during
  the run [1:05:16].

## Determinism proof (summary) [25:23]

- Signal: function from a totally ordered tag set to values or *absent*.
- Reactor: function from an m-tuple of signals to an n-tuple of signals.
- A network of reactors = one endofunction F on an N-tuple of signals. Its behavior is a fixed
  point. Determinism = "does a unique fixed point exist?" [30:17].
- With the Cantor metric and the Banach theorem: every reactor system where every directed loop has
  a logical delay with a positive lower bound is deterministic [40:20].
- With the generalized ultrametric (Matsikoudis–Lee 2015): every reactor system **free of
  causality loops** has a unique fixed point, found by a finite-step, possibly transfinite,
  constructive procedure [43:47]. The LF compiler detects causality loops and shows them in the
  diagram [44:44].
- Details: [Fixed-Point Semantics of Reactors](fixed-point-semantics.md).

## Performance and scale claims [45:30]

- LF targets: microkernels (RIOT, Zephyr), bare metal, laptops, data-center VMs, and programs
  distributed across embedded/edge/cloud.
- "Determinism must come at a performance cost. It doesn't." Savina actor benchmarks reimplemented
  as reactors: "in many cases better", "in all cases comparable" [46:18]. See
  [LF Performance](../scheduling/lf-performance.md).
- Self-driving car scenario: reactors ~**10x faster** than the ROS pub/sub framework (robotics
  conference paper, "last year") [46:18].
- Autoware (open-source self-driving stack) paper: pub/sub nondeterminism can cause **mode
  confusion** (car believes forward, is in reverse). It appears very rarely in testing, which is
  worse than appearing often [47:14].
- Distributed technique published 2007 (PTIDES), independently reinvented in Google Spanner, so it
  scales to planetary size [48:03]. See [Federated Execution](../scheduling/federated-execution.md).
- Realizations [48:50]: LF; "micro-LF" for embedded processors; a commercial version from a
  startup (the auto-captions say "Kronos"; assumption: this is Xronos); an early experimental
  version aimed at replacing ROS.

## Q&A highlights [50:26]

- **What do I need in practice?** Timestamped events and timestamp-ordered processing, plus
  rethinking design as components exchanging events. The fundamental trade-off is latency: see the
  CAL theorem (consistency, availability, latency) [51:15], [CAL Theorem](cal-theorem.md).
- **Total order means poor availability?** No. Tags are totally ordered, but physical execution is
  highly *partially* ordered. Dependencies only constrain physical times. "There's never only one
  timeline" [52:53].
- **Certification** is always about a model, never about a piece of silicon ("do not confuse the
  map and the territory") [55:54].
- **Metric semantics is fragile to timing changes (PL view)?** Lee: the PL work lacks the
  separation of logical and physical time. With that separation, systems are deterministic in a
  robust way [57:44]. See [Logical Time](logical-time.md).
- **Spanner and synchronized clocks** [59:32]: clock synchronization error is indistinguishable
  from network latency (one-way latency cannot be measured). Spanner needs tight clocks only
  because it wants bounded availability. "If you don't care about availability, you don't need
  synchronized clocks."
- **Dynamic topology (pub/sub style)** [1:02:07]: reactors support mutations, but they can be
  costly, because dependencies must be re-analyzed. Many practical special cases are cheap.
- **Fault tolerance** [1:02:54]: an implementation is deterministic only under assumptions (clock
  rate, temperature, latency bounds). A fault = deviation from the specified deterministic behavior.
  Pub/sub has no sound basis to declare a fault (when is "no message" a fault?). With a
  deterministic timed model a missing response by a deadline is detected instantly; LF has fault
  handlers for this.

## Relevance for the Scala 3 project

- Lee lists Akka and Scala actors as nondeterministic practice. A Scala reactor runtime must
  therefore not rely on actor mailbox order for semantics.
- Conjecture: define the observable behavior of our runtime as the per-connection sequence of
  `(tag, value)` pairs. This gives a precise target for property-based determinism tests (run twice
  with the same inputs and RNG seed, compare traces). See
  [Scala Design Options](../project/scala-design-options.md).
- Physical inputs (keyboard, network) get tags from a clock; the tag is part of the input. A test
  harness can inject those tags (for example with cats-effect `TestControl`), see
  [JVM Reactor Landscape](../scala/jvm-reactor-landscape.md).

## Open questions

- Which paper is the "robotics conference last year" ROS comparison? (Not named in the talk.)
- What exactly is "micro-LF" (likely reactor-uc; see [Reactor Runtimes](../scheduling/reactor-runtimes.md))?

## See Also

- [Fixed-Point Semantics of Reactors](fixed-point-semantics.md)
- [Deterministic Concurrency](deterministic-concurrency.md)
- [Logical Time](logical-time.md)
- [CAL Theorem](cal-theorem.md)
- [Reactor Model](../reactors/reactor-model.md)
- [Lingua Franca](../reactors/lingua-franca.md)
- [Reactors as a Deterministic Coordination Layer](../reactors/deterministic-coordination-layer.md)
- [Models of Computation](../concurrency/models-of-computation.md)
- [Reactor Papers](reactor-papers.md)
