# SCCharts: Sequentially Constructive Statecharts for Safety-Critical Applications (von Hanxleden et al., PLDI 2014)

> Source: https://rtsys.informatik.uni-kiel.de/~biblio/downloads/papers/pldi14.pdf
> Collected: 2026-12-02
> Published: 2014-06

_R. von Hanxleden, B. Duderstadt, C. Motika, S. Smyth, M. Mendler, J. Aguado, S. Mercer, O. O'Brien. ACM SIGPLAN PLDI'14, pp. 372-383, DOI 10.1145/2594291.2594310. This is reference [71] that Lee (TECS 2021, "Determinism", Section 3.5) and Lee (Deterministic Concurrency, 2026, Section 1.2.4) cite as an example of the "determinate" vs "deterministic" distinction. Text extracted with `pdftotext`._

## Abstract

We present a new visual language, SCCharts, designed for specifying safety-critical reactive systems. SCCharts use a statechart notation and provide determinate concurrency based on a synchronous
model of computation (MoC), without restrictions common to previous synchronous MoCs. Specifically, we lift earlier limitations
on sequential accesses to shared variables, by leveraging the sequentially constructive MoC. [...]

Keywords: Statecharts, synchronous languages, visual languages,
determinacy, concurrency, hw/sw-synthesis, safety-critical systems

## 1. Introduction (excerpt: the key definition)

[...] One of the semantical issues identified early on for statecharts is the question of determinacy, which is
not surprising as statecharts include concurrency and hence are potentially subject to race conditions. Adopting Milner's distinction
of determinacy and determinism [19], we consider a computation
as determinate if the same sequence of inputs produces the same
sequence of outputs, as opposed to deterministic computations,
which in addition have identical internal behavior/scheduling. In
many application areas, including the area of safety-critical applications that has motivated the work presented here, determinacy is
a strict requirement. Given a sequence of input stimuli, a safety-critical reactive system must always produce the same sequence of
outputs, even if the internal behavior involves concurrency. Many
statechart variants do not fulfill this determinacy requirement; e. g.,
STATEMATE, the original statecharts tool, detected potential nondeterminacy at run-time, but not at compile time.

One approach for achieving determinacy, successfully employed by the family of synchronous languages, is to abstract execution time away. This implies unique variable (or signal) values throughout an instantaneous reaction chain, or tick, which
eliminates race conditions. This concept has also been applied to
statechart-like visual languages, such as André's SyncCharts [2].

The synchronous model of computation (SMoC) is a sound approach that solves the determinacy issue. However, it is quite restrictive due to the "only one value per reaction" requirement. [...]

Reference [19]: R. Milner. Communication and Concurrency. Prentice Hall, 1989.

## 2.7 Sequential Constructiveness (excerpts)

DEFINITION 6 (Acyclic Sequential Constructiveness (ASC)). An
SCChart is acyclic sequentially constructive (ASC) if its →ins
order is acyclic.

THEOREM 7. An ASC program scheduled according to →ins produces determinate input/output behavior.

[...] The iur protocol requires the write in HandleA to precede the concurrent read in HandleB. This can be achieved by scheduling HandleA
before HandleB, and once this is assured, all executions of ABO will
produce determinate results.

[...] However, the SC MoC allows to relax
this in several ways without losing determinacy:

[...] 2. We can permit →ins cycles that solely contain →seq edges.
Such cycles due to purely sequential control flow do not open
any room for scheduler-induced non-determinacy. [...]
