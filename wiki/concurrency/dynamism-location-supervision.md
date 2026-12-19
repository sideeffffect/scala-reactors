# Dynamism, Location Transparency and Supervision: Actors vs Reactors

> Sources: Hewitt, 2010-08-09; Apache Pekko docs (living); Erlang/OTP docs (living); Armstrong, 2003-12; Lohstroh, 2020-12-21; Schulz-Rosengarten et al., 2023-01-23; Bateni et al., 2023-09-21; Jerad & Lee, 2025-04-01; Asch et al., 2025-04-01; Lee & Li, 2026-08-25; Jerad & Lee, 2026-09-02; lf-lang GitHub issues and branches, collected 2026-12-06
> Raw: [Hewitt actor model](../../raw/concurrency/2010-08-09-hewitt-actor-model-of-computation.md); [Pekko location transparency](../../raw/concurrency/2026-12-06-pekko-location-transparency.md); [Pekko supervision](../../raw/concurrency/2026-12-06-pekko-supervision-and-monitoring.md); [Pekko typed fault tolerance](../../raw/concurrency/2026-12-06-pekko-typed-fault-tolerance.md); [Pekko what is an actor](../../raw/concurrency/2026-12-06-pekko-what-is-an-actor.md); [Pekko actor systems](../../raw/concurrency/2026-12-06-pekko-actor-systems.md); [OTP supervisor](../../raw/concurrency/2026-12-06-erlang-otp-supervisor-behaviour.md); [OTP design principles](../../raw/concurrency/2026-12-06-erlang-otp-design-principles-overview.md); [Armstrong thesis](../../raw/concurrency/2003-12-01-armstrong-thesis-making-reliable-distributed-systems.md); [Lohstroh thesis](../../raw/papers/2020-12-21-lohstroh-phd-thesis-reactors.md); [Modal reactors](../../raw/papers/2023-01-23-schulz-rosengarten-et-al-modal-reactors.md); [Bateni risk and mitigation](../../raw/distributed/2023-09-21-bateni-et-al-risk-mitigation-nondeterminism-distributed-cps.md); [Toward dynamism](../../raw/distributed/2025-04-01-jerad-lee-toward-dynamism-distributed-lf.md); [Watchdog timers](../../raw/papers/2025-04-01-asch-et-al-software-defined-watchdog-timers.md); [Replacing quorums with time](../../raw/distributed/2026-08-25-lee-li-replacing-quorums-with-time.md); [Decentralized transient federates](../../raw/distributed/2026-09-02-jerad-lee-decentralized-coordination-transient-federates.md); [LF mutation issues](../../raw/lingua-franca/2026-12-06-lf-github-mutations-dynamic-creation-issues.md); [Federate failure and reactor-cpp epics](../../raw/lingua-franca/2026-12-06-lf-github-federate-failure-and-reactor-cpp-mutation-epics.md); [reactor-ts canConnect](../../raw/runtimes/2026-12-06-reactor-ts-mutation-sandbox-canconnect-source.md); [reactor-cpp mutations branch](../../raw/runtimes/2026-12-06-reactor-cpp-mutations-branch-source.md)

## Overview

Reactors *can* have some dynamism and fault handling, but each actor feature conflicts with the
thing reactors buy with their static structure: a precedence graph and a set of upstream
senders that the runtime knows **before** it runs a tag. Actors get dynamism, location
transparency and supervision cheaply because they give up any ordering promise across senders
(Hewitt: "no restriction on message reception order"). Reactors keep the promise, so every
dynamic feature must preserve the static analysis or redo it. The research answer (2023–2026)
is: keep the topology static, make presence, mode and timing dynamic, and treat failure as a
timing fault that is detected at a known logical time.

## Why actors get these features for free

- **Dynamism is in the actor definition.** An actor can "create new Actors" and send addresses in
  messages; Hewitt lists "dynamic creation of Actors, inclusion of Actor addresses in messages,
  and interaction only through direct asynchronous message passing with no restriction on
  message reception order" as the defining traits.
- **Location transparency** follows from "purely message passing and everything is asynchronous"
  (Pekko). Pekko goes "from remote to local by way of optimization". Cost: messages must be
  serializable; delivery is at-most-once; order exists only per sender-receiver pair.
- **Supervision** follows from isolation. Armstrong: fault isolation is "the essential problem";
  isolation implies asynchronous messages and "we will never know if our messages arrive".
  Pekko/OTP strategies: resume, restart (clears state), stop; OTP one_for_one / one_for_all /
  rest_for_one with a MaxR-in-MaxT restart limit. Costs: the failing message is lost; a restarted
  child loses its state; dynamically added OTP children are lost when their supervisor dies.
- Common theme: each feature is easy because nothing depends on *when* or *in what order* a
  message arrives. A new actor, a remote actor and a restarted actor all look the same to a
  sender. Reactors make exactly that order part of the semantics.

## Why each feature is hard for reactors

### Dynamic creation and reconnection (mutations)

- The runtime orders the reactions of one tag by **levels** computed from the global precedence
  graph, and rejects causality loops statically
  ([Precedence Graph](../reactors/precedence-graph.md)). A new reactor or connection changes that
  graph, so levels, loop checks and inferred deadlines must be recomputed.
- The model has an answer: **mutations** (Lohstroh thesis, CyPhy 2019): reactions with
  `create`, `delete`, `connect`, `disconnect`; they run before all reactions of their container
  at the same tag, and may only connect their own sources/effects or reactors they created.
  Mutations stay deterministic because the change happens at a tag, in priority order.
