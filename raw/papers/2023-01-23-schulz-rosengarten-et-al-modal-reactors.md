# Modal Reactors

> Source: https://arxiv.org/abs/2301.09597
> Collected: 2026-12-06
> Published: 2023-01-23 (arXiv v1)

_Note: arXiv PDF converted with pdftotext. Verbatim excerpts only._

---

## Abstract


Abstract—Complex software systems often feature distinct
modes of operation, each designed to handle a particular scenario
that may require the system to respond in a certain way. Breaking
down system behavior into mutually exclusive modes and discrete
transitions between modes is a commonly used strategy to reduce
implementation complexity and promote code readability.
However, such capabilities often come in the form of selfcontained domain specific languages or language-specific frameworks. The work in this paper aims to bring the advantages of
modal models to mainstream programming languages, by following the polyglot coordination approach of Lingua Franca (LF), in
which verbatim target code (e. g., C, C++, Python, Typescript, or
Rust) is encapsulated in composable reactive components called
reactors. Reactors can form a dataflow network, are triggered by
timed as well as sporadic events, execute concurrently, and can
be distributed across nodes on a network.
With modal models in LF, we introduce a lean extension to
the concept of reactors that enables the coordination of reactive
tasks based on modes of operation. The implementation of modal
reactors outlined in this paper generalizes to any LF-supported
language with only modest modifications to the generic runtime
system.
Index Terms—coodination, polyglot, modal models, state machines, model-driven engineering, reactors, Lingua Franca

## Section VI.C (Modes and Causality) to VI.E (Formal Analysis of Modes)

Finally, some statechart dialects also distinguish deep and
shallow history transitions, which differ in whether its affect
is propagated downwards in hierarchy or not. Recalling our
transitions semantics from Sec. IV-B and in Alg. 1, it becomes
apparent that we currently feature a deep variant. We briefly
considered adding a shallow variant to modal reactors, but did
not consider the added complexity that this would have implied
as justified. Again, we would argue that if this behavior would
really be desired, it could still be realized at target language
level.
C. Modes and Causality
As explained, the availability of reset and continue transitions
offers a level of control over behavior w. r. t. time that is not
easily achievable using simple in-code workarounds. The same
holds for the possibility to express mutual exclusion structurally
with modes. This lifts certain modeling restrictions imposed
under the standard LF model of computation. For example,
in the absence of modes, an output port must not be fed by
multiple connections to reactors or a mix of reactions and
reactors, as this would be a potential source of nondeterminism.
Modes allow such configurations provided that each writer is
located in a separate mode to ensure mutual exclusivity between
the outputs (see Fig. 6a for an example).
The same reasoning applies to causality problems imposed
by feedback loops. The use of modes enables a more finegrained, less conservative dependency analysis. For example,
the program in Fig. 6b would be rejected in the absence of
modes due to the following causality loop: in1 – out1 – in2 – out2
– in1. Mutual exclusivity between the two modes eliminates the
causal cycle.

As presented here, modes are designed as core language
feature of LF. At the onset, we also considered to realize
modes based on mutations, which are already part of the
formal definition of reactors [21]. However, while this would be
possible to a certain degree, there are methodical considerations
that argue against this. First, mutations are supposed to remodel
the topology of a LF at runtime, while modes are built around
the idea of activity and inactivity and as such always statically
present. Second, the creation and destruction of reactors by
mutations at this point does not account for any previous state.
This makes the analogy that a transition is the destruction of the
old mode and the creation of the new one rather complicated
if a continue behavior is desired. As proposed here, continue
is simply the absence of a reset.
E. Formal Analysis of Modes
The integration of modes in the language offers new opportunities for verification and model checking, as more structural
information is statically present. However, a limitation of the
current design is the location of transition triggering inside
the reaction code. As other effects declared on reactions, a
transition effect to some target mode declared at LF level only
reflects the potential for such an effect. The actual invocation
depends on the execution of the reaction code. This in turn
depends on the presence of any of the triggers and their runtime
