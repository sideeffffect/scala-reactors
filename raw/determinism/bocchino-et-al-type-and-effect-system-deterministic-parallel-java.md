# A Type and Effect System for Deterministic Parallel Java (Bocchino et al., OOPSLA 2009)

> Source: http://dpj.cs.illinois.edu/DPJ/Publications_files/DPJ-OOPSLA-2009.pdf
> Collected: 2026-12-02
> Published: 2009-10

Robert L. Bocchino Jr., Vikram S. Adve, Danny Dig, Sarita V. Adve, Stephen Heumann, Rakesh
Komuravelli, Jeffrey Overbey, Patrick Simmons, Hyojin Sung, Mohsen Vakilian. UIUC.
OOPSLA 2009, October 25-29, 2009, Orlando, Florida (per the paper's ACM notice).

## Abstract

> Today's shared-memory parallel programming models are complex and error-prone. While many
> parallel programs are intended to be deterministic, unanticipated thread interleavings can lead to
> subtle bugs and nondeterministic semantics. In this paper, we demonstrate that a practical type
> and effect system can simplify parallel programming by guaranteeing deterministic semantics with
> modular, compile-time type checking even in a rich, concurrent object-oriented language such as
> Java. [...]

## 1 Introduction (excerpts)

> The irony is that a vast number of computational algorithms (though not all) are in fact
> deterministic: a given input is always expected to produce the same output. Almost all scientific
> computing, encryption/decryption, sorting, compiler and program analysis, and processor simulation
> algorithms exhibit deterministic behavior. Today's parallel programming models force programmers
> to implement such algorithms in a nondeterministic notation and then convince themselves that the
> behavior will be deterministic.

> By contrast, a deterministic-by-default programming model [9] can guarantee that any legal
> program produces the same externally visible results in all executions with a particular input
> unless nondeterministic behavior is explicitly requested by the programmer in disciplined ways.
> Such a model can make parallel application development and maintenance easier for several
> reasons. Programmers do not have to reason about notoriously subtle and difficult issues such as
> data races, deadlocks, and memory models. They can start with a sequential implementation and
> incrementally add parallelism, secure in the knowledge that the program behavior will remain
> unchanged. They can use familiar sequential tools for debugging and testing. Importantly, they can
> test an application only once for each input [19].

> We believe that a type and effect system [27, 26, 12, 30] is an important part of the solution to
> providing guaranteed deterministic semantics for imperative, object-oriented languages. [...] The
> compiler can then check, using simple modular analysis, that all pairs of memory accesses either
> commute with each other (e.g., they are both reads, or they access disjoint parts of the heap) or
> are properly synchronized to ensure determinism.

> We also introduce an invocation effect, together with simple commutativity annotations, to permit
> the parallel invocation of operations that may actually interfere at the level of reads and
> writes, but still commute logically, i.e., produce the same final (logical) behavior. This
> mechanism supports concurrent data structures such as concurrent sets, hash maps, atomic
> counters, etc.

> 3. Language Definition. We have designed a language called DPJ that incorporates the type and
> effect system into a modern O-O language (Java) in such a way that it supports the full
> flexibility of the sequential subset of Java, enables incremental porting of Java code to DPJ, and
> guarantees semantic equivalence between a DPJ program and its obvious sequential Java version.

## 5. Commutativity Annotations

> Sometimes to express parallelism we need to look at interference in terms of higher-level
> operations than read and write [29]. For example, insertions into a concurrent Set can go in
> parallel and preserve determinism even though the order of interfering reads and writes inside
> the Set implementation is nondeterministic. Another such example is computing connected components
> of a graph in parallel.

> In DPJ, we address this problem by adding two features. First, classes may contain declarations of
> the form m commuteswith m', where m and m' are method names, indicating that any pair of
> invocations of the named methods may be safely done in parallel, regardless of the read and write
> effects of the methods. [...] In effect, the commuteswith annotation says that (1) the two
> invocations are atomic with respect to each other, i.e., the result will be as if one occurred and
> then the other; and (2) either order of invocation produces the same result.

> The commutativity property itself is not checked by the compiler; [...] Our effect system does
> guarantee deterministic results for an application using a commutative operation, assuming that
> the operation declared commutative is indeed commutative.

## Collector note

DPJ "determinism" = same externally visible result per input ("deterministic-by-default",
cites [9] = HotPar 2009). Commuting methods allow nondeterministic internal read/write order
(Emrath-Padua "externally determinate") while the program counts as deterministic.
