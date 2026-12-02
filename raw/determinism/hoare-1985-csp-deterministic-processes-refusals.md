# Communicating Sequential Processes: Deterministic Processes and Refusals (Hoare)

> Source: http://www.usingcsp.com/cspbook.pdf (retrieved via https://web.archive.org/web/2020/http://www.usingcsp.com/cspbook.pdf)
> Collected: 2026-12-02
> Published: 1985

Note: electronic edition dated May 18, 2015, "© C. A. R. Hoare, 1985–2004", of the book first
published in 1985 by Prentice Hall International. Page numbers are those of the electronic
edition.

## 2.8 Mathematical theory of deterministic processes (pp. 73-74)

> D0 A deterministic process is a pair
> (A, S)
> where A is any set of symbols and S is any subset of A* which satisfies the two conditions
> C0 ⟨⟩ ∈ S
> C1 ∀ s, t • s⌢t ∈ S ⇒ s ∈ S

(In Chapter 2 a deterministic process is identified with its alphabet and its set of traces.)

## 3.1 Introduction to Chapter 3 "Nondeterminism" (p. 81)

> The choice operator (x : B → P(x)) is used to define a process which exhibits a range of
> possible behaviours; and the concurrency operator || permits some other process to make a
> selection between the alternatives offered in the set B. For example, the change-giving
> machine CH5C (1.1.3 X2) offers its customer the choice of taking his change as three small
> coins and one large, or two large coins and one small.
> Such processes are called deterministic, because whenever there is more than one event
> possible, the choice between them is determined externally by the environment of the process.
> It is determined either in the sense that the environment can actually make the choice, or in
> the weaker sense that the environment can observe which choice has been made at the very
> moment of the choice.
> Sometimes a process has a range of possible behaviours, but the environment of the process does
> not have any ability to influence of even observe the selection between the alternatives. For
> example, a different change-giving machine may give change in either of the combinations
> described above; but the choice between them cannot be controlled or even predicted by its
> user. The choice is made, as it were internally, by the machine itself, in an arbitrary or
> nondeterministic fashion. The environment cannot control the choice of even observe it; it
> cannot find out exactly when the choice was made, although it may later infer which choice was
> made from the subsequent behaviour of the process.
> There is nothing mysterious about this kind of nondeterminism: it arises from a deliberate
> decision to ignore the factor which influence the selection. For example, the combination of
> change given by the machine may depend on the way in which the machine has been loaded with
> large and small coins; but we have excluded these events from the alphabet. Thus nondeterminism
> is useful for maintaining a high level of abstraction in descriptions of the behaviour of
> physical systems and machines.

(Typos "influence of even observe" and "control the choice of even observe" are in the source.)

## 3.4 Refusals (pp. 88-89)

> [...] environment, we say that X is a refusal of P. The set of all such refusals of P is denoted
> refusals(P)
> Note that the refusals of a process constitute a family of sets of symbols. This is an
> unfortunate complexity, but it does seem to be unavoidable in a proper treatment of
> nondeterminism. Instead of refusals, it might seem more natural to use the sets of symbols which
> a process may be ready to accept; however the refusals are slightly simpler because they obey
> laws L9 and L10 of Section 3.4.1 (below), whereas the corresponding laws for ready sets would
> be more complicated.
> The introduction of the concept of a refusal permits a clear formal distinction to be made
> between deterministic and nondeterministic processes. A process is said to be deterministic if
> it can never refuse any event in which it can engage. In other words, a set is a refusal of a
> deterministic process only if that set contains no event in which that process can initially
> engage; or more formally
> P is deterministic ⇒ (X ∈ refusals(P) ≡ (X ∩ P⁰ = {}))
> where P⁰ = { x | ⟨x⟩ ∈ traces(P) }.
> This condition applies not only on the initial step of P but also after any possible sequence
> of actions of P. Thus we can define
> P is deterministic ≡
> ∀ s : traces(P) • (X ∈ refusals(P / s) ≡ (X ∩ (P / s)⁰ = {}))
> A nondeterministic process is one that does not enjoy this property, i.e., there is at some
> time some event in which it can engage; but also (as a result of some internal nondeterministic
> choice) it may refuse to engage in that event, even though the environment is ready for it.
