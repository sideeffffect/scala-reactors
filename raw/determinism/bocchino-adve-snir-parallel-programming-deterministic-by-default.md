# Parallel Programming Must Be Deterministic by Default (Bocchino, Adve, Adve, Snir, HotPar 2009)

> Source: https://www.usenix.org/legacy/event/hotpar09/tech/full_papers/bocchino/bocchino.pdf
> Collected: 2026-12-02
> Published: 2009-03

Robert L. Bocchino Jr., Vikram S. Adve, Sarita V. Adve, Marc Snir. University of Illinois at
Urbana-Champaign. First USENIX Workshop on Hot Topics in Parallelism (HotPar '09), Berkeley, March 2009.

## Abstract

> In today's widely used parallel programming models, subtle programming errors can lead to
> unintended nondeterministic behavior and hard to catch bugs. In contrast, we argue for a parallel
> programming model that is deterministic by default: deterministic behavior is guaranteed unless
> the programmer explicitly uses nondeterministic constructs. This goal is particularly challenging
> for modern object-oriented languages with expressive use of reference aliasing and updates to
> shared mutable state. We propose a broad research agenda in support of this goal, and we describe
> some of our own work to further that agenda.

## 1 Motivation (excerpts)

> Computations that use concurrency primarily for performance can be modeled as taking an input and
> computing some output. In such transformational computations, concurrency is not part of the
> problem specification. This is in contrast to event-based or reactive systems (such as web
> servers) where concurrency may be necessary for functionality (e.g., a distributed system) or
> correctness (e.g., bounded response times in interactive programs).

> Many, though not all, transformational computations are deterministic: a given input is always
> expected to produce the same output. This category is vast; it includes almost all scientific
> computing, signal processing, encryption/decryption, sorting and searching, compiler and program
> analysis, and processor simulators.

> [...] Second, there is no guarantee of determinism: the execution can follow one of a large
> number of interleavings of dependent memory accesses, and different interleavings can produce
> different results. A correctly written program may be deterministic, but correctness is difficult
> to check.

> In a recent article [13], Lee eloquently argues that if we are to have any hope of simplifying
> parallel programming for the vast majority of programmers and applications, then parallel
> programming models must greatly constrain the possible interleavings of program executions. In
> particular, deterministic algorithms must be expressible in a style that guarantees determinism,
> and nondeterministic behaviors, where desired, must be requested explicitly.

([13] is E. A. Lee, "The Problem with Threads", 2006.)

> How to specify explicit nondeterminism when needed? A deterministic-by-default language may need
> to support transformational computations that permit more than one acceptable answer. If so, the
> language must achieve three goals. First, any nondeterministic behavior must be explicit, e.g.,
> using nondeterministic control statements; hence the term "deterministic by default." Second, the
> nondeterminism should be carefully controlled so that programmers can reason about possible
> executions with relatively few interleavings. Third, nondeterministic code should be isolated from
> deterministic code so that the programmer can reason deterministically about the rest of the
> application.

## 2 Benefits and Costs of Determinism (definitions)

> A parallel program is deterministic if, for a given input, every execution of the program
> produces identical externally visible output. Many transformational parallel algorithms have this
> basic property. Here we restrict our attention to nondeterminism introduced by concurrency, and we
> ignore nondeterminism that can also occur in sequential programs (e.g., calls to gettimeofday).

> A parallel programming language is deterministic if every legal program in that language is
> deterministic. A deterministic parallel programming model (language or library) has significant
> advantages:
> - A deterministic program can be understood without concern for execution interleavings, data
>   races, or complex memory consistency models: the program behavior is completely defined by its
>   sequential equivalent.
> - [...]
> - Two separately developed but deterministic parallel components should be far easier to compose
>   than more general parallel code, because a deterministic component should have the same
>   behavior regardless of the external context within which it is executed.

> Deterministic semantics can also help with parallel performance. In particular, an explicitly
> parallel loop has sequential semantics with a parallel performance model [...]

> [...] when we must relax determinism guarantees for high performance, we can often still provide
> a library or framework interface that appears deterministic to the user, with the
> nondeterministic behavior hidden inside the implementation (Section 4.2).

## 3 Guaranteeing Determinism (excerpt)

> These emerging object-oriented languages and libraries are a valuable step; however, they lack
> any guarantees of determinism or even freedom from data races in the presence of shared
> references to mutable objects. Similarly, emerging research techniques like Galois [12] and Kendo
> [17] provide deterministic semantics for "correctly written" programs, but provide no guarantee
> that those requirements are met at compile-time or runtime.

> [...] runtime techniques are inherently input-dependent: one input may avoid determinism
> violations, while another one causes a violation.

## 4.1 Effect Systems (excerpt)

> In a correct DPJ program, nondeterminism cannot happen "by accident": any such behavior must be
> explicitly requested by the user, and a DPJ program with no such request has an "obvious"
> sequential equivalent.

> [...] An alternative approach is a fail-stop model that aborts the program if a deterministic
> violation occurs [20]. This approach gives a weaker guarantee, but it avoids the overhead of
> logging and rollback.

## 4.2.1 Local Nondeterminism

> Algorithms that are deterministic overall may benefit from "locally nondeterministic" behaviors
> for higher performance. Some operations, such as associative reductions, have deterministic final
> results but require a schedule-dependent order of internal operations for high performance.
> Similarly, some sequences of operations that produce deterministic final behavior as seen by an
> external observer may have schedule-dependent internal representations (i.e., memory state).
> Examples include a sequence of insert operations on a set or on a splay tree, or computing the
> connected components of a graph.

> Experienced programmers should be able to write such computations and encapsulate their code in
> libraries that have deterministic external behavior, with well-defined properties.

## 5 Explicit Nondeterminism (excerpt)

> [...] foreach is deterministic: it guarantees that the result is as if the iterates were executed
> atomically and in sequential order. foreach nd is nondeterministic and guarantees that the result
> is as if the iterates were executed atomically and in some arbitrary order.

## Collector note

The paper uses only "deterministic", never "determinate". Its definition is output-based
(Emrath & Padua's "determinate", incl. "externally determinate"); "locally nondeterministic"
internals with deterministic external behavior are explicitly allowed.
