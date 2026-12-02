# Kendo: Efficient Deterministic Multithreading in Software (Olszewski, Ansel, Amarasinghe, ASPLOS 2009)

> Source: https://people.csail.mit.edu/mareko/asplos073-olszewski.pdf
> Collected: 2026-12-02
> Published: 2009-03

Marek Olszewski, Jason Ansel, Saman Amarasinghe. MIT CSAIL. ASPLOS '09, March 7-11, 2009,
Washington, DC.

## Abstract

> Although chip-multiprocessors have become the industry standard, developing parallel applications
> that target them remains a daunting task. Non-determinism, inherent in threaded applications,
> causes significant challenges for parallel programmers by hindering their ability to create
> parallel applications with repeatable results. [...]
> This paper introduces Kendo: a new software-only system that provides deterministic
> multithreading of parallel applications. Kendo enforces a deterministic interleaving of lock
> acquisitions and specially declared non-protected reads through a novel dynamically load-balanced
> deterministic scheduling algorithm. The algorithm tracks the progress of each thread using
> performance counters to construct a deterministic logical time that is used to compute an
> interleaving of shared data accesses that is both deterministic and provides good load balancing.

## 1. Introduction

> Application developers rely heavily on the fact that given the same input, a program will produce
> the same output. Sequential programs, by construction, typically provide this desirable property
> of deterministic execution. However, in shared memory multithreaded programs, deterministic
> behavior is not inherent. When executed, such applications can experience one of many possible
> interleavings of memory accesses to shared data. As a result, multithreaded programs will often
> execute non-deterministically following different internal states that can sometimes lead to
> different outputs.

> In this paper, we argue that non-determinism is not a requisite aspect of threads. Instead,
> thread communication through shared memory can be interleaved in a deterministic manner in order
> to restore the determinism guarantees provided by sequential programs. We define this property as
> deterministic multithreading, and classify it into the following two categories:
> - Strong determinism ensures a deterministic order of all memory accesses to shared data for a
>   given program input.
> - Weak determinism ensures a deterministic order of all lock acquisitions for a given program
>   input.

> Strong determinism is guaranteed to produce the same output for every run with a given program
> input. While this is an attractive property, we conjecture that it cannot be provided efficiently
> without hardware support. Weak determinism offers the same guarantee for exactly those inputs that
> lead to race-free executions under the deterministic scheduler -- that is, executions in which all
> accesses to shared data are protected by locks. For a given input, this property can be checked
> with a dynamic data race detector. For programs without data races, strong determinism and weak
> determinism offer equivalent guarantees.

> A number of existing parallel programming models also offer an improved level of determinism for
> specific styles of parallelism. In the fork/join model used by the Cilk language (Frigo et al.
> 1998), Cilk can detect data races and (if locks are not used) offer deterministic outcomes in
> their absence. [...]
> Additionally, record/replay systems can be used to help programmers reproduce bugs in programs
> that behave nondeterministically. These systems can provide strong determinism between a single
> record process and a set of replay processes. However, record/replay can provide neither strong
> nor weak determinism between different execution recordings. Two executions with identical inputs
> running in isolation are not guaranteed to behave the same way.

> This paper makes the following contributions: (i) we introduce the concept of weak and strong
> determinism; (ii) we introduce the notion of deterministic logical time and show how to
> efficiently obtain it on today's commodity hardware; (iii) we present a new algorithm that uses
> deterministic logical time to efficiently provide weak determinism on today's commodity
> multiprocessors. This technique is the first to provide deterministic execution of parallel
> applications on commodity machines without requiring a record stage; [...]

## 2. Benefits of Deterministic Multithreading (excerpts)

> Repeatability: Users have come to expect a repeatability guarantee from software. Given the same
> inputs, the program should produce the same outputs.

> Testing: Comparing a program output to previously created "correct" output is a standard
> technique of verifying correctness in regression testing. This approach does not fare well with
> parallel applications that exhibit non-deterministic output, or have non-deterministic internal
> state that needs to be verified. By using Kendo programmers can eliminate non-determinism to
> enable correctness testing via program equivalence (Lee 2006).

> Additionally, Kendo can be combined with a dynamic race detector to help identify races that are a
> result of incorrect synchronization. Under Kendo, a dynamic race detector is guaranteed to detect
> the first race to occur on a given input since the program will run deterministically up until
> that point.

## 3.1 Deterministic Logical Time

> We use the notion of deterministic logical time as an abstract counterpart to physical time,
> which we use to deterministically order events in a shared memory parallel application.
> Deterministic logical time is constructed from P monotonically increasing deterministic logical
> clocks, where P is the number of threads in the application. Unlike Lamport Clocks (Lamport
> 1978), deterministic logical clocks are computed independently and never updated based on the
> progress of other threads. Such updates would make the clocks non-deterministic.

> Deterministic logical clocks can be constructed by counting arbitrary events being performed by
> each thread, so long as those events are repeatable from run to run.

## Collector note

Kendo's "strong/weak determinism" are both properties of the internal schedule (order of
accesses / lock acquisitions), not of output alone. This is "determinism" in the
execution-schedule sense, contrasted with output "determinacy".
