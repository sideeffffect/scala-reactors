# Deterministic Concurrency

> Sources: Edward A. Lee, "Determinism", 2021-05; Edward A. Lee, "The Problem with Threads", 2006-01-10; Lohstroh, PhD thesis, 2020-12-21; Lohstroh & Lee, "Deterministic Actors", 2019-09-02; Lohstroh et al. (TECS), 2021-05; Rossel et al. (VSTTE), 2023-10; Edward A. Lee, "Logical Time in Actor Systems", 2025
> Raw: [Determinism](../../raw/papers/2021-05-01-lee-determinism-tecs.md); [Problem with Threads](../../raw/papers/2006-01-10-lee-problem-with-threads.md); [PhD thesis](../../raw/papers/2020-12-21-lohstroh-phd-thesis-reactors.md); [Deterministic Actors](../../raw/papers/2019-09-02-lohstroh-lee-deterministic-actors-fdl.md); [Toward a Lingua Franca](../../raw/papers/2021-05-01-lohstroh-toward-lingua-franca-deterministic-concurrent-systems-tecs.md); [Rossel VSTTE 2023](../../raw/papers/2023-10-01-rossel-provable-determinism-software-cps-vstte.md); [Logical Time in Actor Systems](../../raw/papers/lee-logical-time-in-actor-systems.md)

## Overview

A model is **deterministic** if, given all its inputs (and initial state), it defines exactly
one behavior. "Input" and "behavior" must be defined by the model, which means an **observer**
must be chosen. Threads and Hewitt-style actors (Erlang, Akka, Scala actors, Ray, CAF) are
nondeterministic: the order of interleavings or of message handling is not part of the program.
Reactors restore determinism with two rules: (1) every event has a tag, and every component
handles events in tag order; (2) logically simultaneous reactions run in an order given by a
statically known acyclic precedence graph. Two independent proofs exist: a denotational one
(unique fixed point in a generalized ultrametric space) and a mechanized operational one in Lean
(Rossel et al. 2023). Determinism has a cost: coordination latency and lost availability in
distributed systems, conservative scheduling, and an explicit escape hatch (physical actions)
for real nondeterminism.

## What determinism means

From [Lee, "Determinism"](../../raw/papers/2021-05-01-lee-determinism-tecs.md) (TECS 2021). See also [Determinism as a Property of Models](determinism-as-model-property.md), which covers Lee's 2026 talk and book.

- Determinism is a property of a **model**, not of a physical system. An AND gate model is
  deterministic. The silicon is a different question.
- The definition needs "inputs" and "behavior". Changing the observer can change the answer.
  Milner's example: C2 outputs `AB`, C3 outputs `CD`. If behavior is one merged sequence, there
  are 6 interleavings (nondeterministic). If behavior is the pair `(AB, CD)`, it is
  deterministic. Kahn's process networks define behavior as a tuple of channel histories.
- Lee rejects the split "determinate" vs "deterministic". With a clear observer one word is enough.
  Origins of the split, who uses which word, and degrees of determinism:
  [Determinate vs Deterministic](determinate-vs-deterministic.md).
- Determinism is not predictability. Turing machines are deterministic, but halting is undecidable.
- Determinism is not the opposite of randomness. Nondeterminism is about possibilities;
  probability is about likelihoods. These are nearly orthogonal.
- Value of determinism: repeatability (regression tests), consensus, predictability, fault
  detection (deviation = broken assumption), simplicity, unsurprising behavior, composability.
- Value of nondeterminism: abstraction, modelling uncertainty (scientific models), deferred
  design decisions, security (seeding), "don't care" (serverless placement), creativity.
- **Cost of determinism**: margins (clocked circuits), and in distributed systems **latency**
  (see [CAL theorem](cal-theorem.md)). Some applications rightly choose UDP over TCP.
- **Incompleteness**: three ideal billiard balls with collision gap `Δ`. Every `Δ ≠ 0` model is
  deterministic; `Δ = 0` (simultaneous collisions) is not. The sequence `Δ = 1/i²` is Cauchy in
  the metric space of deterministic models but has no limit in it. So any set of deterministic
  models rich enough for Newton's laws with discrete collisions is incomplete.
