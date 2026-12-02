# The Theory and Practice of Concurrency: Deterministic Processes (Roscoe)

> Source: https://www.cs.ox.ac.uk/ucs/tpc2010.pdf
> Collected: 2026-12-02
> Published: 1997

Note: A. W. Roscoe, The Theory and Practice of Concurrency, Prentice Hall, 1997. The PDF is the
web version "produced December 2010 for the web site of Understanding Concurrent Systems". Page
numbers are those of that PDF. Notation: N = failures/divergences model, F = stable failures
model, T = traces model, ⊑FD = failures/divergences refinement. Some symbols (for example the
termination tick ✓ and the refinement sign) were lost in text extraction and are restored here
in square brackets where needed.

## 1.1.4 Further choice operators (pp. 23-24)

> The discussion above leaves out one important case that does not arise with guarded
> alternatives: the possibility that P and Q might have initial events in common so that there
> is no clear prescription as to which route is followed when one of these is chosen. We define it
> to be ambiguous: if we have written a program with an overlapping choice we should not mind
> which route is taken and the implementation may choose either. Thus, after the initial a, the
> process (a → a → STOP) □ (a → b → STOP) is free to offer a or b at its choice but is not
> obliged to offer both. It is thus a rather different process to a → ((a → STOP) □ (b → STOP))
> which is obliged to offer the choice of a and b. This is the first example we have met of a
> nondeterministic process: one which is allowed to make internal decisions which affect the way
> it looks to its environment.

> A deterministic process is one where the range of events offered to the environment depends
> only on things it has seen (i.e., the sequence of communications so far). In other words, it is
> formally nondeterministic when some internal decision can lead to uncertainty about what will
> be offered. The distinction between deterministic and nondeterministic behaviour is an
> important one, and we will later (Section 3.3) be able to specify it exactly.

## 3.3 A basic guide to failures and divergences (p. 100)

> It is only when we know the failures and divergences of a process that we can definitively
> tell whether it is deterministic or not. A process P is defined to be deterministic if, and only
> if, divergences(P) = {} and sˆ⟨a⟩ ∈ traces(P) ⇒ (s, {a}) ∉ failures(P). In other words, it
> cannot diverge, and never has the choice of both accepting and refusing any action. It turns out
> that the deterministic processes are exactly the maximal ones under ⊑FD – the processes that
> have no proper refinements. P ⊑FD Q means, rather precisely, that Q is more deterministic than
> P. Of the processes in Figure 3.3, only P1 is deterministic (as any process with a deterministic
> transition system is, though the reverse is not true).

(The extracted text shows "∈" for the failures condition because the "not" slash was lost; the
prose "never has the choice of both accepting and refusing" confirms ∉.)

## 9.1 Deterministic processes (pp. 225-228)

> The deterministic processes D, (as a subset of N) are important both for practical and
> theoretical reasons. The most obvious practical benefit from having a deterministic process is
> that it is, in some sense, testable because its behaviours, when used over and over again, do
> not vary unless it is given different external stimuli. We will see in Section 12.4 that the
> concept can be applied in characterizing such properties as information flow.
> The full expressive power of N is required to judge whether or not a process is deterministic.
> Practically no useful information can be obtained from the traces model T, and the stable
> failures model F is inadequate because it does not model divergence [...]. More generally, we
> can define a process to be F-deterministic if its representation in F satisfies the obvious
> condition:
> tˆ⟨a⟩ ∈ traces(P) ⇒ (t, {a}) ∉ failures(P)

> Lemma 1 Every member of D is maximal (under ⊑) in N.

> A deterministic process is completely characterized by its traces, because once we know
> initials(P/s) we know refusals(P/s).

> When we introduced CSP operators in earlier chapters we often said either that they could, or
> could not, introduce nondeterminism. This idea can now be given a precise meaning: an operator
> can introduce nondeterminism just when it can produce nondeterministic results when applied to
> member(s) of D. In each case the result corresponds to the intuition we developed earlier:
> prefixing (a → ·) and prefix choice (?x : A → ·) both preserve determinism, as do 1–1 renaming,
> alphabetized parallel (P X||Y Q) and sequential composition (P ; Q). [...] The rest of the
> standard operators can introduce nondeterminism:
> • (a → STOP) □ (a → a → STOP) is nondeterministic because the initials of the two
> deterministic arguments are not disjoint. [...]
> • The nondeterministic choice operator ⊓ obviously introduces nondeterminism!
> • A non-injective renaming can introduce nondeterminism when it identifies two visible actions
> from some state [...]
> • A parallel operator that, for any event a, allows either argument to perform a independently
> of the other, can introduce nondeterminism because when we see a we cannot be sure which side
> it came from. Thus, for example, (a → STOP) ||| (a → b → STOP) is nondeterministic because,
> after the trace ⟨a⟩, the event b may be either accepted or refused.
> • Hiding introduces nondeterminism because it turns visible choices into internal actions, and
> can thus, amongst other things, emulate the behaviour of ⊓ [...]

> Lemma 4 If μ p.F(p) is a constructive recursion such that, whenever Q is deterministic then so
> is F(Q), then the unique fixed point of F is also deterministic.

> What this basically shows is that guarded recursion does not introduce nondeterminism.

## 9.1, checking determinism (pp. 230-231)

> The algorithm above sometimes leaves a great many choices open about how to resolve a process's
> nondeterminism, meaning that from a given system (V, →, P0) it might choose many different
> subsystems, perhaps with large differences in size and shape. This is illustrated in Figure
> 9.2, where two different selections (B and C) are made from a process (A) that is, in fact,
> deterministic. Thus the existence of these choices does not indicate that the original process
> P was nondeterministic.

> Thus P is deterministic if, and only if, P' ⊑FD P, something we can decide with a refinement
> checker like FDR. Indeed, this is the method FDR uses to decide whether a process is
> deterministic.
