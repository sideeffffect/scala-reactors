# Models of Computation Compared with Reactors

> Sources: Ptolemy II book (Lee et al.), 2014; Lee, Sangiovanni-Vincentelli, 1998-12; Lee, 1994-07; Hoare, 1978-08; Benveniste et al., 2003-01; Henzinger, Horowitz, Kirsch, 2003-01; Lee, Lohstroh, 2023; Zhao, Liu, Lee, 2007; Misra, 1986-03; Jefferson, 1985-07; Lee, 2025; Ghassemi et al., 2023-05; Sirjani, Lee, Khamespanah, 2020-07-02; Bateni et al., 2022-07-19; Pekko docs; Erlang/OTP docs
> Raw: [Ptolemy II heterogeneous modeling](../../raw/concurrency/ptolemy-ii-heterogeneous-modeling-chapter.md); [Tagged signal model](../../raw/concurrency/lee-sangiovanni-tagged-signal-model-1998.md); [Dataflow process networks](../../raw/concurrency/lee-dataflow-process-networks-memo-1994.md); [Hoare CSP](../../raw/concurrency/hoare-csp-1978.md); [Synchronous languages](../../raw/concurrency/benveniste-synchronous-languages-12-years-later-2003.md); [Giotto](../../raw/concurrency/henzinger-horowitz-kirsch-giotto-2003.md); [Generalizing LET](../../raw/concurrency/lee-lohstroh-generalizing-let.md); [PTIDES](../../raw/distributed/zhao-liu-lee-ptides-rtas2007.md); [Misra 1986](../../raw/distributed/misra-distributed-discrete-event-simulation-1986.md); [Jefferson 1985](../../raw/distributed/jefferson-virtual-time-1985.md); [Logical time in actor systems](../../raw/distributed/lee-logical-time-in-actor-systems.md); [Transparent actor model](../../raw/concurrency/ghassemi-et-al-transparent-actor-model-2023.md); [Verification of CPS](../../raw/concurrency/sirjani-lee-khamespanah-verification-of-cps-2020.md); [Xronos](../../raw/distributed/2022-07-19-bateni-xronos.md); [Pekko delivery](../../raw/concurrency/pekko-message-delivery-reliability.md); [Erlang processes](../../raw/concurrency/erlang-reference-manual-processes.md)

## Overview

A **model of computation** (MoC) defines what a component is, how components run concurrently,
and how they communicate. Ptolemy II calls an implementation of a MoC a **domain**, run by a
**director**. Reactors combine two MoCs: **discrete events (DE)** across tags (a global, totally
ordered logical timeline; each component sees events in tag order) and **synchronous-reactive
(SR)** semantics within one tag (all reactions at a tag form one instant; absence is known;
order follows a static precedence graph). On top, reactors take **actors**' encapsulation and
message-driven style, **LET** via `after` delays, and **PTIDES** for distribution. The Xronos paper
states this lineage directly: LF "borrows the best semantic features of" actors, LET, synchronous
languages and DE. The result is determinism by construction, with nondeterminism allowed only at
explicit points (physical actions, physical connections, tardy handling).

## Precise placement of reactors

- **Between tags (DE)**: events are on a timeline of tags g = (t, m). The runtime processes tags in
  increasing order. Logical time is bound to physical time only at physical actions, timers and
  deadlines (as in PTIDES).
- **Within a tag (SR)**: every port has one value or is absent at that tag. Reactions run in an
  order consistent with the precedence graph (declared triggers, sources, effects, and reaction
  order within a reactor). Independent reactions may run in parallel. Cycles with zero delay are
  rejected at compile time (unlike Esterel, there is no constructive fixed-point solving inside a
  tag; reactions are atomic and opaque).
- **Microsteps** give superdense time: a zero-delay logical action creates the next microstep, not a
  new instant at the same microstep.
- **Distribution**: tag-order semantics is preserved by conservative coordination (centralized RTI
  or decentralized PTIDES/maxwait). See [Federated execution](../scheduling/federated-execution.md).

## Comparison table

Legend: "det" = deterministic (same inputs and same input tags give same outputs).

