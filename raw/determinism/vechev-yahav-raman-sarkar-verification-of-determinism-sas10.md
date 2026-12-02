# Automatic Verification of Determinism for Structured Parallel Programs (Vechev, Yahav, Raman, Sarkar, SAS 2010)

> Source: https://csaws.cs.technion.ac.il/~yahave/papers/sas10.pdf
> Collected: 2026-12-02
> Published: 2010-09

Martin Vechev, Eran Yahav (IBM T.J. Watson), Raghavan Raman, Vivek Sarkar (Rice). Static Analysis
Symposium (SAS) 2010, LNCS 6337 (Springer chapter 10.1007/978-3-642-15769-1_28 per search result).
Habanero-style async/finish programs; tool DICE.

## Abstract

> We present a static analysis for automatically verifying determinism of structured parallel
> programs. The main idea is to leverage the structure of the program to reduce determinism
> verification to an independence property that can be proved using a simple sequential analysis.
> Given a task-parallel program, we identify program fragments that may execute in parallel and
> check that these fragments perform independent memory accesses using a sequential analysis. [...]

## 1 Introduction (excerpts)

> To simplify reasoning about parallel programs, it is desirable to reduce the number of
> interleavings that a programmer has to consider [19,4]. One way to achieve that is to require
> parallel programs to be deterministic. Informally, determinism means that for a given input state,
> the parallel program will always produce the same output state. Determinism is an attractive
> correctness property as it abstracts away the interleavings underlying a computation.

> Related Work Recently, there has been growing interest in dynamically checking determinism
> [5,33]. The main weakness of such dynamic techniques is that they may miss executions where
> determinism violations occur. Other approaches have also explored building deterministic programs
> by construction, both in the language [10,4] and via dynamic mechanisms such as modifying the
> scheduler [8,28]. A related property that has gained much attention over the years is
> race-freedom (e.g., [13,27,22,34,25,27,11]). However, race-freedom and determinism are not
> comparable properties: a parallel program can be race-free but not deterministic or deterministic
> but not race-free.

## 3.1 Determinism

> Determinism is generally defined as producing observationally equivalent outputs on all
> executions starting from observationally equivalent inputs.
> In this paper, we establish determinism of parallel programs by proving that shared memory
> accesses made by statements in different tasks are independent. This is a stronger condition
> which sidesteps the need to define "observational equivalence", a notion that is often very
> challenging to define for real programs.

## Related Work (excerpt)

> Recent papers by Burnim and Sen [5] and Sadowski et. al [33] focus on checking determinism
> dynamically. The first work focuses on user-defined notion of observationally equivalent states
> while the second paper checks for absence of conflicts.

## Collector note

Output-based definition ("observationally equivalent outputs"), proven via a stronger structural
condition (task independence, i.e. no conflicting accesses between parallel tasks). Explicitly
states race-freedom and determinism are incomparable (for general programs with locks).