- Newtonian mechanics admits nondeterminism (Norton's dome); some interpretations of quantum
  mechanics are deterministic. Relativity and QM undermine the notion of a global "state".

## Why threads are nondeterministic

From [The Problem with Threads](../../raw/papers/2006-01-10-lee-problem-with-threads.md) (2006):

- A sequential program is a function composition. Two programs are equivalent if they compute
  the same partial function. This gives a useful theory of equivalence.
- Two threads interleave: `b(n+1) = p_i(c(b(n)))(b(n))`, `i ∈ {1,2}`. Equivalence now needs all
  interleavings and all other threads. "With threads, there is no useful theory of equivalence."
- "Threads ... are wildly nondeterministic. The job of the programmer is to prune away that
  nondeterminism." Locks, monitors, STM, and memory models are pruning tools.
- Lee's thesis: start from deterministic, composable components. Add nondeterminism explicitly
  and only where needed. Use **coordination languages** on top of existing languages.
- Example: a thread-safe observer pattern in Java either deadlocks (listener called inside the
  lock) or notifies listeners of value changes in the wrong order (listener called outside).
- Anecdote: a Ptolemy II kernel part, written in early 2000, design- and code-reviewed by
  concurrency experts, with 100% test coverage, first deadlocked on 2004-04-26. Testing does not
  find concurrency bugs reliably.

## Why actors are nondeterministic

From the [thesis](../../raw/papers/2020-12-21-lohstroh-phd-thesis-reactors.md) §1.2, [FDL 2019](../../raw/papers/2019-09-02-lohstroh-lee-deterministic-actors-fdl.md), [TECS 2021](../../raw/papers/2021-05-01-lohstroh-toward-lingua-franca-deterministic-concurrent-systems-tecs.md) §2:

- Hewitt actor model: concurrent objects, asynchronous "send and forget", handlers that run
  mutually exclusive, messages handled **in arrival order**. Unlike dataflow, it is
  nondeterministic.
- Canonical example. Actor `X` has `count = 1`, handlers `dbl()` (`count *= 2`) and
  `inc(arg)` (`count += arg; print`). `Y` sends `x.dbl()` then `x.inc(1)`. With in-order
  delivery per sender pair, output is `3` (deterministic).
- Insert a no-op `Relay` that forwards `dbl` to `x`. Now `dbl` and `inc` take different paths,
  so the output is `2` or `3`. "About as close as one can get to a no op", yet determinism is lost.
- The Ray version (with futures) is also nondeterministic (5 or 6). It can be fixed by a
  blocking `ray.get()` before sending `inc`. This needs a savvy programmer and defeats futures.
- The program does not say that `dbl` comes before `inc`. So a better actor runtime cannot fix
  it. The **model** must change.
- Consequence: such code is hard to test. The thesis cites the Toyota unintended acceleration
  study: NASA called the software "untestable" because shared state was read by many threads.
  Actor state likewise reflects "the most recent" messages.
- Lee 2025 ([Logical Time in Actor Systems](../../raw/papers/lee-logical-time-in-actor-systems.md)): the principal source of nondeterminism is the undefined order of
  messages that arrive from several actors. For replicated state machines, digital twins and
  redundant controllers, this gives persistent inconsistent state.
- Mitigations in the actor world (thesis §1.1): model checking timed actors (Real-time Maude,
  Rebeca), timed actors (Ren & Agha, which still inherit nondeterministic ordering), timed
  McErlang.
- My note (not from these sources): Erlang and Akka guarantee FIFO order only per
  sender-receiver pair. That is exactly the guarantee the `Relay` example breaks.

## Four classic ways to coordinate for determinism

From thesis §1.2 and TECS 2021 §2.2. Detail and comparison: [Models of Computation](../concurrency/models-of-computation.md).

| Approach | Mechanism | Determinism basis | Drawback named by the authors |
|----------|-----------|-------------------|-------------------------------|
| [Kahn process networks](../concurrency/kahn-process-networks.md) (1974/77) | Blocking reads on FIFO channels | Scott-continuous functions on sequences | Conditions must be replicated across processes; a filtering `Relay` makes `X` block forever; poor modularity |
| Dataflow (firing rules, SDF, scenario-aware) | Preconditions for firing | Same family | Switching conditions must be shared; mostly untimed; no message handlers |
| Synchronous-reactive (Esterel, Lustre, SCADE) | Global logical clock ticks; fixed point per tick | Monotonic functions on a CPO | Global tick; centralized control |
| Discrete-event (DE) | Timestamped messages processed in order | Generalized ultrametric spaces | Classic DE simulators are centralized; distributed DE is hard |

Reactors take DE + SR ("sparse synchronous"), keep actor-like message handlers (reactions),
and use Ptides-style physical-time bounds to avoid a central coordinator.

## How reactors achieve determinism

Rules (TECS 2021 §3.8; thesis §2.6):

1. Each event has a tag. A reaction sees the tag of its triggers; outputs carry the same tag.
   Logical time does not advance during a reaction.
2. A port or action has at most one value per tag. If an input is absent when a reaction runs
   at tag `g`, no event with tag `≤ g` can later appear on it.
3. Reactions of one reactor that are triggered at the same tag run in **declaration order**
   (priority). This follows the sequential constructiveness of SCCharts.
4. If reaction `r1` declares an effect that can reach reaction `r2`, then at any tag where `r1`
   is triggered, `r1` finishes before `r2` starts.
5. The resulting graph must be acyclic. A cycle is a **causality loop** and the program is rejected.

Any scheduler that respects these constraints gives the same result. The constraint is
**conservative**: `r1` must declare an effect even if it only sometimes writes it, and `r2`
waits anyway. This loses some parallelism, but it makes scheduling independent of target-language
code. The LF compiler never parses reaction bodies; target compilers reject undeclared port use.
Inferring exact dependencies from code would be undecidable anyway.

Formal details: [Reactor Formalization](reactor-formalization.md) and [Precedence Graph](../reactors/precedence-graph.md).

## Determinism proofs

**Denotational** (thesis §3.8, CyPhy 2019). Full treatment: [Fixed-Point Semantics](fixed-point-semantics.md).

- A signal is a partial function `s : G ⇀ V`. Behavior = the set of signals.
- Each **reactor** (not each reaction) is a function `F : (G ⇀ V)^N → (G ⇀ V)^M`.
  Reactors, because a later reaction can overwrite an output at the same tag; only the final
  value is visible.
- Nondeterministic target code (random numbers) and physical-action tags are treated as
  **external inputs**. For each execution the function is fixed.
- Generalized ultrametric: `d(s1, s2)` = the largest down-set of tags where `s1`, `s2` agree.
  Every reactor is causal, so it is contracting.
- Compose all reactors into one endofunction `G` on all `P` signals. Because the reaction graph
  is acyclic, `G^N` is strictly contracting for some `N ≤` number of reactions.
- A strictly contracting function has exactly one fixed point. A constructive (Banach-like)
  theorem also gives an operational semantics.
- Assumes no Zeno behavior (Thesis 2020 assumption. Lee's 2026 Matsikoudis–Lee procedure handles Zeno with transfinite iteration; see [Fixed-Point Semantics](fixed-point-semantics.md).) Cannot use plain DEVS (needs nonzero delay) or the Cantor metric
  (needs delta-causality).
- Mutations are modelled as one deterministic program ending at a tag and a new one starting.

**Operational, mechanized** (Rossel et al., VSTTE 2023). Details: [Formal Verification of Reactors](formal-verification-of-reactors.md).

- Small-step semantics in Lean 4. Within one tag, the next reaction is chosen
  nondeterministically among the "allowed" ones (all dependencies processed).
- Theorem (Determinism): two executions from the same state that reach the same tag and the same
  progress set are in the same state.
- Theorem (Progress): a finite proper reactor can always step iff its dependency graph is acyclic.
- Key lemma: two adjacent independent reactions can swap.

## Conditions under which determinism holds

Collected from the sources. Determinism is relative to these assumptions:

- Reaction bodies are functions of their declared sources and the reactor state. They do not
  share state with other reactors except through ports (no hidden shared memory, no I/O side
  channel). LF cannot check this in target-language code.
- The dependency graph is acyclic (no causality loops).
- Reactions with a shared effect, or a shared state variable written by one of them, are totally
  ordered (Rossel's "proper reactor" axioms).
- Physical-action tags and their values count as inputs. Behavior is deterministic **given**
  them. With a recorded trace of timestamped inputs, a run is reproducible (a test vector).
- No Zeno behavior (thesis proof only; the 2026 generalized-ultrametric proof does not need it).
- Distributed (federated) case: bounded clock synchronization error, network latency and
  execution time (decentralized coordination), or a reachable RTI (centralized). Violations are
  detectable at runtime. See [Federated Execution](../scheduling/federated-execution.md).
- Mutations (runtime reconfiguration) are not covered by the Lean proof.

## Critique and limits

- **Latency/availability cost.** Waiting for safe-to-process times trades availability for
  consistency. The CAL theorem quantifies it ([CAL theorem](cal-theorem.md)). Lee 2025 shows LF
  programs that pick eventual consistency with bounded unavailability.
- **Conservative scheduling.** Declared-but-unused effects still block downstream reactions.
- **Determinism is not always wanted.** Lee lists cases: don't-care placement, abstraction,
  uncertainty, security, creative systems. LF supports them by physical actions and
  physical connections (`~>`), which are explicit, not default.
- **Logical simultaneity can mislead.** Logical time "stops" during a reaction, but real
  execution takes time. Deadlines and physical time handle this, not the logical model.
- **Expressiveness.** No algebraic loops; a fixed topology except via mutations; Zeno programs
  are undecidable to detect.
- **Target-language holes.** Nondeterminism inside reaction code (threads, clocks, unordered
  maps) is outside the guarantee.
- **The incompleteness result** suggests a limit: some physical behaviors have no deterministic
  model in the limit.

## Relevance for the Scala 3 project

- The `Relay` example is a good first test case: it must print `3` in every run on any number of
  threads.
- To keep the guarantee, the Scala API should make undeclared effects impossible (typed
  sources/effects, no access to other reactors' state). Capture checking may help. See
  [Scala design options](../project/scala-design-options.md).
- Model physical actions as an explicit input stream with recorded tags. This gives replay and
  deterministic simulation testing.
- The Lean proof's "independent reaction swap" lemma suggests a property test: random
  topological orders of the same reaction graph must give identical state.

## Open questions

- Can we enforce "reaction bodies only touch declared ports and own state" in Scala 3 at compile
  time (capture checking, linear capabilities), or only by convention?
- Can the swap lemma be used to justify a work-stealing scheduler on cats-effect fibers?
- How should a JVM runtime treat side effects inside reactions (logging, I/O): as physical
  actions, or as "don't care" effects outside the model?

## See Also

- [Logical Time](logical-time.md)
- [Determinate vs Deterministic](determinate-vs-deterministic.md)
- [Classic Determinacy Theory](classic-determinacy-theory.md)
- [Reactor Formalization](reactor-formalization.md)
- [Formal Verification of Reactors](formal-verification-of-reactors.md)
- [Fixed-Point Semantics of Reactors](fixed-point-semantics.md)
- [Determinism as a Property of Models](determinism-as-model-property.md)
- [CAL Theorem](cal-theorem.md)
- [Models of Computation](../concurrency/models-of-computation.md)
- [Actors vs Reactors](../concurrency/actors-vs-reactors.md)
- [Synchronous Languages](../concurrency/synchronous-languages.md)
- [Reactor Model](../reactors/reactor-model.md)
- [Reactors as a Deterministic Coordination Layer](../reactors/deterministic-coordination-layer.md)
- [JVM Reactor Landscape](../scala/jvm-reactor-landscape.md)
- [Reactor Papers (bibliography)](reactor-papers.md)
- [Kahn Process Networks](../concurrency/kahn-process-networks.md)
