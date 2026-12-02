# Dynamic Determinacy Race Detection for Task-Parallel Programs with Promises (Jin, Yu, Cogumbreiro, Shirako, Sarkar, ECOOP 2023)

> Source: https://drops.dagstuhl.de/storage/00lipics/lipics-vol263-ecoop2023/LIPIcs.ECOOP.2023.13/LIPIcs.ECOOP.2023.13.pdf
> Collected: 2026-12-02
> Published: 2023-07

Feiyang Jin, Lechen Yu, Jun Shirako, Vivek Sarkar (Georgia Tech), Tiago Cogumbreiro (UMass Boston).
ECOOP 2023, LIPIcs vol. 263, paper 13. DOI 10.4230/LIPIcs.ECOOP.2023.13. (Sarkar / Habanero group.)

## Abstract (excerpt)

> This paper makes multiple contributions. First, we introduce a featherweight programming language
> that captures the semantics of task-parallel programs with promises and provides a basis for
> formally defining determinacy using our semantics. This definition subsumes functional determinacy
> (same output for same input) and structural determinacy (same computation graph for same input).
> The main theoretical result shows that the absence of data races is sufficient to guarantee
> determinacy with both properties. We are unaware of any prior work that established this result
> for task-parallel programs with promises.

## 1 Introduction (excerpts)

> As with any source of parallelism, accesses to shared memory locations must be correctly ordered
> to avoid determinacy races [15], defined as race conditions causing non-determinism. A determinacy
> race often results from a data race [26, 31], which occurs when two concurrent memory accesses
> operate on the same memory location and at least one of them is a write. A key result in our paper
> is that the absence of data races is sufficient to guarantee determinacy for task-parallel
> programs with promises; in contrast, this property does not hold for programs that use mutual
> exclusion constructs such as locks or transactions.

([15] = Feng & Leiserson, SP-Bags / Nondeterminator.)

> However, prior work related to dynamic determinacy race detection has some major limitations:
> 1. None of these race detectors support promises.
> 2. No formal definition of "determinacy" is provided. For example, in the SP-Bags paper [15], the
> authors state "[determinacy race]... may cause the program to behave nondeterministically. That
> is, different runs of the same program may produce different behaviors". However, no formal
> definition was provided for what is meant by "different behaviors."
> 3. It has been observed in some past work (e.g., [7, 31, 35]) that for certain classes of
> task-parallel programs, data-race freedom leads to determinacy but no formal proof was given for
> this observation.

> In this paper, we introduce a featherweight programming language that captures the semantics of
> Task-Parallel Programs with Promises (TP3) and use it as a basis for formally defining
> determinacy, along with a proof that data-race freedom implies both structural and functional
> determinacy for TP3.

## 3 Proof of Determinism

> In this section, we show that determinacy-race freedom implies determinism for programs in our
> featherweight language. Our proof structure is adapted from prior work on Concurrent Collection
> (CnC) [6, Theorem 1]. [...] Our proof utilizes the property of determinacy-race freedom to show
> that the shared memory and the computation graph will be determinate for a given input (the
> initial program state root(P)).

> Definition 4 (Determinacy Race and Determinacy-Race Freedom). A determinacy race is a triple
> (r, t1, t2); it happens on a shared variable r if and only if two task nodes t1 and t2 access r,
> at least one of them conducts a write, and t1 || t2. A computation graph G is determinacy-race-free
> if and only if for any task nodes t1, t2 in G, there is no determinacy race (r, t1, t2) for any
> shared variable r. A program P is determinacy-race-free if for any G and M such that
> P ->* (M, G), G is determinacy-race-free.

> Lemma 7 (Strong Local Confluence). [...] This property essentially implies that from the same
> program state sigma, if there exists more than one choice to proceed, those different choices
> will eventually proceed to the same state sigma_c. The proof also reveals why determinacy-race
> freedom is necessary for this property.

> With Lemma 10, we are ready to present our main theorem. Notice that we do not assume deadlock
> freedom for the program P. [...] However, our main theorem reveals that even if deadlock(s) exists
> in a determinacy-race-free program P, any execution of P will still reach the same final state
> (same shared memory, same computation graph).

> Theorem 11 (Determinism). Let P be determinacy-race-free. If P => sigma and P => sigma', then
> sigma = sigma'.

## Related work (excerpts)

> More recently, task-based parallel programming models have gained popularity for developing
> parallel programs intended to be determinate, i.e., these programs are always expected to compute
> the same results when given the same inputs.

> The concept of determinacy was introduced by Karp and Miller in the late 1960s [23]. More recently,
> Dennis et al. reviewed this past work and introduced the concepts of structural and functional
> determinism [13]. Related work on the Habanero-Java programming model [7] classified task-parallel
> programs into seven categories where each category satisfies or does not satisfy certain
> properties, such as data race freedom, deadlock-freedom or determinism. The paper observed that
> for some parallel constructs, data race freedom implies determinacy but no proof was given for that
> claim. Concurrent Collection (CnC) is a dataflow-based coordination language, which was proved to
> be determinate [6].

## Collector note

Uses "determinacy" and "determinism" nearly interchangeably (Theorem is titled "Determinism";
definitions say "determinacy"). Attributes "structural vs functional determinism" to Dennis et
al. [13]. Bibliography entries as printed: "Jack B Dennis, Guang R Gao, and Vivek Sarkar.
Determinacy and repeatability of parallel program schemata. In 2012 Data-Flow Execution Models for
Extreme Scale Computing, pages 1-9. IEEE, 2012." and "Richard M. Karp and Raymond E. Miller.
Parallel program schemata. Journal of Computer and System Sciences, 3(2):147-195, 1969."
