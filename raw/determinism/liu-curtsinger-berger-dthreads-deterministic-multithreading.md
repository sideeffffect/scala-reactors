# DTHREADS: Efficient Deterministic Multithreading (Liu, Curtsinger, Berger, SOSP 2011)

> Source: https://people.cs.umass.edu/~emery/pubs/dthreads-sosp11.pdf
> Collected: 2026-12-02
> Published: 2011-10

Tongping Liu, Charlie Curtsinger, Emery D. Berger. UMass Amherst. SOSP '11, October 23-26, 2011,
Cascais, Portugal.

## Abstract (excerpt)

> Multithreaded programming is notoriously difficult to get right. A key problem is
> non-determinism, which complicates debugging, testing, and reproducing errors. One way to simplify
> multithreaded programming is to enforce deterministic execution, but current deterministic systems
> for C/C++ are incomplete or impractical. These systems require program modification, do not ensure
> determinism in the presence of data races, do not work with general-purpose multithreaded
> programs, or run up to 8.4x slower than pthreads.
> This paper presents DTHREADS, an efficient deterministic multithreading system for unmodified
> C/C++ applications that replaces the pthreads library. DTHREADS enforces determinism in the face
> of data races and deadlocks.

## 1. Introduction (excerpts)

> Instead of testing, one promising alternative approach is to attack the problem of concurrency
> bugs by eliminating its source: non-determinism. A fully deterministic multithreaded system would
> prevent Heisenbugs by ensuring that executions of the same program with the same inputs always
> yield the same results, even in the face of race conditions in the code.

> Several recent software-only proposals aim at providing deterministic multithreading for C/C++
> programs, but these suffer from a variety of disadvantages. Kendo ensures determinism of
> synchronization operations with low overhead, but does not guarantee determinism in the presence
> of data races [22]. Grace prevents all concurrency errors but is limited to fork-join programs.
> [...] CoreDet, a compiler and runtime system, enforces deterministic execution for arbitrary
> multithreaded C/C++ programs [3]. However, it exhibits prohibitively high overhead [...] and
> generates thread interleavings at arbitrary points in the code, complicating program debugging
> and testing.

Contributions:

> DTHREADS guarantees deterministic execution of multithreaded programs even in the presence of data
> races. Given the same sequence of inputs or OS events, a program using DTHREADS always produces
> the same output.

## Related work: "robust determinism"

> [...] This instruction-based commit schedule is also brittle: even small changes to the input or
> program can cause a program to behave differently, effectively ruling out printf debugging.
> DTHREADS uses synchronization operations as boundaries for transactions, so changing the code or
> input does not affect the schedule as long as the sequence of synchronization operations remains
> unchanged. We call this more stable form of determinism robust determinism.

> dOS [4] is an extension to CoreDet that uses the same deterministic scheduling framework. dOS
> provides deterministic process groups (DPGs), which eliminate all internal non-determinism and
> control external non-determinism by recording and replaying interactions across DPG boundaries.

> Finally, some recent proposals provide limited determinism. Kendo guarantees a deterministic order
> of lock acquisitions on commodity hardware ("weak determinism"); Kendo only enforces full
> ("strong") determinism for race-free programs [22]. TERN [15] uses code instrumentation to memoize
> safe thread schedules for applications, and uses these memoized schedules for future runs on the
> same input. Unlike these systems, DTHREADS guarantees full determinism even in the presence of
> races.

## 7.2 Limitations

> External non-determinism: DTHREADS provides only internal determinism. It does not guarantee
> determinism when a program's behavior depends on external events, such as system time or the
> arrival order of network packets. The dOS framework is a proposed OS mechanism that provides
> system-level determinism [4].

## 8. Conclusion (excerpt)

> DTHREADS not only ensures full internal determinism -- eliminating data races as well as
> deadlocks -- but does so in a way that is portable and easy to understand.

## Collector note

Here "internal vs external" determinism means nondeterminism sources inside the process (thread
scheduling) vs outside it (time, network). This is NOT Emrath & Padua's internal/external
determinacy (execution trace vs output). Same words, different axis.
