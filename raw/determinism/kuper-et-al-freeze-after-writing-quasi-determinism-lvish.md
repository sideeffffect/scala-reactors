# Freeze After Writing: Quasi-Deterministic Parallel Programming with LVars (Kuper, Turon, Krishnaswami, Newton, POPL 2014)

> Source: https://www.cl.cam.ac.uk/~nk480/lvish-popl.pdf
> Collected: 2026-12-02
> Published: 2014-01

Lindsey Kuper (Indiana), Aaron Turon (MPI-SWS), Neelakantan R. Krishnaswami (Birmingham), Ryan R.
Newton (Indiana). POPL '14, January 22-24, 2014, San Diego. DOI 10.1145/2535838.2535842.
Long version: Indiana TR710, https://www.cs.indiana.edu/pub/techreports/TR710.pdf (not read).

## Abstract

> Deterministic-by-construction parallel programming models offer the advantages of parallel
> speedup while avoiding the nondeterministic, hard-to-reproduce bugs that plague fully concurrent
> code. A principled approach to deterministic-by-construction parallel programming with shared
> state is offered by LVars: shared memory locations whose semantics are defined in terms of an
> application-specific lattice. Writes to an LVar take the least upper bound of the old and new
> values with respect to the lattice, while reads from an LVar can observe only that its contents
> have crossed a specified threshold in the lattice. Although it guarantees determinism, this
> interface is quite limited.
> We extend LVars in two ways. First, we add the ability to "freeze" and then read the contents of
> an LVar directly. Second, we add the ability to attach event handlers to an LVar, triggering a
> callback when the LVar's value changes. Together, handlers and freezing enable an expressive and
> useful style of parallel programming. We prove that in a language where communication takes place
> through these extended LVars, programs are at worst quasi-deterministic: on every run, they either
> produce the same answer or raise an error. [...]

Keywords: "Deterministic parallelism; lattices; quasi-determinism".

## 1. Introduction (excerpts)

> Flexible parallelism requires tasks to be scheduled dynamically, in response to the vagaries of an
> execution. But if the resulting schedule nondeterminism is observable within a program, it
> becomes much more difficult for programmers to discover and correct bugs by testing, let alone to
> reason about their code in the first place.

> While much work has focused on identifying methods of deterministic parallel programming [5, 7,
> 18, 21, 22, 32], guaranteed determinism in real parallel programs remains a lofty and rarely
> achieved goal. It places stringent constraints on the programming model: concurrent tasks must
> communicate in restricted ways that prevent them from observing the effects of scheduling, a
> restriction that must be enforced at the language or runtime level.

> The simplest strategy is to allow no communication, forcing concurrent tasks to produce values
> independently. [...] A variety of deterministic-by-construction models allow limited communication
> along these lines, but they tend to be narrow in scope and permit communication through only a
> single data structure: for instance, FIFO queues in Kahn process networks [18] and StreamIt [16],
> or shared write-only tables in Intel Concurrent Collections [7].

> Big-tent deterministic parallelism. Our goal is to create a broader, general-purpose
> deterministic-by-construction programming environment [...] Our starting point is the idea of
> monotonic data structures, in which (1) information can only be added, never removed, and (2) the
> order in which information is added is not observable.

> [...] Writes to an LVar must correspond to a join (least upper bound) in the lattice, which means
> that they monotonically increase the information in the LVar, and that they commute with one
> another. But commuting writes are not enough to guarantee determinism: if a read can observe
> whether or not a concurrent write has happened, then it can observe differences in scheduling. So
> in the LVars model, the answer to the question "has a write occurred?" (i.e., is the LVar above a
> certain lattice value?) is always yes; the reading thread will block until the LVar's contents
> reach a desired threshold. In a monotonic data structure, the absence of information is transient
> -- another thread could add that information at any time -- but the presence of information is
> forever.

> Quasi-determinism. Unfortunately, freezing does not commute with writes that change an LVar. If a
> freeze is interleaved before such a write, the write will raise an exception; if it is interleaved
> afterwards, the program will proceed normally. It would appear that the price of negative
> information is the loss of determinism!
> Fortunately, the loss is not total. Although LVar programs with freezing are not guaranteed to be
> deterministic, they do satisfy a related property that we call quasi-determinism: all executions
> that produce a final value produce the same final value. To put it another way, a
> quasi-deterministic program can be trusted to never change its answer due to nondeterminism; at
> worst, it might raise an exception on some runs. In our proposed model, this exception can in
> principle pinpoint the exact pair of freeze and write operations that are racing, greatly easing
> debugging.

> [...] The identification of quasi-deterministic programs as a useful intermediate class is a
> contribution of this paper. That said, in many cases our freezing construct is only used as the
> very final step of a computation: after a global barrier, freezing is used to extract an answer.
> In this common case, we can guarantee determinism, since no writes can subsequently occur.

## 4.4 Semantics of new, put, and get (excerpt)

> Is the get operation deterministic? Consider two lattice elements p1 and p2 that have no ordering
> and have Top as their lub, and suppose that puts of p1 and p2 and a get with {p1, p2} as its
> threshold set all race for access to an LVar lv. Eventually, the program is guaranteed to fault,
> because p1 lub p2 = Top, but in the meantime, get lv {p1, p2} could return either p1 or p2.
> Therefore, get can behave nondeterministically -- but this behavior is not observable in the
> final answer of the program, which is guaranteed to subsequently fault.

> [...] in LVish, the order of evaluation is nondeterministic (that is, a given expression can
> generally reduce in various ways) [...] The nondeterminism in choice of evaluation context
> reflects the nondeterminism of scheduling between concurrent threads [...]

## 5. Quasi-Determinism for LVish

> Our proof of quasi-determinism for LVish formalizes the claim we make in Section 1: that, for a
> given program, although some executions may raise exceptions, all executions that produce a final
> result will produce the same final result.

> Theorem 1 (Quasi-Determinism). If sigma -->* sigma' and sigma -->* sigma'', and neither sigma'
> nor sigma'' can take a step, then either:
> 1. sigma' = sigma'' up to a permutation on locations pi, or
> 2. sigma' = error or sigma'' = error.

> Theorem 1 follows from a series of quasi-confluence lemmas. The most important of these, Strong
> Local Quasi-Confluence (Lemma 2), says that if a configuration steps to two different
> configurations, then either there exists a single third configuration to which they both step (in
> at most one step), or one of them steps to error.

## 6. Implementation (excerpt)

> Implementing LVish as a Haskell library makes it possible to provide compile-time guarantees about
> determinism and quasi-determinism, because programs written using our library run in our Par
> monad and can therefore only perform LVish-sanctioned side effects. We take advantage of this fact
> by indexing Par computations with a phantom type that indicates their determinism level [...]
