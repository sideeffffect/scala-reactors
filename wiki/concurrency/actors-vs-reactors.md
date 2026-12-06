# Actors vs Reactors

> Sources: Lee, 2025; Apache Pekko docs; Erlang/OTP reference manual; Sirjani, Lee, Khamespanah, 2020-07-02; Sirjani et al., 2025-09; Ghassemi et al., 2023-05; Paladino, Li, Lee, 2026-01-29
> Raw: [Logical time in actor systems](../../raw/distributed/lee-logical-time-in-actor-systems.md); [Pekko message delivery reliability](../../raw/concurrency/pekko-message-delivery-reliability.md); [Erlang processes](../../raw/concurrency/erlang-reference-manual-processes.md); [Verification of CPS (LF to Timed Rebeca)](../../raw/concurrency/sirjani-lee-khamespanah-verification-of-cps-2020.md); [Actors for timing analysis](../../raw/concurrency/sirjani-et-al-actors-timing-redundant-controllers-2025.md); [Transparent actor model](../../raw/concurrency/ghassemi-et-al-transparent-actor-model-2023.md); [Maxwait paper](../../raw/distributed/2026-01-29-paladino-maxwait.md)

## Overview

Reactors keep the good parts of actors (encapsulated state, message-driven reactions, no shared
memory) and remove the main source of nondeterminism: the arbitrary order in which an actor
handles messages from different senders. They do this with three changes: (1) messages carry
**tags** (logical time) and are handled in tag order; (2) messages with equal tags are handled
**together** in one logical instant, with a static priority order of reactions; (3) communication
goes through **ports** with a static topology, so the runtime knows dependencies. The cost is
coordination: the runtime must know that no earlier-tagged message can still arrive. In one process
this is cheap. In a distributed system it costs availability (see
[CAL theorem](../determinism/cal-theorem.md)). LF can fall back to actor-like behavior with
physical connections or `maxwait = 0`.

## Classic actors (Hewitt 1973, Agha 1986)

The primary actor papers are not in `raw/` yet. The first bullet is background knowledge; the
rest follows Lee (2025).

- An actor has private state and a mailbox. On a message it may: send messages, create actors,
  and choose the behavior for the next message ("become").
- Messages are asynchronous. Delivery is eventually guaranteed in the model (fairness), but the
  arrival order is not defined.
- Main nondeterminism (Lee 2025): when messages arrive from several senders, the handling order is
  undefined. If handlers do not commute, replicas diverge.
- Realizations named by Lee (2025): Erlang, Akka, Rebeca, CAF; Ptolemy II has deterministic
  variants.

## What real actor frameworks guarantee

| Framework | Delivery | Ordering | Notes |
|-----------|----------|----------|-------|
| Akka / Pekko | at-most-once | per sender-receiver pair, only for direct sends | No causal transitive order: A→C (M1) then A→B→C (M2) may arrive M2 first. A priority mailbox breaks even pair order. System messages (failure) are not ordered with user messages. |
| Erlang | signals may be lost when a distribution channel goes down | per pair: if A sends S1 then S2 to B, S1 does not arrive after S2 | Delay is "unspecified but positive". No other ordering guarantee. Newer OTP releases add opt-in priority messages, which change queue order. |
| Rebeca | FIFO queue per actor; model is unbounded, model checking needs a bound | per sender order | Actor scheduling is nondeterministic. |
| Timed Rebeca | bag of messages; take the least time tag | time-tag order | Equal tags: nondeterministic choice. Primitives `delay`, `after`, `deadline`. |
| Lingua Franca | reliable (TCP) for federations | tag order; equal tags in a fixed reaction/port priority | Deterministic; equal-tag messages are seen together in one reaction. |

Transparent Actor Model (Ghassemi et al. 2023) compares the variation points: actor buffer
(FIFO / multiset / bag / priority queue), take policy, network buffer and transfer policy,
actor scheduling, and time progress. Its finding: LF always gives one unique result independent of
sending order, "due to predefined priorities for ports"; its semantics is "close to synchronous
languages". Rebeca and Timed Rebeca keep nondeterministic choices.

## Rebeca and Lingua Franca

- Rebeca (Sirjani) is an actor *modeling* language with Java-like syntax, built for model
  checking (tool: Afra). Timed Rebeca adds a global logical time.
- Sirjani, Lee, Khamespanah (2020) translate LF to Timed Rebeca. To model LF they extended Timed
  Rebeca with **priorities** on message handlers and on actors, so equal-tag messages are handled
  in a deterministic order. LF physical actions become nondeterministic environment events in the
  model.
- The 2020 paper distinguishes a *logical-time-based* transition system (one transition per tag,
  as for synchronous languages) from a finer *event-based* one. The coarse model is faithful to
  physical state only under conditions on timing alignment; otherwise the fine model is needed.
- Sirjani et al. (2025) model an industrial redundant-controller role-selection algorithm in
  Timed Rebeca (model checking: maximum tolerable latency) and implement it in LF (testing with
  simulated network switches and faults). The algorithm prefers consistency over availability.
- Division of labor: Rebeca for exhaustive verification; LF for deterministic implementation.

## Mapping actor concepts to reactors

| Actor concept | Reactor counterpart |
|---------------|---------------------|
| Actor | Reactor (but with ports and a static topology) |
| Message handler | Reaction (declares triggers, sources, effects) |
| Mailbox | Event queue ordered by tag; ports hold at most one value per tag |
| Address / ActorRef | Port connection (sender does not name the receiver) |
| `become` | Modes (modal reactors) or state variables |
| Create actor at runtime | Mostly static; mutations are limited (see [LF advanced features](../reactors/lf-advanced-features.md)) |
| Ask pattern / future | Request output and response input at the same tag (zero-delay cycle across reactors) or `absent_after` in federations |
| Timers via scheduler | Timers and logical actions with tags |

## Where actors still win

- Dynamic topologies (spawn per request, location transparency, supervision trees). Why reactors
  limit these and what they offer instead: [Dynamism, Location Transparency and Supervision](dynamism-location-supervision.md).
- No coordination overhead; availability under partitions.
- Throughput in benchmarks where order does not matter. (LF performance comparisons:
  [LF performance](../scheduling/lf-performance.md).)

In LF, `maxwait = 0` or physical connections give "process when something arrives", close to
actors, while keeping timestamps and `tardy` handlers (Maxwait paper).

## Open questions for Scala

- Can a Scala reactor runtime offer an "actor-compatible" edge (Pekko adapter) where incoming
  actor messages become physical actions? This is the natural boundary. (Own idea.)
- Static topology vs Pekko's dynamic spawning: how much dynamism (banks, mutations) is needed for
  real services?

## See Also

- [Models of computation](models-of-computation.md)
- [Dynamism, location transparency and supervision](dynamism-location-supervision.md)
- [Determinate vs deterministic](../determinism/determinate-vs-deterministic.md) (Hewitt's indeterminacy = arbitration of arrival order)
- [Reactor model](../reactors/reactor-model.md)
- [Deterministic concurrency](../determinism/deterministic-concurrency.md)
- [Maxwait coordination patterns](../scheduling/maxwait-patterns.md)
- [Reactors.IO (Prokopec)](reactors-io-prokopec.md)
- [JVM reactor landscape](../scala/jvm-reactor-landscape.md)
