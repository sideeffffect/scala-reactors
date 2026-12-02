# Determinate vs Deterministic

> Sources: von Hanxleden et al. (SCCharts, PLDI), 2014-06; Edward A. Lee, "Determinism" (TECS), 2021-05; Edward A. Lee, "Deterministic Concurrency" (book), 2026-10-02; Emrath & Padua, 1988-05; Blelloch, Fineman, Gibbons, Shun, 2012-02; Lu & Scott, 2011-03; Berry, constructive semantics of Esterel, 2002-12-16; Liquori & Mendler, 2025-08-06; Roscoe, 1997; Van Horn, 1966; Hewitt, 2015-01-21; Wikipedia (deterministic algorithm, DFA), 2026; Merriam-Webster; Wiktionary
> Raw: [SCCharts](../../raw/determinism/von-hanxleden-sccharts-determinacy-pldi-2014.md); [Lee TECS 2021](../../raw/papers/2021-05-01-lee-determinism-tecs.md); [Lee 2026 book §1.2.4](../../raw/determinism/2026-10-02-lee-deterministic-concurrency-determinate-vs-deterministic.md); [Emrath & Padua](../../raw/determinism/emrath-padua-automatic-detection-of-nondeterminacy.md); [Blelloch et al.](../../raw/determinism/blelloch-et-al-internally-deterministic-parallel-algorithms.md); [Lu & Scott](../../raw/determinism/lu-scott-formal-semantic-framework-deterministic-parallel.md); [Berry constructive semantics](../../raw/determinism/2002-12-16-berry-constructive-semantics-pure-esterel.md); [Berry Esterel primer](../../raw/determinism/2000-06-05-berry-esterel-v5-primer-determinism.md); [Liquori & Mendler](../../raw/determinism/2025-08-06-liquori-mendler-strong-priority-determinacy-tccs.md); [Liquori, Mendler, Stolze](../../raw/determinism/2026-04-08-liquori-mendler-stolze-determinacy-priorities-clocks.md); [Roscoe CSP](../../raw/determinism/roscoe-1997-csp-deterministic-processes-failures.md); [Van Horn](../../raw/determinism/van-horn-1966-asynchronously-reproducible-multiprocessing.md); [Hewitt](../../raw/determinism/2015-01-21-hewitt-actor-model-indeterminacy.md); [Wikipedia: indeterminacy](../../raw/determinism/2026-10-13-wikipedia-indeterminacy-concurrent-computation.md); [Wikipedia: deterministic algorithm](../../raw/determinism/2026-09-21-wikipedia-deterministic-algorithm.md); [Wikipedia: DFA](../../raw/determinism/2026-10-15-wikipedia-deterministic-finite-automaton.md); [Wikipedia: deterministic system](../../raw/determinism/2026-02-17-wikipedia-deterministic-system.md); [Merriam-Webster](../../raw/determinism/merriam-webster-determinate-deterministic.md); [Wiktionary](../../raw/determinism/wiktionary-determinate-deterministic-determinacy.md); [Edwards 2018](../../raw/determinism/edwards-on-determinism-2018.md); [SHIM, EMSOFT 2005](../../raw/determinism/edwards-tardieu-shim-deterministic-model-emsoft-2005.md); [Edwards & Tardieu, receptive processes](../../raw/determinism/edwards-tardieu-deterministic-receptive-processes-kahn-2005.md); [Wikipedia: actor model arrival orderings](../../raw/determinism/2025-11-19-wikipedia-actor-model-theory-arrival-orderings.md); [Ptolemy II book](../../raw/determinism/ptolemaeus-ptolemy-ii-book-determinate-mocs-2014.md); [Lee 2016 slides](../../raw/determinism/2016-12-08-lee-resurrecting-laplaces-demon-synchron.md)

## Overview

Two different properties hide behind similar words.
**Determinate** (external determinism, determinacy) means: the same inputs give the same
observable outputs. The execution inside can vary.
**Deterministic** in the strict sense (internal determinism) means: in addition, the execution
inside is unique (same steps, same schedule, same intermediate states).
Deterministic implies determinate. The reverse is false.
The strict split comes from Milner (1989) and earlier from Van Horn and Emrath & Padua.
But most modern authors (Lee, Edwards, Berry, Bocchino, Ptolemy II, Wikipedia on KPN) use
"deterministic" for the *determinate* (I/O) sense. Lee argues that one word is enough when the
model fixes inputs, behaviors and the observer. Hewitt's **indeterminacy** is a third idea:
physical arbitration of message arrival order. For this project: a Lingua Franca style reactor
runtime is **determinate** in what it promises to the user, and its parallel scheduler is
**not internally deterministic**. Repeatability for tests can come from either side.

## The two notions

