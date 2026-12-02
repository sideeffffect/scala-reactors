# Actor model theory (Wikipedia), arrival orderings and Law of Discreteness

> Source: https://en.wikipedia.org/wiki/Actor_model_theory
> Collected: 2026-12-02
> Published: 2025-11-19

_Plain-text extract of the current revision (MediaWiki API, explaintext); Published = date of that revision. Verbatim; formulas and images lost in extraction. Only the listed line range is kept; later sections (references, see also, etc.) are omitted._



### Arrival orderings
The arrival ordering of an Actor x ( -x→ ) models the (total) ordering of events in which a message arrives at x.  Arrival ordering is determined by arbitration in processing messages (often making use of a digital circuit called an arbiter). The arrival events of an Actor are on its world line.  The arrival ordering means that the Actor model inherently has indeterminacy (see Indeterminacy in concurrent computation).

Because all of the events of the arrival ordering of an actor x happen on the world line of x, the arrival ordering of an actor is relativistically invariant. I.e., for all actors x and events e1.e2, if e1 -x→ e2, then the time of e1 precedes the time of e2 in the relativistic frames of reference of all observers.
Law of Finite Predecession in Arrival Orderings:  For all events e1 and Actors x  the set {e|e -x→ e1} is finite.


### Combined ordering
The combined ordering (denoted by →) is defined to be the transitive closure of the activation ordering and the arrival orderings of all Actors.

The combined ordering is relativistically invariant because it is the transitive closure of relativistically invariant orderings. I.e., for all events e1.e2, if e1→e2. then the time of e1 precedes the time of e2 in the relativistic frames of reference of all observers.
Law of Strict Causality for the Combined Ordering:  For no event does e→e.
The combined ordering is obviously transitive by definition.
In [Baker and Hewitt 197?], it was conjectured that the above laws might entail the following law:

Law of Finite Chains Between Events in the Combined Ordering:  There are no infinite chains (i.e., linearly ordered sets) of events between two events in the combined ordering →.


### Independence of the Law of Finite Chains Between Events in the Combined Ordering
However, [Clinger 1981] surprisingly proved that the Law of Finite Chains Between Events in the Combined Ordering is independent of the previous laws, i.e.,
Theorem.  The Law of Finite Chains Between Events in the Combined Ordering does not follow from the previously stated laws.
Proof.  It is sufficient to show that there is an Actor computation that satisfies the previously stated laws but violates the Law of Finite Chains Between Events in the Combined Ordering.

Consider a computation which begins when an actor Initial is sent a Start message causing it to take the following actions
Create a new actor Greeter1 which is sent the message SayHelloTo with the address of Greeter1
Send Initial the message Again with the address of Greeter1
Thereafter the behavior of Initial is as follows on receipt of an Again message with address Greeteri (which we will call the event Againi):
Create a new actor Greeteri+1 which is sent the message SayHelloTo with address Greeteri
Send Initial the message Again with the address of Greeteri+1
Obviously the computation of Initial sending itself Again messages never terminates.
The behavior of each Actor Greeteri is as follows:
When it receives a message SayHelloTo with address Greeteri-1 (which we will call the event SayHelloToi), it sends a Hello message to Greeteri-1
When it receives a Hello message (which we will call the event Helloi), it does nothing.
Now it is possible that Helloi -Greeteri→ SayHelloToi every time and therefore Helloi→SayHelloToi.
Also Againi -≈→ Againi+1 every time and therefore Againi → Againi+1.
Furthermore all of the laws stated before the Law of Strict Causality for the Combined Ordering are satisfied.
However, there may be an infinite number of events in the combined ordering between Again1 and SayHelloTo1 as follows:
Again1→...→Againi→...∞...→Helloi→SayHelloToi→...→Hello1→SayHelloTo1
However, we know from physics that infinite energy cannot be expended along a finite trajectory.  Therefore, since the Actor model is based on physics, the Law of Finite Chains Between Events in the Combined Ordering was taken as an axiom of the Actor model.


### Law of Discreteness
The Law of Finite Chains Between Events in the Combined Ordering is closely related to the following law:

Law of Discreteness:  For all events e1 and e2, the set {e|e1→e→e2} is finite.
In fact the previous two laws have been shown to be equivalent:

Theorem [Clinger 1981].  The Law of Discreteness is equivalent to the Law of Finite Chains Between Events in the Combined Ordering (without using the axiom of choice.)
The law of discreteness rules out Zeno machines and is related to results on Petri nets [Best et al. 1984, 1987].
The Law of Discreteness implies the property of unbounded nondeterminism.  The combined ordering is used by [Clinger 1981] in the construction of a denotational model of Actors (see denotational semantics).

