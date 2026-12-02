# Determinacy with Priorities up to Clocks (Liquori, Mendler, Stolze, arXiv 2026)

> Source: https://arxiv.org/abs/2604.06879
> Collected: 2026-12-02
> Published: 2026-04-08

_Luigi Liquori (Centre Inria de l'Université Côte d'Azur), Michael Mendler and Claude Stolze (University of Bamberg). arXiv:2604.06879, submitted 8 Apr 2026 (PLACES 2026 per search listing; not verified). Text extracted with `pdftotext`; arrows flattened. Secondary source for Milner's definitions in "Communication and Concurrency" (1989), Chapter 11; the book itself was not accessed. Note: here Milner's own word for the single-action uniqueness property is "determinate"/"determinacy" (Def. 1 below), which differs from the "(structurally) deterministic" naming in the companion paper 2403.04618._

## 1 Introduction

According to Milner [17], the notion of determinacy is tied up with predictability: "if we perform the
same experiment twice on a determinate system – starting each time in its initial state – then we expect
to get the same result, or behaviour, each time." In λ-calculus, determinacy refers to the uniqueness
of normal forms which is a result of the Church-Rosser Property. In concurrency, it corresponds to the
absence of race-conditions, which are the source of many bugs in concurrent programming. In this paper
we adopt the setting and notation of Milner's CCS, where we have action-labelled transitions P --α--> Q
(which is either the strong or weak transition), compatible with a suitable congruence ≅ that preserves
normal forms. Milner defines determinacy [17] (Def. 2 and Def. 3, Chap. 11.1) as the condition that any
given action can only lead to congruent continuations.

Definition 1. A process P is determinate (modulo ≅) if for all its derivatives Q and action α ∈ Lτ, if
Q --α--> Q1 and Q --α--> Q2 then Q1 ≅ Q2.

The problem with determinacy, defined in this way, is that it is not closed under parallel composition. The solution proposed by Milner [17] (Chap. 11.3), is to strengthen determinacy to the notion of
confluence which turns out to be closed for parallel composition under natural restrictions.

Definition 2. P is confluent (modulo ≅) if it is determinate and for every derivative Q of P with transitions
Q --α1--> Q1 and Q --α2--> Q2 such that α1 ≠ α2, there exist Q′1 ≅ Q′2 such that Q1 --α2--> Q′1 and Q2 --α1--> Q′2.

Definition 2 subsumes strong confluence [17] (Def. 4, Chap. 11.3) when the transitions are strong and ≅
is a bisimulation (∼), and weak confluence [17] (Def. 5, Chap. 11.3) for weak transitions and observation
equivalence (≈). [...]

[...] It may be the case that many practical examples of determinate systems can be understood as sort-separated compositions of confluent processes, for the right choice of coding scheme. [...] shared memory and yet have determinate reduction semantics, cannot be handled.

[Later, Section on observability:] With this in mind, we replace 'determinate' (Def. 1) by the following notion of 'observable'. [...]
