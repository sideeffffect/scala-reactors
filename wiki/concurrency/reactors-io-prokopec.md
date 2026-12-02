# Reactors.IO (Prokopec) and Other Things Called "Reactor"

> Sources: Prokopec & Odersky, 2015-10-25; reactors-io/reactors repository, 2018-02-03; Wikipedia "Reactor pattern", Unknown; Project Reactor reactor-core README, Unknown
> Raw: [Prokopec & Odersky paper](../../raw/concurrency/2015-10-25-prokopec-odersky-reactors-channels-event-streams.md); [Reactors.IO repository](../../raw/concurrency/2018-02-03-reactors-io-repository.md); [Reactor pattern](../../raw/concurrency/reactor-pattern-wikipedia.md); [Project Reactor README](../../raw/scala/project-reactor-core-readme.md)

## Overview

The word "reactor" names at least four different things. This project means only the
**Lingua Franca (LF) reactor model** of Lohstroh, Lee, Menard et al. Prokopec's **Reactors.IO**
is a Scala actor-model variant with typed channels and event streams. It has **no logical time**
and it is **nondeterministic** across reactors. **Project Reactor** (Spring) is a Reactive Streams
library. The **Reactor design pattern** (usually credited to Douglas C. Schmidt) is a single-threaded event-demultiplexing loop.
Do not mix the terms in code or in the wiki.

## Name Disambiguation

| Name | What it is | Time model | Determinism |
|------|-----------|-----------|-------------|
| LF reactors ([reactor model](../reactors/reactor-model.md)) | Actor-like components with ports, reactions, timers, actions; precedence graph | Logical time (tags with microsteps) | Deterministic by construction (for the same inputs) |
| Reactors.IO (Prokopec, Odersky) | Actor model + many typed channels per actor + event-stream combinators | None (asynchronous message passing) | Nondeterministic between reactors; serial inside one reactor |
| Project Reactor (`io.projectreactor`) | Reactive Streams library for the JVM (`Flux`, `Mono`), base of Spring WebFlux | Wall clock; virtual time in `reactor-test` (from memory: `VirtualTimeScheduler`, `StepVerifier.withVirtualTime`; not in the saved source) | Not a goal |
| Reactor pattern (credited to Schmidt; attribution from memory, not in the saved source) | Single-threaded event loop that demultiplexes I/O readiness events (`select`, `epoll`, `kqueue`) and dispatches to handlers; variants: multireactor, proactor | None | Not a goal |

Naming rule for this project (proposal): use `Reactor`, `Reaction`, `Port`, `Action`, `Tag` in
the LF sense only. Do not use `Channel` or `Events` for LF concepts, because these are Reactors.IO
terms.

## Reactors.IO: The Model

Source: the Onward! 2015 paper. The published title is "Isolates, Channels, and Event Streams for
Composable Distributed Programming" (pp. 171-182, DOI 10.1145/2814228.2814245). The later author
copy renames "isolates" to "reactors". The Scala implementation is `io.reactors` ("reactors" 0.8,
Scala 2.11/2.12).

Three abstractions:

- **Reactor** (`Reactor[T]`): a unit of concurrency with private state. It corresponds to an actor.
  It processes at most one event at a time ("at most one event stream simultaneously propagates
  events within one reactor").
- **Channel** (`Channel[T]`): a typed write-only reference. Any reactor can send with `c ! x`.
  Only the owner reactor processes the events. A channel corresponds to an actor reference.
  `open[T]` returns a *connector*: a new `(Channel[T], Events[T])` pair. A reactor can open
  any number of channels. This is the main change from actors: one actor = one mailbox;
  one reactor = many typed mailboxes.
- **Event stream** (`Events[T]`): reactor-local, not shareable. It has combinators: `onEvent`,
  `onMatch`, `map`, `zip`, `union`, and the primitive `onReaction(react, unreact)`.

Each reactor also has a default `channel`/`events` pair and a system pair `sysChannel`/`sysEvents`
(events `Started`, `Terminated`, ...). The owner closes a channel with `seal()`. A reactor
terminates when all its channels are sealed and its queues are empty.

### Operational semantics (paper, Figure 1)

The paper gives reduction rules over a state `E | S` (executing reactors, sleeping reactors).
A reactor is `(term, set of (queue, channel, event stream))`. Rules: SPAWN, OPEN, SLEEP, AWAKE,
SEND1, SEND2, REACT.

- AWAKE picks **some** non-empty queue of a sleeping reactor and runs all callbacks of that
  event stream on the head event.
- SEND appends to the target queue. Sends are asynchronous.
- An event must not contain an `Events[X]` value (event streams cannot cross reactor boundaries).

The rules do not fix which queue or which reactor goes next. So the model is nondeterministic by
design. This is the same as for the classic actor model.

### Scheduling

A reactor gets a `Scheduler` at spawn. A reactor always runs on the same scheduler. The trait has
`schedule(frame)`, `initSchedule`, `preschedule`, `postschedule`. JVM schedulers:
`JvmScheduler.default` (ForkJoinPool), `globalExecutionContext`, `newThread` (dedicated thread),
`piggyback` (reuse the current thread). There is no notion of time ordering across reactors.

### Status

The repository `reactors-io/reactors` has its last commit on 2018-02-03 (258 stars, not archived).
Modules: core, protocol, remote, http, debugger, container, extra. It is dormant. There is no
Scala 3 build.

## Relation to LF Reactors

Same:

- Both reject the single-mailbox actor and give a component many typed entry points
  (Reactors.IO: channels; LF: input ports and actions).
- Both process events serially inside one component.

Different:

| Aspect | Reactors.IO | LF reactors |
|--------|------------|-------------|
| Time | No logical time. Order = arrival order in each queue. | Every event has a tag. All reactors see events in tag order. |
| Cross-component order | Nondeterministic (AWAKE picks any queue) | Deterministic: precedence graph + tags |
| Connections | Dynamic: channels are first-class values and can be sent in messages | Static topology (except mutations); connections declared in the parent |
| Who may write | Anyone with the channel value | Only reactions that declare the port as an effect |
| Simultaneity | Not defined | Events with the same tag are simultaneous; absent vs present is defined |
| Goal | Composable distributed protocols (request-reply, routers, broadcast, CRDTs) | Determinism, timing, real-time and distributed coordination |

Ideas worth reuse in a Scala 3 LF runtime (conjecture):

- Typed connectors as values. LF ports are also typed. A Scala API can make a port pair a value.
- Event-stream combinators inside a reactor. They can be pure functions that run inside one
  reaction. They must not create new asynchronous edges, else determinism breaks.
- Protocol composition as library code (Reactors.IO builds request-reply, router, broadcast as
  functions over channels). In LF, the equivalent is a reusable reactor class (or a bank).

## See Also

- [Reactor model](../reactors/reactor-model.md)
- [Deterministic concurrency](../determinism/deterministic-concurrency.md)
- [Models of computation](models-of-computation.md)
- [JVM reactor landscape](../scala/jvm-reactor-landscape.md)
- [Scala design options](../project/scala-design-options.md)
