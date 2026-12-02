# Deterministic Concurrency (Edward A. Lee, book draft v0.09): Definition 1.1 and Section 1.2.4 "Observers" (determinate vs. deterministic)

> Source: https://ptolemy.berkeley.edu/~eal/books/DC/DeterministicConcurrency_Digital_09.pdf
> Collected: 2026-12-02
> Published: 2026-10-02

_Same PDF as `raw/determinism/2026-10-02-lee-deterministic-concurrency-book-excerpts.md`, which holds Sections 1.1, 7.3 and 7.4. This file holds only the new parts: Definition 1.1 (Section 1.2) and Section 1.2.4 with its footnotes. The book index has the entry "determinate vs. deterministic, 19". Section 1.2.4 is a revised version of Section 3.5 of Lee, "Determinism", ACM TECS 20(5), 2021 (`raw/papers/2021-05-01-lee-determinism-tecs.md`); the 2021 text says "this distinction is specious", the 2026 text says "this distinction is unnecessary". Text extracted with `pdftotext`._

## 1.2 What is Determinism? — Definition 1.1

John Earman, in his Primer on Determinism, states that "determinism is a doctrine about the nature of the world" and concludes that "a real understanding of
determinism cannot be achieved without simultaneously constructing a comprehensive philosophy of science" (Earman, 1986, p. 21). Section 1.1 already declined
that doctrine.

As a property of models, determinism is easy to define:

Definition 1.1. A model is deterministic if given all the inputs that are provided to
the model, the model defines exactly one possible behavior, as seen by an observer.

In other words, a model is deterministic if it is not possible for it to react in two
or more ways to the same inputs. Only one reaction is possible in the model.
More precisely, only one reaction is correct; any other reaction is not one given
by the model. In this definition, I have emphasized words that must be defined
within the modeling paradigm to complete the definition, specifically, "inputs"
and "behavior."

## 1.2.4 Observers (pp. 18-20)

Another major issue that emerges from Milner's calculus is the tension between
state transitions and output sentences. Which are observed? It is easy to construct
an automaton that makes nondeterministic state transitions and yet produces a
deterministic output in response to inputs. Should this automaton be deemed
deterministic or not? This tension has prompted some researchers to attempt
to codify this distinction, sometimes using two distinct words, "determinate"
and "deterministic"; see for example von Hanxleden et al. (2014). The word
"determinate" is meant to capture the idea that observable outputs are uniquely
defined by the inputs, whereas the word "deterministic" attempts to capture the
idea that there is a unique way in which the outputs are determined. Using
this distinction, our constructed automaton (the one that makes nondeterministic
state transitions and yet produces a deterministic output) is determinate but not
deterministic.⁴

However, this distinction is unnecessary. An automaton is a model, not an implementation. An implementation might be realized by a computer program,
in which case, the automaton is a model of the behavior of that program. The
program itself is a model of the computations to be performed by one or more
instruction set architectures (ISAs) communicating over some network fabric using some protocols. The ISA and the network protocols are themselves models
of a physical system with electrons sloshing around. At which level should we
determine whether the system is deterministic? How many words for determinism will we need to cover all these levels of models? If we are clear about what
we mean by an inputs and behavior, as in Definition 1.1, then no such distinction
is needed and one word is sufficient. Determinism becomes a property of the
combination of the model and the behavior that an observer can see.

Another context in which this tension comes to the foreground is with Alonzo
Church's lambda calculus (Church, 1932), a model of computation in which
"lambda expressions" are subjected to syntactic rewriting following a set of rules.
The Church-Rosser theorem shows if such an expression can be reduced to the
point where none of the rewriting rules can be applied any more, then the same
final expression results regardless of the order in which the rewriting rules are
applied (Church and Rosser, 1936). This model of computation can be construed
as nondeterministic if the observer can see the intermediate expressions or as
deterministic if only the final expression is visible. However, it is confluent, and
hence can be construed as deterministic by limiting the observer to only see the
final expression.

The notion of an observer, it turns out, has its own subtleties. Should an observer
be passive and objective, or can the observer interact with the system? This
distinction turns out to be important. In computer security, for example, any
discussion of the security of the system requires a threat model that is explicit
about the capabilities of an attacker. It is important whether the attacker can
interact with the system or is restricted to passively observing it.

Milner's own definition of determinism exposes such subtleties in the concept of
an observer. Milner's definition of determinism depends on a relation between
automata that Milner called bisimulation. It is beyond the scope of this chapter to
explain bisimulation, but suffice it to say that this concept depends on an observer
that is not just passive and objective, but rather can interact with the system being
observed.⁵ In 1980, David Park found a gap in Milner's prior and simpler notion
of simulation, in which a passive and objective observer automaton emulates the
behavior of an observed automaton (Park, 1980). Park noticed that even if two
automata simulate each other, they can exhibit significant differences in behavior.
These differences are not observable by any passive, objective observer, but if the
observer can interact with the observed automaton, providing inputs that depend
on its observations, then the differences become visible. Park's observation led
Milner to develop the notion of bisimulation (and the closely related notion of
observational equivalence), an interactive form of simulation that ensures that
two automata are indistinguishable even through interaction. He then based his
notion of determinism on bisimulation (Milner, 1989).⁶

### Footnotes

⁴ A similar distinction is given by Wisniewski et al. (2020), who define "strong" and "weak"
determinism in terms of Petri nets augmented with inputs and outputs. They make a distinction
between "stable markings" (ones where no transitions are enabled, given the inputs) and "unstable
markings" (which can be viewed as transitory markings towards stable markings). A "weakly
deterministic" Petri net is one where for each possible stable marking and input, there is exactly
one successor stable marking, and a "strongly deterministic" Petri net is one where for any marking
and input, there is exactly one successor marking. Another similar distinction is given by Khomenko
et al. (2008), who define "output-determinacy" as a relaxation of determinacy.

⁵ See my book (Lee, 2020, Chapter 12) for an in depth discussion of the distinction between observation and interaction. That chapter includes a gentle introduction to the concept of bisimulation.

⁶ Sangiorgi (2009) gives a nice overview of the historical development of this idea. He notes that
essentially the same concept of bisimulation had also been developed in the fields of philosophical
logic and set theory.

## Other uses of "determinate"/"determinacy" in the book (excerpts)

Section 4.9 Conclusion (process networks chapter): "Sequential and stable functions generalize the original process model while preserving
determinacy, revealing continuity as the essential compositional property."

Appendix A, after Section A.5 Partial Orders: "Consider a determinate sequential program that updates values
for variables as it executes."