| MoC | Determinism | Time model | Blocking | Communication | Backpressure | Dynamism | Typical runtime |
|-----|-------------|------------|----------|---------------|--------------|----------|-----------------|
| Threads + shared memory | No (scheduling-dependent) | none | locks, condition variables | shared variables | ad hoc | full | OS threads |
| Actors (Hewitt/Agha; Akka/Pekko, Erlang) | No: handling order of messages from different senders is undefined | none (wall clock only) | none in the model; receive may block in Erlang | async messages to an address; mailbox. Pekko: at-most-once, per-pair FIFO; Erlang: per-pair order | none by default (unbounded mailboxes); added by Akka Streams etc. | full: spawn, become, location transparency | thread pool / BEAM scheduler, work stealing |
| CSP (Hoare 1978) / rendezvous | No if guarded alternatives (`[] `) are used; channel communication itself is deterministic | untimed | both sides block until the rendezvous | synchronous channels (named processes in 1978 paper) | inherent (sender blocks) | static in 1978 CSP; dynamic in later variants (Go, occam-pi) | threads or green threads; Go goroutines |
| [Kahn process networks](kahn-process-networks.md) (1974) | Yes (determinate): blocking read, nonblocking write, no "test for empty" | untimed (partial order per channel) | blocking read only | unbounded FIFO channels, one writer, one reader | none in theory; bounded memory is undecidable in general; Parks' bounded scheduling blocks writes and grows buffers on artificial deadlock | static graph (dynamic variants exist) | one thread per process |
| Synchronous dataflow (Lee & Messerschmitt 1987) | Yes | untimed (usually) | none at runtime: schedule is static | FIFO with fixed token rates per firing | bounded buffers computed statically (balance equations) | none (rates fixed); dynamic dataflow (DDF) relaxes it | static schedule, can be compiled to a loop; parallel schedules |
| Discrete events (DE; Ptolemy II, VHDL/Verilog sim, DEVS) | Yes if simultaneous events are handled deterministically (Ptolemy DE computes a fixed point per time) | global timestamps (Ptolemy: superdense time) | none: global event queue | timestamped events | none; time just advances | static in Ptolemy; DEVS has dynamic-structure variants | single global event queue; PDES for parallel |
| DEVS (Zeigler) | Yes; Parallel DEVS uses bags plus a confluent transition for simultaneous inputs (background knowledge, not ingested) | continuous time with time-advance function | none | ports on coupled models | none | variants (DSDEVS) | simulators; PDES |
| Synchronous-reactive (Esterel, Lustre, Signal) | Yes (constructive fixed point per tick) | ticks (logical), optionally periodic; Signal: multiclock | none within a tick | signals present/absent per tick | n/a: every tick completes | static; modes/automata | compiled to sequential code or circuits |
| LET / Giotto | Yes | time-triggered periods; I/O at period boundaries | none | ports updated at logical instants | n/a; overrun is a timing fault | modes switched at fixed instants | time-triggered RTOS scheduling |
| PTIDES | Yes under clock and latency bounds | DE timestamps bound to physical time at sensors/actuators | wait until physical time passes a bound | timestamped messages over a network | none | static | distributed DE with clock sync (IEEE 1588) |
| Time Warp (optimistic PDES) | Yes (same as sequential DE) | virtual time | no; rollback instead | timestamped messages + antimessages | memory bounded by GVT and fossil collection | static LPs | distributed simulators |
| Rebeca / Timed Rebeca | No: actor scheduling and equal-tag choices are nondeterministic (by design for model checking) | Timed Rebeca: global logical time (`delay`, `after`, `deadline`) | none | async messages; FIFO (Rebeca) or tag order (Timed Rebeca) | unbounded queues; bound needed for model checking | static set of rebecs | model checker (Afra); code generation |
| **Reactors / Lingua Franca** | **Yes** except at explicit points (physical actions, `~>` connections, tardy handling); priorities fix equal-tag order | **DE across tags (time, microstep) + SR within a tag**; logical time bound to physical time at physical actions, timers, deadlines | none inside a tag; federates may wait for tag grants (centralized) or for maxwait (decentralized) | ports with static connections; one value per port per tag; `after` delays; logical and physical actions | no queues on ports; overload shows as logical time lagging physical time (detected by deadlines); physical actions have min-spacing policies (defer, drop, replace, update) | mostly static: banks, multiports, modes, limited mutations; transient federates (2026) | worker-thread pool with a level/precedence-based scheduler; federations over TCP with an RTI or peer-to-peer |

Notes on the table:

- The CSP, SDF, KPN, DEVS rows use the Ptolemy II book, the 1994 dataflow memo and background
  knowledge. The primary Lee and Messerschmitt (1987) and Zeigler papers are not in `raw/`. Kahn 1974
  is in `raw/`; see [Classic Determinacy Theory](../determinism/classic-determinacy-theory.md).
- Ptolemy II claims all its domains are deterministic unless the model explicitly asks for
  nondeterminism. Its PN and Rendezvous domains add explicit nondeterministic constructs.
- Ptolemy II itself is a *meta* framework: actors are domain-polymorphic; the director gives the
  semantics; hierarchy allows mixing MoCs (for example SR inside DE, FSM refinements giving modal
  models, Continuous for ODEs).

## Key distinctions

1. **Absence.** SR and reactors can observe that an input is absent at an instant. KPN and dataflow
   cannot; a missing message may just be late, so they forbid testing for it. Reactors pay for
   knowing absence with coordination (the runtime must prove no message with that tag can come).
2. **Where time lives.** Actors and CSP have no logical time. DE, SR, LET and reactors have it. Only
   PTIDES and reactors bind logical time to physical time selectively.
3. **Backpressure.** CSP has it by construction. SDF avoids the need statically. KPN and actors
   need extra mechanisms. Reactors replace queue growth with *time lag*, which deadlines can detect.
   (Own framing.)
4. **Dynamism vs analyzability.** Actors win on dynamism. SDF, SR, LET and reactors trade dynamism for
   static analysis (deadlock freedom, schedules, determinism).

## Open questions

- Can a Scala 3 reactor runtime express KPN-style pipelines with bounded buffers on top of tags
  (for streaming workloads) without losing determinism? fs2 streams are close to KPN. (Open.)
- How much of Esterel-style constructive causality would be worth adding if reaction bodies were
  pure Scala functions that the compiler could inspect? (Conjecture: little; declared effects are
  simpler.)

## See Also

- [Actors vs reactors](actors-vs-reactors.md)
- [Classic determinacy theory](../determinism/classic-determinacy-theory.md) (Karp–Miller, Kahn, Brock–Ackerman, Milner, CSP)
- [Deterministic parallel programming](deterministic-parallel-programming.md)
- [Synchronous languages](synchronous-languages.md)
- [Logical execution time](logical-execution-time.md)
- [Tagged signal model](tagged-signal-model.md)
- [Reactor model](../reactors/reactor-model.md)
- [Deterministic concurrency](../determinism/deterministic-concurrency.md)
- [Federated execution](../scheduling/federated-execution.md)
- [PTIDES and Spanner](../scheduling/ptides.md)
- [Parallel discrete-event simulation](../scheduling/parallel-discrete-event-simulation.md)
- [Reactors.IO (Prokopec)](reactors-io-prokopec.md)
- [Kahn Process Networks](kahn-process-networks.md)
