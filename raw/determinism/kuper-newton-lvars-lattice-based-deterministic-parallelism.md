# LVars: Lattice-based Data Structures for Deterministic Parallelism (Kuper & Newton, FHPC 2013)

> Source: https://web.archive.org/web/2014id_/http://www.cs.indiana.edu/~lkuper/papers/2013-lvars-draft.pdf
> Collected: 2026-12-02
> Published: 2013-09

Lindsey Kuper, Ryan R. Newton, Indiana University. 2nd ACM SIGPLAN Workshop on Functional
High-Performance Computing (FHPC '13, co-located with ICFP), Boston, Sept 2013, pp. 71-84,
DOI 10.1145/2502323.2502326. The ACM PDF returned HTTP 403; the text below is from the author's
camera-ready draft (linked from https://decomposition.al/blog/2013/07/17/two-lvars-papers/, via
the Internet Archive). It may differ slightly from the final ACM version.

## Abstract

> Programs written using a deterministic-by-construction model of parallel computation are
> guaranteed to always produce the same observable results, offering programmers freedom from
> subtle, hard-to-reproduce nondeterministic bugs that are the scourge of parallel software. We
> present LVars, a new model for deterministic-by-construction parallel programming that generalizes
> existing single-assignment models to allow multiple assignments that are monotonically increasing
> with respect to a user-specified lattice. LVars ensure determinism by allowing only monotonic
> writes and "threshold" reads that block until a lower bound is reached. We give a proof of
> determinism and a prototype implementation for a language with LVars and describe how to extend
> the LVars model to support a limited form of nondeterminism that admits failures but never wrong
> answers.

## 1 Introduction (excerpts)

> Since pure programming with futures is a poor fit for producer/consumer computations, one might
> then turn to stateful deterministic parallel models. Shared state between computations allows the
> possibility for data races that introduce nondeterminism, so any parallel model that hopes to
> preserve determinism must do something to tame sharing -- that is, to restrict access to mutable
> state shared among concurrent computations.

> Although most of these uses incorporate IVars into already-nondeterministic programming
> environments, the monad-par Haskell library [23] uses IVars in a deterministic-by-construction
> setting, allowing user-created threads to communicate through IVars without requiring IO, so that
> such communication can occur anywhere inside pure programs.

> [...] Yet there is little in the way of a theory of monotonic data structures as a basis for
> deterministic parallelism.

> This is a challenge problem for deterministic parallel programming: existing parallel solutions
> [1] often use a nondeterministic traversal of the connected component (even though the final
> connected component is deterministic) [...]

## 3 Lattices, Stores, and Determinism (excerpts)

> In this setting of shared mutable state, the trick that lambda-LVar employs to maintain
> determinism is that stores contain LVars, which are a generalization of IVars. Whereas IVars are
> single-assignment variables -- either empty or filled with an immutable value -- an LVar may have
> an arbitrary number of states forming a set D, which is partially ordered by a relation
> [sqsubseteq]. An LVar can take on any sequence of states from D, so long as that sequence respects
> the partial order -- that is, updates to the LVar (made via the put operation) are inflationary
> with respect to [sqsubseteq]. Moreover, the get operation allows only limited observations of the
> LVar's state.

> Every pair of elements in D has a least upper bound (lub). Intuitively, the existence of a lub for
> every two elements in D means that it is possible for two subcomputations to independently update
> an LVar, and then deterministically merge the results by taking the lub of the resulting two
> states.

## 5 Proof of determinism (statement)

> Theorem 1 (Determinism). If sigma -->* sigma' and sigma -->* sigma'', and neither sigma' nor
> sigma'' can take a step except by E-Refl or E-ReflErr, then sigma' = sigma''.

> Discussion: Termination. Above we have followed Budimlic et al. [7] in treating determinism
> separately from the issue of termination. Yet one might legitimately be concerned that in
> lambda-LVar, a configuration could have both an infinite reduction path and one that terminates
> with a value. Theorem 1 says that if two runs of a given lambda-LVar program reach configurations
> where no more reductions are possible (except by reflexive rules), then they have reached the same
> configuration. Hence Theorem 1 handles the case of deadlocks already: a lambda-LVar program can
> deadlock (e.g., with a blocked get), but it will do so deterministically.

Footnote 9:

> Lemmas 5, 6, and 7 are nearly identical to the corresponding lemmas in the proof of determinism
> for Featherweight CnC given by Budimlic et al. [7].

## Collector note

"Determinism" here = confluence of a nondeterministic reduction relation: the reduction order
(the schedule) is nondeterministic, the final configuration is unique. In Emrath & Padua terms
this is determinacy of the result, not a fixed execution.
