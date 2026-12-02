# Internally Deterministic Parallel Algorithms Can Be Fast (Blelloch, Fineman, Gibbons, Shun, PPoPP 2012)

> Source: https://jshun.csail.mit.edu/determ.pdf
> Collected: 2026-12-02
> Published: 2012-02

Guy E. Blelloch (CMU), Jeremy T. Fineman (Georgetown), Phillip B. Gibbons (Intel Labs Pittsburgh),
Julian Shun (CMU). PPoPP '12, February 25-29, 2012, New Orleans.

## Abstract (excerpt)

> The virtues of deterministic parallelism have been argued for decades and many forms of
> deterministic parallelism have been described and analyzed. Here we are concerned with one of the
> strongest forms, requiring that for any input there is a unique dependence graph representing a
> trace of the computation annotated with every operation and value. This has been referred to as
> internal determinism, and implies a sequential semantics -- i.e., considering any sequential
> traversal of the dependence graph is sufficient for analyzing the correctness of the code. In
> addition to returning deterministic results, internal determinism has many advantages including
> ease of reasoning about the code, ease of verifying correctness, ease of debugging, ease of
> defining invariants, ease of defining good coverage for testing, and ease of formally, informally
> and experimentally reasoning about performance. [...]

> [...] We leverage an approach to determinism suggested by Steele (1990), which is to use nested
> parallelism with commutative operations.

## 1. Introduction -- the taxonomy of determinism

> One of the key challenges of parallel programming is dealing with nondeterminism. For many
> computational problems, there is no inherent nondeterminism in the problem statement, and indeed
> a serial program would be deterministic -- the nondeterminism arises solely due to the parallel
> program and/or due to the parallel machine and its runtime environment. The challenges of
> nondeterminism have been recognized and studied for decades [23, 24, 37, 42]. Steele's 1990
> paper, for example, seeks "to prevent the behavior of the program from depending on any accidents
> of execution order that can arise from the indeterminacy" of asynchronous programs [42].

> While there seems to be a growing consensus that determinism is important, there is disagreement
> as to what degree of determinism is desired (worth paying for). Popular options include:
> - Data-race free [2, 22], which eliminate a particularly problematic type of nondeterminism: the
>   data race. Synchronization constructs such as locks or atomic transactions protect ordinary
>   accesses to shared data, but nondeterminism among such constructs (e.g., the order of lock
>   acquires) can lead to considerable nondeterminism in the execution.
> - Determinate (or external determinism), which requires that the program always produces the
>   same output when run on the same input. Program executions for a given input may vary widely, as
>   long as the program "converges" to the same output each time.
> - Internal determinism, in which key aspects of intermediate steps of the program are also
>   deterministic, as discussed in this paper.
> - Functional determinism, where the absence of side-effects in purely functional languages make
>   all components independent and safe to run in parallel.
> - Synchronous parallelism, where parallelism proceeds in lock step (e.g., SIMD-style) and each
>   step has a deterministic outcome.

> There are trade-offs among these options, with stronger forms of determinism often viewed as
> better for reasoning and debugging but worse for performance and perhaps programmability.

> In this paper, we advocate a particular form of internal determinism as providing such a sweet
> spot for a class of nested-parallel (i.e., nested fork-join) computations in which there is no
> inherent nondeterminism in the problem statement. An execution of a nested-parallel program
> defines a dependence DAG (directed acyclic graph) that represents every operation executed by the
> computation (the nodes) along with the control dependencies among them (the edges). [...] We refer
> to this DAG when annotated with the operations performed at each node (including arguments and
> return values, if any) as the trace. Informally, a program/algorithm is internally deterministic if
> for any input there is a unique trace. This definition depends on the level of abstraction of the
> operations in the trace. At the most primitive level the operations could represent individual
> machine instructions, but more generally, and as used in this paper, it is any abstraction level
> at which the implementation is hidden from the programmer. We note that internal determinism does
> not imply a fixed schedule since any schedule that is consistent with the DAG is valid.

> Internal determinism has many benefits. In addition to leading to external determinism [37] it
> implies a sequential semantics -- i.e., considering any sequential traversal of the dependence DAG
> is sufficient for analyzing the correctness of the code.

References as cited: [35] R. H. B. Netzer and B. P. Miller, "What are race conditions?", LOPLAS
1(1), 1992. [37] S. S. Patil, "Closure properties of interconnections of determinate systems",
Project MAC conference on concurrent systems and parallel computation, 1970. [42] G. L. Steele
Jr., "Making asynchronous parallelism safe for the world", POPL 1990.

## 2. Programming Model -- Internal determinism (formal)

> Internal determinism. We adopt a strong notion of determinism here, often called internal
> determinism [35]. Not only must the output of the program be deterministic, but all intermediate
> values returned from operations must also be deterministic. We note that this does not preclude
> the use of pseudorandom numbers, where one can use, for example, the approach of Leiserson et al.
> [33] to generate deterministic pseudorandom numbers in parallel from a single seed, which can be
> part of the input.

> This paper defines determinism with respect to abstract operations and abstract state, not with
> respect to machine instructions and memory state. Nevertheless, the definition supplied here is
> general and applies to both cases. The difference hinges on the notion of "equivalence." Given a
> definition of equivalent operations, states, and values, we define internal determinism as
> follows.

> For a (completed) computation its trace is the final state along with the control-flow DAG on
> which operation nodes are (further) annotated with the values returned (if any). [...] Two
> control-flow DAGs are equivalent if they have the same graph structure and corresponding nodes are
> labeled with equivalent operations. Two traces are equivalent traces if they have equivalent final
> states, equivalent control-flow DAGs, and corresponding DAG nodes are annotated with equivalent
> return values.

> Definition 1. A program is internally deterministic if for any fixed input I, all possible
> executions with input I result in equivalent traces.

> Definition 2. Two operations f and g commute with respect to state S if the order in which they
> are performed does not matter. [...] (Note that there is no requirement that Sf = Sg'.)
> Moreover, we say that two operations commute if they commute with respect to all valid states S.

## Collector note

Explicit equation in a parallel-algorithms paper: "Determinate (or external determinism)" =
same output for same input; "internal determinism" = unique trace (DAG + values), which still
allows any schedule consistent with the DAG. Cites Patil 1970 for "determinate" and Netzer &
Miller for "internal determinism" (the term originates with Emrath & Padua 1988).
