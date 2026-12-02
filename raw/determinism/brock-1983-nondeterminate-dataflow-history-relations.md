# A Formal Model of Non-determinate Dataflow Computation (Brock, MIT thesis, LCS TR-309)

> Source: https://ftp.mirrorservice.org/sites/www.bitsavers.org/pdf/mit/lcs/tr/MIT-LCS-TR-0309.pdf (DSpace: https://dspace.mit.edu/handle/1721.1/149585)
> Collected: 2026-12-02
> Published: 1983-08

Note: Jarvis Dean Brock, PhD thesis, MIT, August 1983, supervisor Jack B. Dennis. Chapter 3
expands Brock & Ackerman, "Scenarios: A model of non-determinate computation", in Formalization
of Programming Concepts, LNCS 107, Springer, 1981, pp. 252-259
(https://doi.org/10.1007/3-540-10699-5_102). The 1981 paper itself was not accessible. The
bitsavers scan contains only a subset of the thesis pages (24 pages), so some text is missing
between excerpts. Page numbers are the thesis page numbers.

## Table of contents (Chapter 3)

> 3. Scenarios: A Model of Non-determinate Computation ... 19
> 3.1 Fixed Point Semantics for Determinate Networks ... 21
> 3.2 Fixed Point Semantics for Non-determinate Computation ... 24
> 3.3 The Incompleteness of History Relations ... 33
> 3.4 Scenarios: An Informal Introduction ... 41

## 3.1 Fixed Point Semantics for Determinate Networks (p. 22; the page before is missing)

> [...] and put operators is determinate, and consequently any network of such processes is also
> determinate. Kahn [22] used the fixed point methods of Scott [39, 41, 42] to define semantically
> the results of executing the networks generated with his programming language.
> Any determinate process (operator, network, or even graph) P may be modeled by its history
> function F[[P]]. When X is the tuple of histories presented on the input ports of P, F[[P]](X)
> will be the tuple of histories produced at the output ports of P.

## 3.3 The Incompleteness of History Relations (pp. 34-39, partial)

(The first part of p. 34 is missing. It presents Keller's merge example, Figure 3.1.)

> [...] of course, accept Keller's ultimate conclusion; however, we believe that his
> anomaly demonstrates at most that history relation interconnection rules which ignore causality
> fail. It does not show that the necessary causality relations cannot be inferred from history
> relations by, for example, requiring that later output of a merge does not "rewrite" earlier
> output. Keller shows there are no easy interconnection rules for networks characterized by
> history relations. We show there are no interconnection rules.

(The sentence starts on the missing previous page. In the scan, "F[[P]]" above is a script F
with semantic brackets; the OCR is garbled, so the notation is approximate.)

> Let S1 and S2 be the graphs shown in Figure 3.2. Syntactically, S1 and S2 may be written:
> Sk(X, Y) = Pk(merge(D(X), D(Y)))
> D, P1, and P2 are all determinate processes which produce at most two output values. Process D
> produces two copies of its first input value.

> Both P1 and P2 allow their first two input values to pass through themselves as their first
> two output values. However, P1 will produce its first output as soon as it receives its first
> input, while P2 will not produce any output until it has received two input values.

History functions given in the thesis (Λ = empty history; x, y single values; Z any sequence):

> D(Λ) = Λ ; D(x Z) = x x
> P1(Λ) = Λ ; P1(x) = x ; P1(x y Z) = x y
> P2(Λ) = Λ ; P2(x) = Λ ; P2(x y Z) = x y

> Despite the difference between P1 and P2, networks S1 and S2 have the same history relation
> representation. Neither network produces any output unless it receives some input.

(Network Tk feeds the output of Sk, through a "times5" operator, back to the rightmost input of
Sk.)

> If history relations are an adequately detailed model of non-determinate dataflow computation,
> then networks T1 and T2 should have the same history relation as all their corresponding
> components do. However, this is not the case, as can be seen by simulating the execution of
> these two networks on the input history consisting of the single input one.

## End of 3.4 (pp. 47-48)

> The scenario composition rule correctly reflects the fact that 1 1 is the only response of T2
> to the input history 1.
> In the beginning of this chapter, we mentioned faithfulness, abstraction, and simplicity as
> three goals of a semantic theory. With scenarios, faithfulness to the underlying operational
> model results from the manner in which the scenario causality relation reflects the causality
> implied by the firing sequences of the operational model. In Chapter 5 we shall make a more
> formal assertion of this claim. We have shown that no semantic theory for non-determinate
> dataflow computation can be as abstract as history relations, the pure input/output behavioral
> specification for this class of computation. However, scenarios are not so far from this
> unattainable goal. They are just history relations augmented with a notion of causality. The
> most striking advantage of the scenario model when compared to other proposed models of
> non-determinate dataflow computation must be the simplicity of its composition rule. Scenario
> composition does not require the solution of complicated fixed point equations over
> complicated mathematical domains. Scenarios can be composed with no more complicated
> mathematical machinery than the knowledge of partial orders.