| | Determinate (external) | Deterministic (internal, strict) |
|---|---|---|
| Question | Is the I/O relation a function? | Is there only one execution? |
| What is compared | Observable outputs (channel histories, final values, output stream) | Steps, schedule, states, traces |
| Typical source | Karp–Miller 1966, Van Horn 1966, Patil 1970, Kahn 1974, Emrath & Padua "externally determinate" | Automata (DFA), Milner "deterministic" (unique derivative), Emrath & Padua "internally determinate", Berry "strongly deterministic", Lu & Scott "Singleton" |
| Composition | Not closed in general (Patil 1970); closed under Kahn conditions | Not closed under parallel composition (Liquori & Mendler example) |
| Scheduler freedom | Full (Kahn: any schedule gives same histories) | None or limited |

Key definitions, verbatim:

- SCCharts (PLDI 2014): "Adopting Milner's distinction of determinacy and determinism, we
  consider a computation as determinate if the same sequence of inputs produces the same sequence
  of outputs, as opposed to deterministic computations, which in addition have identical internal
  behavior/scheduling."
- Emrath & Padua (1988): a program is "internally determinate" if the instruction sequence of each
  thread and the operand values are determinate ("No races exist"). It is "externally determinate
  if its output is determinate, but the program is not internally determinate. Races may exist,
  but the program will always produce the same output."
- Blelloch et al. (2012) list "Determinate (or external determinism)" and "Internal determinism"
  as separate options, next to "Data-race free" and "Functional determinism".
- Berry (Esterel): "deterministic" = at most one output for an input. "Strongly deterministic" =
  also a unique proof of the transition. "Input-output determinism leaves some room for internal
  non-determinism". Same split, other names.
- Liquori & Mendler, citing Milner: "A sufficient condition for determinacy is determinism."
  The store `R1 | S | R2` "is determinate but not deterministic". Each part is deterministic, but
  the composition is not. Milner replaces determinism by **confluence**, which implies
  determinacy and is closed under (restricted) parallel composition.
- Van Horn (1966): an execution can be "arbitrarily-timed" (next state not fixed by current
  state), while the machine is "output-functional". He warns that "the term 'multiprocess
  computer' has a deterministic connotation, which is often misleading."

## A finer scale: degrees of determinism

Two binary words are not enough. Lu & Scott (2011) define determinism as an **equivalence
relation on executions** and compare five of them:

- **Singleton**: one execution only (same operations, program order, sync order). Strictest.
- **Dataflow**: same reads-see-writes relation. Benign data races allowed.
- **SyncOrder**: same order of synchronization operations (Kendo's "weak determinism" is this
  kind; its "strong determinism" orders all shared accesses).
- **ExternalEvents**: same external (I/O) events. "The most widely accepted language-level
  definition of determinism" = determinacy.
- **FinalState**: same final state only.

Theorems 1–5: Singleton is contained in Dataflow, SyncOrder and ExternalEvents. All others are
contained in ExternalEvents. Dataflow and SyncOrder are incomparable. FinalState only overlaps
the stricter ones. So the order is a lattice, not a line: execution-level notions sit below
ExternalEvents (determinacy).

Other named levels: Blelloch's "internal determinism" (equivalent traces; "does not imply a fixed
schedule"); Jin et al.'s "functional determinacy" (same output) vs "structural determinacy"
(same computation graph); Kuper's **quasi-determinism** (every execution that finishes gives the
same value, some may fail); dthreads' **robust determinism** (schedule stable under small code
changes). Details: [Deterministic Parallel Programming](../concurrency/deterministic-parallel-programming.md).

## Who uses which word

| Community | "Determinate" | "Deterministic" |
|---|---|---|
| Dataflow / schemata (Karp–Miller, Dennis, Van Horn, Patil, Kahn, Brock) | Unique I/O function / channel histories | Rarely used; Kahn contrasts with "nondeterministic transitions from state to state" |
| Process algebra (Milner, Liquori–Mendler) | Same experiment, same result (observable) | Unique derivative per action (structural) |
| CSP (Hoare, Roscoe) | Not used | Observable: never both accepts and refuses an event. A deterministic transition system implies it, "the reverse is not true" |
| Automata, algorithms (DFA, Wikipedia) | Not used | Unique run / same sequence of states |
| Parallel programming 1988–1997 (Emrath–Padua, Netzer–Miller, Feng–Leiserson) | Internally / externally determinate; "determinacy race" | Netzer–Miller restate the same as internally / externally deterministic |
| Parallel programming 2009+ (DPJ, DMT, LVars, Haskell) | Rare ("determinacy race" survives) | Usually the I/O sense ("same externally visible output") |
| Synchronous languages (Berry, SCCharts) | SCCharts: I/O sense | Berry: I/O sense; "strongly deterministic" = internal |
| MoC / LF (Lee, Edwards, SHIM, Ptolemy II) | Older texts (Lee 1994 memo / Lee & Parks 1995, tagged signal model 1998): I/O sense | Now the only word, for the I/O sense relative to a model and observer |

Edwards (2018): a deterministic model of computation is one where the I/O relation "is a function
that is unaffected by choices made during its implementation or operation". SHIM (Edwards &
Tardieu 2005) proves Kahn's property and calls it "deterministic" ("The sequence of symbols
transmitted over each channel is deterministic").

