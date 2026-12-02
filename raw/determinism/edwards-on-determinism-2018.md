# On Determinism (Stephen A. Edwards)

> Source: https://www.cs.columbia.edu/~sedwards/papers/edwards2017determinism.pdf
> Collected: 2026-12-02
> Published: 2018

_In: P. Derler, M. Lohstroh, M. Sirjani (eds.), Principles of Modeling: Essays dedicated to Edward A. Lee on the Occasion of his 60th Birthday, LNCS 10760, Springer, pp. 240-253. Author preprint (file name dated 2017). Text extracted with `pdftotext`. Note: the paper uses only the word "deterministic"; the word "determinate" does not occur._

## Abstract

The notion of deterministic execution of concurrent systems
has appeared in many guises throughout Edward A. Lee's œuvre, but few
really grasp how powerful, important, subtle, and flexible the concept really is. Determinism can be thought of as an abstraction boundary that
delineates where control is passed from a system designer to the implementation. This paper surveys some of the many forms of determinism
available in the models of computation Lee and others have proposed.

## 1 Introduction

Edward Lee and I have been chasing determinism for much of our careers, but
the term means different things to different people. The dictionary definition of
"determinism" is roughly the doctrine that nobody has free will, but our definition is more subtle. First, we concern ourselves with engineered systems instead
of human beings¹. Second, and more importantly, our notion of determinism actually permits a limited amount of free will—a system may make choices (both
when it is implemented or when it is running) provided those choices do not
affect the system's observed outputs. For example, we consider a combinational
digital logic circuit to be deterministic even though the delays of its gates, and
hence its detailed temporal behavior, may vary. The system specification only
constrains the Boolean input/output relationship of the network; the physical
behavior of an implementation of the network may vary provided the I/O relationship is respected.

In an attempt to more precisely characterize the notion of determinism, consider a quasi-formalism:² let M = (S, I, O, C, E, B, p) be a model of computation
(MoC) where S is the set of all legal system specifications (i.e., supplied by a
designer), C be the set of all legal choices that can be made in implementing any
system, I and O be the sets of inputs and outputs accounted for by the model
of computation, E and B be the sets of environmental inputs and behaviors not
accounted for by the model of computation, and p : S × C → (I × E → O × B) be
the system implementation function for the model of computation, which takes
a system specification and implementation choices and returns a system that
transforms known and unaccounted-for inputs into known and unaccounted-for
outputs. A model of computation M is deterministic if for all s ∈ S, c ∈ C,
i ∈ I, and e ∈ E, there is some function d : S × I → O such that

    p(s, c)(i, e) = (d(s, i), b).        (1)

In other words, the outputs that the model of computation accounts for only
depend on the system specification and the inputs accounted for by the model
of computation. Implementation choices and the environment may only affect
the behavior of the system outside of these outputs.

By design, the above takes a very abstract view of what inputs and outputs,
environmental or otherwise, may be. For example, inputs and outputs may be
vectors of Boolean values, sequences of Boolean vectors over time, events tagged
with timestamps [37], continuous-valued signals [38], and many more. In fact, a
crucial choice in the design of a model of computation is whether such physical
properties such as time, space, and voltage are considered part of a system's
inputs and outputs versus being relegated to the environment. [...]

Footnote 1: At least I do; ignoring people is more-or-less why I entered engineering. That hasn't
worked out too well.

Footnote 2: A quasi-formalism because the notions of these sets are far too abstract to be a
proper formalism. In particular, the sets E and B are difficult to define because they
are meant to represent "everything else," but this requires a careful definition of the
universal set, which is not obvious.

[...]

Time is another thorny issue. The C standard provides the standard library
function time() that returns the current calendar time. If programs that can
call time() are part of S, the C MoC is deterministic only if I includes the
current time and fine details about the execution rate of the program.

A central tenet of determinism is that there are choices (c) to be made in
the implementation of a system (s) that may affect its behavior (b), but they do
not affect the output characterized by the model of computation.

I know of only a few mathematical approaches to determinism. Although
there may be others, the deterministic MoCs I know of all use these. [...]

## 4 Church-Rosser, Confluence, and the Lambda Calculus (excerpt)

A model of computation in which a choice may be taken is at the heart
of nondeterminism. Superficially, it would seem that allowing a model to take
different steps that produces different results (as the above example illustrated)
would produce a nondeterministic model, but this turns out not to be the case
for the lambda calculus, as Church and Rosser originally showed.

As defined above, determinism constrains the relationship between the inputs
and outputs of a model of computation, but not choices and behavior of how
the system implements the I/O relationship. [...]

## 5 Conclusion

I presented a very abstract model of models of computation that gives us a starting point for speaking about the determinism of MoCs, provided some examples
and their relationship to the model, and discussed three well-known theorems
that provide determinism to many models of computation.

The goal of determinism is to provide implementation flexibility (e.g., to
optimize metrics such as speed or cost) without these choices affecting how a
designer understands the behavior of the system. Technically speaking, I define
a deterministic model of computation as one in which the relationship between
the defined inputs and outputs of the system is a function that is unaffected by
choices made during its implementation or operation.

The Banach Fixed-point Theorem (Theorem 1) shows a contracting function
in a metric space converges to a fixed point. Lee et al. used this for arguing the
determinism of certain discrete-event models.

The Kleene-Knaster-Tarski Theorem (Theorem 2) relies on a partial order
with well-defined limits and a continuous function, which also happens to be
monotonic. In this setting, iterations starting from the least defined element ⊥
in the space converge to a unique least fixed point. Kahn [30] used this to show
his process networks were deterministic and many variants since then, including
Lee's sdf [35], have also relied on this result to ensure a parallel, asynchronous
implementation of a system remains deterministic.

The lambda calculus has the Church-Rosser Theorem (Theorem 3), which
states the ultimate result of computation (the normal form of a lambda expression) is unique if it exists. Reducing an expression to normal form involves
making choices (either statically, as part of the implementation choices, or dynamically), but Church-Rosser says these choices only affect performance, not
the ultimate result. This theorem provides determinism guarantees to many
functional languages and can also be used in a parallel setting.
