# Properties of a Model for Parallel Computations: Determinacy, Termination, Queueing (Karp & Miller)

> Source: https://doi.org/10.1137/0114108 (abstract text from Crossref: https://api.crossref.org/works/10.1137/0114108)
> Collected: 2026-12-02
> Published: 1966-11

Secondary source: the full paper (SIAM J. Appl. Math. 14(6):1390-1411) was not accessible
(SIAM, JSTOR and ScienceDirect are behind Cloudflare/paywall; the cs.iupui.edu copy is gone).
Only the publisher abstract is primary text here. The second section quotes a 1973 MIT report
that restates the Karp-Miller determinacy result for the 1969 "parallel program schemata"
model.

## Publisher abstract (verbatim, as deposited at Crossref; OCR typos kept)

> This paper gives a graph-theoretic model for the description and analysis of parallel
> computations. Within the model, computation steps correspond to nodes of a graph, and
> dependency between computation steps is represented by branches with which queues of data are
> associated. First, it is shown that each such computation graph G represents a unique
> computation, determined independently of operation times. Next, methods of determining whether
> such a computation terminates and of finding the number of performances of each computation
> step are developed. The maximal strongly connected subgraphs of G and the loops within these
> subgraphs play aooutnal [sic; probably "a central"] role in this analysis. For example, use is
> made of the result that either every computation step within a strongly connected snbgroph
> [sic: "subgraph"] of G is performed an infinite number of times, or none is. Finally, necessary
> and sufficient conditions for the lengths of data queues to remain bounded are derived.

Key phrase for "determinate vs deterministic": a computation graph "represents a unique
computation, determined independently of operation times". The execution order of nodes is free
(timing-dependent); the result is unique.

## Secondary: Linderman 1973, MIT Project MAC TR-111, on the Karp-Miller (1969) schema theorem

Source: John P. Linderman, "Productivity in Parallel Computation Schemata", MAC TR-111, December
1973. https://ftp.mirrorservice.org/sites/www.bitsavers.org/pdf/mit/lcs/tr/MIT-LCS-TR-0111.pdf

Report documentation page (abstract):

> Our major results are analogous to a theorem of Karp and Miller. Their theorem defines a class
> of schemata for which conflict-freeness is necessary and sufficient for determinacy. We use a
> weaker notion of determinacy which depends only upon the final contents of a subset of the
> memory locations.

Section 6.7.1, "Determinacy and Equivalence of Schemata - formal Definition" (Linderman's own
definition, in the Karp-Miller tradition):

> A schema S is determinate if, for all interpretations I, all I-computations are equivalent
> sequences. Alternatively, schema S is determinate if, for all control sequences x1 and x2 such
> that x1 is consistent with x2, x1 and x2 are equivalent sequences. That the two definitions are
> equivalent follows from the fact that x1 and x2 are consistent if and only if there is an
> interpretation I such that both are I-computations.

Conclusion (p. 129-130):

> A schema is determinate if all the computations which might be observed for a given
> interpretation are equivalent. Although we noted that determinacy is not generally decidable,
> we showed that persistent, commutative schemata with the prefix property are determinate if
> they are conflict-free.

Bibliographic context for the 1969 paper: R. M. Karp and R. E. Miller, "Parallel program
schemata", J. Computer and System Sciences 3(2):147-195, May 1969,
doi:10.1016/S0022-0000(69)80011-5 (not accessed).
