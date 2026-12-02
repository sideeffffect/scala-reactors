# Grace: Safe Multithreaded Programming for C/C++ (Berger, Yang, Liu, Novark, OOPSLA 2009)

> Source: https://people.cs.umass.edu/~emery/pubs/grace-oopsla09.pdf
> Collected: 2026-12-02
> Published: 2009-10

Emery D. Berger, Ting Yang, Tongping Liu, Gene Novark. UMass Amherst. OOPSLA 2009, October 25-29,
2009, Orlando.

## Abstract

> The shift from single to multiple core architectures means that programmers must write
> concurrent, multithreaded programs in order to increase application performance. Unfortunately,
> multithreaded applications are susceptible to numerous errors, including deadlocks, race
> conditions, atomicity violations, and order violations. These errors are notoriously difficult for
> programmers to debug.
> This paper presents Grace, a software-only runtime system that eliminates concurrency errors for a
> class of multithreaded programs: those based on fork-join parallelism. By turning threads into
> processes, leveraging virtual memory protection, and imposing a sequential commit protocol, Grace
> provides programmers with the appearance of deterministic, sequential execution, while taking
> advantage of available processing cores to run code concurrently and efficiently.

Keywords: "Concurrency, determinism, deterministic concurrency, fork-join, sequential semantics".

## 1. Introduction (excerpts)

> Grace manages the execution of multithreaded programs with fork-join parallelism so that they
> become behaviorally equivalent to their sequential counterparts: every thread spawn becomes a
> sequential function invocation, and locks become no-ops.

> This execution model eliminates most concurrency errors that can arise due to multithreading (see
> Table 1). By converting lock operations to no-ops, Grace eliminates deadlocks. By committing state
> changes deterministically, Grace eliminates race conditions. By executing threads in program
> order, Grace eliminates atomicity violations and greatly reduces the risk of order violations.
> Finally, by enforcing sequential semantics and thus sequential consistency, Grace eliminates the
> need for programmers to reason about complex underlying memory models.

> Under Grace, threads execute optimistically, writing their updates speculatively but locally. As
> long as the threads do not conflict, that is, they do not have read-write dependencies on the same
> memory location, then Grace can safely commit their effects. In case of a conflict, Grace commits
> the earliest thread in program order from the conflicting set of threads. Rather than executing
> threads atomically, Grace uses events like thread spawns and joins as commit points that divide
> execution into pieces of work, and enforces a deterministic execution that matches a sequential
> execution.

> This deterministic execution model allows programmers to reason about their programs as if they
> were serial programs, making them easier to understand and debug [2].

## Collector note

Grace's notion: determinism = equivalence to the (unique) sequential elision of a fork-join
program ("sequential semantics"). The paper cites Feng & Leiserson's determinacy-race work.
