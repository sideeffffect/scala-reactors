# A Monad for Deterministic Parallelism (Marlow, Newton, Peyton Jones, Haskell Symposium 2011)

> Source: https://simonmar.github.io/bib/papers/monad-par.pdf
> Collected: 2026-12-02
> Published: 2011-09-22

Simon Marlow (Microsoft Research), Ryan Newton (Intel), Simon Peyton Jones (Microsoft Research).
Haskell'11, September 22, 2011, Tokyo. The `monad-par` library.

## Abstract

> We present a new programming model for deterministic parallel computation in a pure functional
> language. The model is monadic and has explicit granularity, but allows dynamic construction of
> dataflow networks that are scheduled at runtime, while remaining deterministic and pure. The
> implementation is based on monadic concurrency, which has until now only been used to simulate
> concurrency in functional languages, rather than to provide parallelism. We present the API with
> its semantics, and argue that parallel execution is deterministic. [...]

## 1. Introduction (excerpts)

> The prospect of being able to express parallel algorithms in a pure functional language and thus
> obtain a guarantee of determinism is tantalising. Haskell, being a language in which effects are
> explicitly controlled by the type system, should be an ideal environment for deterministic
> parallel programming.

> In this paper we propose a new programming model for deterministic parallel programming in
> Haskell. It is based on a monad, has explicit granularity, and uses I-structures [1] for
> communication. The monadic interface, with its explicit fork and communication, resembles a
> non-deterministic concurrency API; however by carefully restricting the operations available to
> the programmer we are able to retain determinism and hence present a pure interface, while
> allowing a parallel implementation.

## 3. The Par API (excerpt)

> Computations in the Par monad can be extracted using runPar:
> `runPar :: Par a -> a`
> Note that the type of runPar indicates that the result has no side effects and does no I/O;
> hence, we are guaranteed that runPar produces a deterministic result for any given computation in
> the Par monad.

## 5. Operational Semantics (excerpts)

> The operational semantics will allow non-determinism in the reduction order, modeling a truly
> parallel implementation, but we will argue (in Section 5.2) that the result of any given
> application of runPar is deterministic.

> States obey a structural equivalence relation given by Figure 3, which specifies that parallel
> composition is associative and commutative [...] The three rules at the bottom of Figure 3
> declare that transitions may take place on any sub-state, and on states modulo equivalence. So the
> -> relation is inherently non-deterministic.

## 5.2 Determinism

> An informal argument for determinism follows. We require that if runPar M => N and
> runPar M => N', then N = N', and furthermore that if runPar M => N then there is no sequence of
> transitions starting from runPar M that reaches a state in which no reduction is possible.
> Informally, runPar M should either produce the same value consistently, or produce no value
> consistently (which is semantically equivalent to bottom).

> First, observe that the system contains no transitions that take a full IVar to an empty IVar, or
> that change the contents of a full IVar. A non-deterministic result can only arise due to a race
> condition: two different orderings of reductions that lead to a different result. To observe
> non-determinism, there must be multiple reduction sequences leading to applications of the rule
> (PutEmpty) for the same IVar with different values. [...] In the case where there is a choice
> between multiple puts, one of them will not be able to complete and will remain in the state, and
> thus the runPar transition will never be applicable.

> The reader interested in a full proof of determinism should refer to Budimlic et al. [4], which
> contains a proof of determinism for Featherweight CnC, a language which is essentially equivalent
> to Par.

## Collector note

"Deterministic" = the result of runPar is unique despite a nondeterministic reduction order
(determinacy of value; the schedule itself is free).