- Implementation status 2026-12-06:
  - Only reactor-ts implements them. Its `canConnect` adds the new edge to the **global**
    precedence graph and checks for a cycle (`RT_CYCLE`), because "the causality interface check
    is not fully implemented". Issue reactor-ts #137 still lists "Figure out how to make the
    checks scale". #223: a port can be cast to writable inside a mutation and hide a causality
    loop. #261 (2024): a design meeting proposed removing port writes from mutations. #321
    (2025): the Savina `ActorCreation` and `Sieve` benchmarks were moved to `failing`.
  - reactor-cpp has mutations only on the `mutations-dev` branch; its `Transaction::execute`
    clears and rebuilds the whole dependency graph and calls `calculate_indexes()`.
  - reactor-c: no mutations. lingua-franca #211 (dynamic creation, 2020) and #259 are open.
- Lee (ICFP 2026 Q&A): mutations can be costly because dependencies must be re-analyzed;
  many special cases are cheap ([Determinism as a Property of Models](../determinism/determinism-as-model-property.md)).
- The Lean determinism proof ignores mutations
  ([Formal Verification](../determinism/formal-verification-of-reactors.md)).

### Location transparency

- In a reactor program, *where* a reactor runs changes *when* it may proceed. A federate may
  advance to tag g only when no message with a smaller tag can still arrive. The RTI computes
  each federate's earliest incoming message tag over its **static upstream set**; decentralized
  STP/maxwait offsets come from a max-plus fixpoint over all connections, solvable only "if every
  cycle of the matrix X has weight less than zero" (Bateni et al. 2023).
- So network latency is part of the program's availability ([CAL Theorem](../determinism/cal-theorem.md)):
  moving a reactor to another host can turn a consistent program into one with tardy messages or
  stalls. LF makes the location explicit (`federated`, `at host`, `after`, `@maxwait`) instead of
  hiding it. No LF source discusses location transparency as a goal (search 2026-12-06).
- Payloads crossing federates must also be serialized, as in Pekko.

### Supervision ("let it crash")

- A restart changes state at a point that depends on physical failure timing. Under reactor
  semantics that is a nondeterministic event unless the restart itself happens at a defined tag.
- Federation before 2025: "all federates that will ever join must do so at the beginning ...
  if any federate leaves, the entire federation must shut down" (Jerad & Lee 2025). lingua-franca
  #1191 (2022, open): losing one federate freezes the federation; proposed policies
  StopRequest / WaitForRecovery / HotSpare; "detection might be as hard, if not harder, than
  recovering". reactor-cpp epic #74 (2024, now closed): the RTI is "a single point of failure in centralized coordination".
- Lee & Li (2026): "node failure is a timing property". A majority quorum gives inconsistencies
  a node cannot detect; their fix schedules a reset at a future logical time with maxwait and
  tardy handlers, so failure becomes a detectable timing violation.

## What reactors offer instead

| Actor feature | Reactor substitute | Keeps static analysis? |
|---|---|---|
| Spawn per request | Banks and multiports sized at assembly; a pool of preallocated reactors | Yes |
| `become` / behaviour change | Modes (reset or history); modes were deliberately not built on mutations: modes are "always statically present", while creating and destroying reactors by mutations "does not account for any previous state" | Yes; modes even relax checks (writers in exclusive modes) |
| Dynamic children | Mutations (reactor-ts; this Scala runtime) | No: re-analysis at the mutation tag |
| Remote actor | Federate with explicit `after`/`@maxwait`; transient federates (LF 0.13, centralized and decentralized) that join at a computed effective start tag | Yes: topology static, presence dynamic |
| Supervisor detects crash | Deadlines (lazy), watchdogs (run even if no input arrives; handler then triggers a recovery reaction, e.g. mode switch Primary → Backup → Panic), tardy handlers, STP violations | Yes |
| Restart a child | Transient federate rejoins (state persistence still needs "serialization and automatic launch after failure detection") | Yes |

## Meaning for this Scala runtime

- Since 2026-12-06 the runtime has mutations (since 2026-12-19 direct style: `Mut` records the
  changes, the engine applies them after the level), levels
  recomputed only downstream of the change ([Mutations in the Scala Runtime](../reactors/mutations.md)).
  Federation with explicit locations (`at`, `after`, `maxwait`, RTI; in-memory and TCP transports)
  exists too ([Federation Implementation](../project/federation-implementation.md)).
- A reactor-style "supervisor" fits as: a watchdog or deadline detects the fault; a mode switch
  moves to a fallback; a reset mode re-initializes state at a tag. All deterministic.
  Implemented 2026-12-06 as OTP-style supervisors whose faults are logical events (restart,
  stop, escalate, intensity in logical time, fallback mode): see
  [Deterministic Supervision](../project/deterministic-supervision.md).
- An actor edge (Pekko or Erlang messages entering as physical actions) is the clean boundary:
  dynamism and supervision outside, determinism inside. Own idea.
- Mutations at tag boundaries with incremental levels: implemented and tested 2026-12-06
  ([Mutations in the Scala Runtime](../reactors/mutations.md)).

## See Also

- [Actors vs Reactors](actors-vs-reactors.md)
- [LF Advanced Features](../reactors/lf-advanced-features.md) (mutations, watchdogs, transient)
- [Federated Execution](../scheduling/federated-execution.md)
- [Maxwait Coordination Patterns](../scheduling/maxwait-patterns.md)
- [Deterministic Concurrency](../determinism/deterministic-concurrency.md)
- [Deterministic Supervision](../project/deterministic-supervision.md)