So the words do not have stable meanings across communities. Always ask: **what are the
inputs, what is the observed behavior, and what equivalence is used?**

## Lee's position: one word is enough

From [Lee TECS 2021 §3.5](../../raw/papers/2021-05-01-lee-determinism-tecs.md) and
[the 2026 book §1.2.4](../../raw/determinism/2026-10-02-lee-deterministic-concurrency-determinate-vs-deterministic.md):

- Lee states the split fairly: "determinate" = observable outputs are unique; "deterministic" =
  there is a unique way in which outputs are determined.
- Then he rejects it: "this distinction is unnecessary" (2021: "specious"). An automaton is a
  model, not an implementation. Below it are a program, an ISA, a network, physics. One cannot
  have one word per level. If inputs and behavior are defined (Definition 1.1), "one word is
  sufficient. Determinism becomes a property of the combination of the model and the behavior
  that an observer can see."
- So "internally deterministic" is, for Lee, just "deterministic with a richer observer" (the
  observer also sees the schedule or trace). Lu & Scott's hierarchy formalizes exactly this
  view: each level is one choice of observer (equivalence).

My assessment (confidence 0.8): Lee's view and the two-word view do not conflict on facts. They
differ on style. Lee folds the internal/external question into the choice of model and
observer. The two-word view names the two most common observers. In engineering talk the two
words are still useful, because the default observer is not always clear.

## Indeterminacy (Hewitt): a third idea

- Hewitt: "Nondeterminism is a special case of Indeterminism." Indeterminacy comes from
  **arbiters**: which message arrives first is decided by physics, not by prior state.
- Wikipedia: "arrival orderings are indeterminate, they cannot be deduced from prior information."
  Actor model theory: "The arrival ordering means that the Actor model inherently has indeterminacy."
- This is about the *physical system*, not about the I/O function of a model. Actors are
  indeterminate in this sense; reactors move arrival-order effects to explicit **physical
  actions** and keep the rest determinate. See [Actors vs Reactors](../concurrency/actors-vs-reactors.md).

## Meaning for this project (reactor runtime in Scala 3)

My analysis, not from one source. Confidence 0.75.

- **What LF promises is determinacy**: for given input events (with tags), the tagged values on
  all ports and state variables are unique. Observer = tagged signals. This is Kahn-style
  determinacy with time added.
- **The parallel scheduler is not internally deterministic**: reactions in one level run on any
  thread in any order (reactor-cpp, reactor-rs, reactor-c). Wall-clock order, thread ids and
  interleavings vary between runs.
- In Lu & Scott terms, LF should satisfy roughly **Dataflow** equivalence at reaction
  granularity: each reaction reads the values written by the same upstream reactions, because
  same-level reactions share no ports or state. In Blelloch terms, the trace of
  (tag, reaction, inputs, outputs) is unique, so LF is **internally deterministic at reaction
  granularity**, without a fixed schedule. This is a conjecture; it needs a proof or a test.
- **Two roads to repeatable tests**:
  1. Make the model determinate (reactors, KPN, LVars). Repeatability holds for every schedule.
  2. Make the execution deterministic (DMT like Kendo/CoreDet/dthreads, deterministic simulation
     testing, Cats Effect `TestControl` with a seed). Repeatability holds for one schedule; a
     small code change can change the result ("robust determinism" problem).
  The Scala runtime should take road 1 for semantics, and may use road 2 only to test the
  runtime itself.
- Test idea: run the same program with a sequential scheduler and with a parallel scheduler under
  many seeds; compare the trace of tagged port values. Equal traces = determinacy evidence.
  Also compare the (tag, reaction) trace to test the Dataflow-level claim.

## Open questions

- Does any LF document state the exact equivalence (observer) of its determinism theorem in
  Lu & Scott terms? The Lean proof (Rossel et al. 2023) compares whole execution states (reactor, tag,
  progress, events) at equal tag and progress
  ([Formal Verification of Reactors](formal-verification-of-reactors.md)). In Lu & Scott terms this
  is close to FinalState per tag.
- Milner's book chapter 11 is not in `raw/` (only secondary quotes). Exact wording of
  "determinate" and "strongly determinate" is unverified.

## See Also

- [Classic Determinacy Theory](classic-determinacy-theory.md)
- [Deterministic Parallel Programming](../concurrency/deterministic-parallel-programming.md)
- [Deterministic Concurrency](deterministic-concurrency.md)
- [Determinism as a Property of Models](determinism-as-model-property.md)
- [Tagged Signal Model](../concurrency/tagged-signal-model.md)
- [Synchronous Languages](../concurrency/synchronous-languages.md)
- [Deterministic Simulation Testing](../concurrency/deterministic-simulation-testing.md)
- [Cats Effect TestControl](../scala/cats-effect-testcontrol.md)
- [Kahn Process Networks](../concurrency/kahn-process-networks.md)
