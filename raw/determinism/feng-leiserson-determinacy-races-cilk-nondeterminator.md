# Efficient Detection of Determinacy Races in Cilk Programs (Feng & Leiserson, SPAA 1997)

> Source: https://homes.cs.washington.edu/~mernst/teaching/6.893/readings/feng-spaa97.pdf
> Collected: 2026-12-02
> Published: 1997-06

Mingdong Feng (National University of Singapore), Charles E. Leiserson (MIT LCS). SPAA '97,
DOI 10.1145/258492.258493. Journal version: Theory of Computing Systems 32(3):301-326, 1999,
DOI 10.1007/s002240000120. Text is verbatim from an OCR'd scan of the SPAA paper; obvious OCR
character errors (e.g. "deteet", "detertninacy", "rdso") are corrected silently, words unchanged.

## Abstract

> A parallel multithreaded program that is ostensibly deterministic may nevertheless behave
> nondeterministically due to bugs in the code. These bugs are called determinacy races, and they
> result when one thread updates a location in shared memory while another thread is concurrently
> accessing the location. We have implemented a provably efficient determinacy-race detector for
> Cilk, an algorithmic multithreaded programming language. If a Cilk program run on a given input
> data set has a determinacy race, our debugging tool, which we call the "Nondeterminator,"
> guarantees to detect and localize the race.

> The core of the Nondeterminator is an asymptotically efficient serial algorithm (inspired by
> Tarjan's nearly linear-time least-common-ancestors algorithm) for detecting determinacy races in
> series-parallel directed acyclic graphs. For a Cilk program that runs in T time on one processor
> and uses v shared-memory locations, the Nondeterminator runs in O(T alpha(v, v)) time, where alpha
> is Tarjan's functional inverse of Ackermann's function [...].

## 1 Introduction

> Cilk [5, 20] is an algorithmic multithreaded programming language whose threads can concurrently
> access (read or write) shared memory without blocking. Many Cilk programs are intended to be
> deterministic, in that a given program produces the same behavior no matter how its threads are
> scheduled. If a thread updates a location while another thread is concurrently accessing the
> location, however, a determinacy race occurs, which may cause the program to behave
> nondeterministically. That is, different runs of the same program may produce different
> behaviors. Determinacy-race bugs are notoriously hard to detect by normal debugging techniques,
> such as breakpointing, because they are not easily repeatable. This paper describes a system we
> call the "Nondeterminator" to detect determinacy races in Cilk programs.

> Determinacy races have been given many different names in the literature. For example, they are
> sometimes called access anomalies [7], data races [12], race conditions [19], or harmful
> shared-memory accesses [16]. Netzer and Miller [15] clarify different types of races and define a
> general race or determinacy race to be a race that causes a supposedly deterministic program to
> behave nondeterministically. (They also define a data race or atomicity race to be a race in a
> nondeterministic program involving nonatomic accesses to critical regions.) We prefer the more
> descriptive term "determinacy race." Emrath and Padua [9] call a deterministic program internally
> deterministic if the program execution on the given input exhibits no determinacy race and
> externally deterministic if the program has determinacy races but its output is deterministic
> because of the commutative and associative operations performed on the shared locations. Our
> Nondeterminator program checks whether a Cilk program is internally deterministic, and we have
> also extended the Nondeterminator to check whether a Cilk program is externally deterministic
> when the program contains "atomic accumulations."

> [...] In this program, both of the parallel instantiation of procedure foo() update the shared
> variable x in the x = x + 1 statement. This statement actually causes the processor executing the
> thread to perform a read on x, increment the value, and then write the value back into x. Since
> these operations are not atomic, both might update x at the same time, Figure 4 shows how this
> determinacy race can cause x to take on different values if the threads comprising the two
> instantiation of foo() are scheduled simultaneously.

## The Nondeterminator (section 2, excerpt)

> The Nondeterminator determinacy-race detector takes as input a Cilk program and an input data set
> and either determines which locations in the program are subject to determinacy races when the
> program is run on the data set, or else certifies that the program is race free when run on the
> data set. In general, a determinacy race occurs whenever two threads access the same location and
> one of the accesses is a write. [...] The Nondeterminator is not a program verifier, because the
> Nondeterminator cannot certify that the program is race free for all input data sets. Rather, it
> is a debugging tool. The Nondeterminator only checks a program on a particular input data set.
> What it verifies is that every possible scheduling of the program execution produces the same
> behavior. Moreover, even though the Nondeterminator detects determinacy races in parallel
> programs, it is itself a serial program.

## Correctness

> Theorem 10 The SP-bags algorithm detects a determinacy race in a Cilk program if and only if a
> determinacy race exists.

## Terminology note (collector)

Feng & Leiserson map Emrath & Padua's "internally/externally determinate" onto "internally/externally
deterministic", and adopt "determinacy race" (Netzer & Miller footnote 2) for a "general race".
