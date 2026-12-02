# Actor Model of Computation: Scalable Robust Information Systems (Carl Hewitt), indeterminacy sections

> Source: https://arxiv.org/abs/1008.1459
> Collected: 2026-12-02
> Published: 2015-01-21

_arXiv:1008.1459, first submitted 9 Aug 2010; the fetched PDF is the latest version, v38 (21 Jan 2015). Text extracted with `pdftotext`; footnote markers kept as in extraction. Hewitt's terminology: "indeterminacy" is physical (arbitration of message arrival order); "nondeterminism" (as in nondeterministic automata) is a special case. Clinger's 1981 thesis (MIT AI-TR-633) was not accessed; Clinger is quoted in `2026-10-14-wikipedia-unbounded-nondeterminism.md`._

## Indeterminacy and Quasi-commutativity

The Actor Model supports indeterminacy because the reception order of
messages can affect future behavior.

Operations are said to be quasi-commutative to the extent that it doesn't matter
in which order they occur. To the extent possible, quasi-commutativity is used
to reduce indeterminacy.

## (Actor locality and arbiters, excerpts)

In contrast to previous global state model, computation in the Actor Model is
conceived as distributed in space where computational devices called Actors
communicate asynchronously using addresses of Actors and the entire
computation is not in any well-defined state. The local state of a serialized
Actor is defined when it receives a message and at other times may be
indeterminate.

[...]

In concrete terms for Actor systems, typically we cannot observe the details by
which the order in which an Actor processes messages has been determined.
Attempting to do so affects the results. Instead of observing the internals of
arbitration processes of Actor computations, we await outcomes.
Indeterminacy in arbiters produces indeterminacy in Actors.

[Figure: Arbiter Concurrency Primitive]

After the above circuit is started, it can remain in a meta-stable state for an
unbounded period of time before it finally asserts either Output1 or Output2. So
there is an inconsistency between the nondeterministic state model of
computation and the circuit model of arbiters.

The internal processes of arbiters are not public processes. Attempting to
observe them affects their outcomes. Instead of observing the internals of
arbitration processes, we necessarily await outcomes. Indeterminacy in arbiters
produces indeterminacy in Actors. The reason that we await outcomes is that
we have no realistic alternative.

## Indeterminacy in Concurrent Computation

The first models of computation (e.g. Turing machines, Post productions, the
lambda calculus, etc.) were based on mathematics and made use of a global
state to represent a computational step (later generalized in [McCarthy and
Hayes 1969] and [Dijkstra 1976]). Each computational step was from one
global state of the computation to the next global state. The global state
approach was continued in automata theory for finite state machines and push
down stack machines, including their nondeterministic versions. Such
nondeterministic automata have the property of bounded nondeterminism; that
is, if a machine always halts when started in its initial state, then there is a
bound on the number of states in which it halts.

Gordon Plotkin [1976] gave an informal proof as follows:

Now the set of initial segments of execution sequences of a given
nondeterministic program P, starting from a given state, will form a tree. The
branching points will correspond to the choice points in the program. Since
there are always only finitely many alternatives at each choice point, the
branching factor of the tree is always finite. That is, the tree is finitary. Now
König's lemma says that if every branch of a finitary tree is finite, then so is
the tree itself. In the present case this means that if every execution sequence
of P terminates, then there are only finitely many execution sequences. So if
an output set of P is infinite, it must contain a nonterminating computation.

[...]

By the semantics of the Actor Model of computation [Clinger 1981] [Hewitt
2006], sending Unbounded a start message will result in return an integer of
unbounded size.

Theorem. There are nondeterministic computable functions on integers that
cannot be implemented by a nondeterministic Turing machine.

Proof. The above Actor system implements a nondeterministic function that
cannot be implemented by a nondeterministic Turing machine.

[...]

Nondeterminism is a special case of Indeterminism.

Consider the following Nondeterministic Turing Machine that starts at Step 1:
Step 1 : Either print 1 on the next square of tape or execute Step 3.
Step 2 : Execute Step 1.
Step 3 : Halt.

According to the definition of Nondeterministic Turing Machines, the above
machine might never halt.

Note that the computations performed by the above machine are structurally
different than the computations performed by the above Actor counter in the
following way:
1. The decision making of the above Nondeterministic Turing Machine
is internal (having an essentially psychological basis).
2. The decision making of the above Actor Counter exhibits physical
indeterminacy.

Edsger Dijkstra further developed the nondeterministic global state approach,
which gave rise to a controversy concerning unbounded nondeterminism.
Unbounded nondeterminism is a property of concurrency by which the amount
of delay in servicing a request can become unbounded as a result of arbitration
of contention for shared resources while providing a guarantee that the request
will be serviced. The Actor Model provides the guarantee of service. In
Dijkstra's model, although there could be an unbounded amount of time
between the execution of sequential instructions on a computer, a (parallel)
program that started out in a well-defined state could terminate in only a
bounded number of states [Dijkstra 1976]. He believed that it was impossible
to implement unbounded nondeterminism.
