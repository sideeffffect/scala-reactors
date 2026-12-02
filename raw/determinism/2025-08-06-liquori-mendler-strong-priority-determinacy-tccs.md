# Strong Priority and Determinacy in Timed CCS (Liquori & Mendler, arXiv v4)

> Source: https://arxiv.org/abs/2403.04618v4
> Collected: 2026-12-02
> Published: 2025-08-06

_Luigi Liquori (Inria) and Michael Mendler (University of Bamberg), arXiv:2403.04618v4 [cs.PL], 6 Aug 2025. Text extracted with `pdftotext`; transition arrows are flattened (Q --α--> Q'). Used here as a secondary source for Milner's (1989) process-algebra notions of determinacy vs determinism, quoted from "Communication and Concurrency", Chapter 11. The Milner book itself was not accessed._

## Introduction — Determinacy in Process Algebra

In CCS, the interaction of concurrent processes P | Q arises from the rendezvous synchronisation
of an action α of P and an associated co-action ᾱ from Q, generating a silent action τ, also
called a reduction. A process is in normal form if cannot reduce any more and determinate
if it reduces to at most one normal form, up to some notion of structural congruence. As a
simplified example for the scenarios that we are interested in, consider a triple of concurrent
processes R | S | W, where S = r.S + w.r.0 acts as a shared resource, such as a (write-once)
store, while R = r̄.0, W = w̄.0 are read and write processes, respectively, sharing S with
each other. [...]

Obviously, R | S | W is not determinate. It reduces to two distinct normal forms 0 | r.0 | 0 and
0 | 0 | 0. The final store r.0 on the left permits one more read, while 0 on the right does not.
According to Milner [27], the notion of determinacy is tied up with predictability:
"if we perform the same experiment twice on a determinate system, starting each time
in its initial state, then we expect to get the same result, or behaviour, each time."
A sufficient condition for determinacy is determinism. A process P is (structurally) deterministic
if for all its derivatives Q and action α ∈ Act, if Q --α--> Q1 and Q --α--> Q2 then Q1 ≡ Q2,
where ≡ is a suitable structural congruence. However, determinism is too strong. For
instance, the store P = R1 | S | R2 with two readers Ri = r̄.Ri′ (i=1, 2) is determinate but
not deterministic, when the Ri may reach structurally distinct states after reading, say,
P --τ--> R1′ | S | R2 and P --τ--> R1 | S | R2′ where R1′ | S | R2 ≢ R1 | S | R2′. Moreover, determinism
is not closed under parallel composition. In the above example, all process R1, R2, S are
deterministic, but their composition P is not. An insightful solution, proposed by Milner
(Chap. 11 of [27]), is to replace determinism by the notion of confluence which still implies
determinacy but turns out to be closed under parallel composition, under natural restrictions.

Definition 1. P is (structurally) confluent¹ if for every derivative Q of P and reductions
Q --α1--> Q1 and Q --α2--> Q2 with α1 ≠ α2 or Q1 ≢ Q2, there exist Q1′ ≡ Q2′ such that Q1 --α2--> Q1′
and Q2 --α1--> Q2′.

Footnote 1: A variation of Milner's "strong confluence" that includes τ-actions and uses ≡ not bisimulation ∼.

Milner shows that confluence is preserved by "confluent composition" P |L Q = (P | Q) \ L,
combining the parallel and restriction operators, subject to the condition that [sort-separation condition; formula garbled in extraction]. This is a form
of sort separation, ensuring that every action α has at most one synchronisation partner
ᾱ either inside or outside of (P | Q) \ L. Many practical examples of determinate systems
can be understood as sort-separated compositions of confluent processes. However, this
still covers only a rather limited class of applications. Memory processes such as S above
are intrinsically not confluent, and even if they were, confluent composition forbids direct
multi-cast communication, because labels such as r in S could not be shared by two readers
R1, R2 due to sort-separation. This means that concurrent programming languages that
support shared memory and yet have determinate reduction semantics, cannot be handled.

Reference [27]: Robin Milner, Communication and Concurrency (Prentice Hall, 1989).
