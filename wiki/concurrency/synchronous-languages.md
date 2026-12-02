# Synchronous Languages (Esterel, Lustre, Signal)

> Sources: Benveniste, Caspi, Edwards, Halbwachs, Le Guernic, de Simone, 2003-01; Ptolemy II book (Lee et al.), 2014; Ghassemi et al., 2023-05; Sirjani, Lee, Khamespanah, 2020-07-02
> Raw: [Synchronous languages 12 years later](../../raw/concurrency/benveniste-synchronous-languages-12-years-later-2003.md); [Ptolemy II heterogeneous modeling](../../raw/concurrency/ptolemy-ii-heterogeneous-modeling-chapter.md); [Transparent actor model](../../raw/concurrency/ghassemi-et-al-transparent-actor-model-2023.md); [Verification of CPS](../../raw/concurrency/sirjani-lee-khamespanah-verification-of-cps-2020.md)

## Overview

Synchronous (synchronous-reactive, SR) languages execute in a sequence of global **ticks**
(reactions). Within a tick, computation and communication are conceptually instantaneous
(the **synchrony hypothesis**): every signal is either present with one value or absent, and
feedback is resolved as a **fixed point**. The three French languages are Esterel (imperative,
control), Lustre (declarative dataflow) and Signal (relational, multiclock). Reactors adopt the
SR semantics *inside one tag*: all reactions at a tag see a consistent snapshot, absence is
known, and reaction order follows dependencies. Between tags, reactors use discrete-event time.
So a reactor program is "DE between tags, SR within a tag".

## Core semantics

- At each tick, each signal (wire) is present with a value or absent. Absence is a real,
  observable value. Dataflow and Kahn networks have no such notion (Ptolemy II book).
- The program is a set of equations x = f(y), y = g(x). The tick computes a fixed point. A
  constructive (causal) fixed point must exist and be unique; otherwise the program is rejected.
- Esterel uses **constructive causality**: a program is valid if no static cycle is ever activated
  in a way that needs speculation. Checking constructiveness is costly.
- Lustre: a stream language; every stream has a **clock** (a boolean stream saying when it is
  present). The clock calculus is a type system (later inferred ML-style).
- Signal: a **multiclock** (polychronous) language; signals can have unrelated clocks; the compiler
  solves clock equations in an abstract domain of booleans, clocks and graphs.
- Determinism and bounded memory make these languages good for model checking and certified code
  generation.

## Industry

- Lustre was industrialized as SCADE. The drivers were Aerospatiale (now Airbus; A320, the first
  commercial fly-by-wire aircraft) and Merlin-Gerin (now Schneider Electric; N4 nuclear plants).
  Esterel Technologies (spun off for Esterel) later acquired SCADE.
- GALS (globally asynchronous, locally synchronous) design is the usual answer for distribution.

## Relation to reactors

| Aspect | Synchronous languages | Reactors / LF |
|--------|----------------------|---------------|
| Time | sequence of ticks; optionally fixed period | tags (time, microstep); ticks only where events exist |
| Within a tick | fixed point; absent is known | reactions at one tag in precedence order; absent is known |
| Cycles | constructive analysis | causality loops rejected at compile time; reaction granularity is coarser than a signal |
| Body code | in the language | arbitrary target-language code (C, C++, Rust, Python, TS) |
| Distribution | GALS, desynchronization | federations with tag-preserving coordination |
| Physical time | usually abstract ticks | tags bound to physical time at physical actions; deadlines |

Ghassemi et al. (2023): "the semantics of LF is close to synchronous languages". Sirjani, Lee,
Khamespanah (2020) use the logical-time (tick-level) transition system, "commonly used for
verifying programs written in synchronous languages", for LF model checking.

Own note: reactors give up fine-grained constructive causality (signals inside one reaction body
are opaque) in exchange for using ordinary imperative code in reaction bodies. The precedence graph
is built from declared triggers/effects, not from code analysis.

## See Also

- [Models of computation](models-of-computation.md)
- [Determinate vs deterministic](../determinism/determinate-vs-deterministic.md) (Berry: deterministic vs strongly deterministic; SCCharts: determinate vs deterministic)
- [Logical execution time](logical-execution-time.md)
- [Reactor model](../reactors/reactor-model.md)
- [Precedence graph](../reactors/precedence-graph.md)
- [Fixed-point semantics](../determinism/fixed-point-semantics.md)
- [Tagged signal model](tagged-signal-model.md)
