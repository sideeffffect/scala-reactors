# The Esterel v5 Language Primer, Version v5_91 (Gérard Berry): determinism sections

> Source: https://www.rw.cdl.uni-saarland.de/people/kaestner/private/es0203/esterel_primer.pdf
> Collected: 2026-12-02
> Published: 2000-06-05

_Mirror copy (Saarland University course page) of Berry's primer, Centre de Mathématiques Appliquées, Ecole des Mines and INRIA. Text extracted with `pdftotext`. Berry uses "deterministic" in the input/output sense that others call "determinate"; the word "determinate" does not occur in these sections._

## 2 Deterministic Reactive Systems — 2.3 Determinism Versus Non-Determinism

Determinism vs. non-determinism is a key difference between reactive and
interactive systems. A system is said to be deterministic if the same sequence of inputs always produces the same sequence of outputs. It is nondeterministic otherwise.

Determinism is the rule for reactive systems. It is very clear that an
airplane must be driven in a deterministic way, and the same holds for
any controlled physical system governed by deterministic physical laws. In
man-machine interface systems, it is also clear that user commands have
precise deterministic meanings. We leave it for the reader to check that all
the aforementioned applications are deterministic.

On the contrary, behavioral non-determinism is the rule for interactive
systems for which the interaction is driven by the computers. Even if the
Unix kernel is internally deterministic, its scheduling and resource allocation
policies are unknown to the user, who naturally perceives the system as non-deterministic: running twice the same sequence of commands can produce
different results if there are other interacting users. There should be no need
to convince the reader that Internet is and must be non-deterministic.

Non-determinism is much harder to handle than determinism. Non-deterministic systems are harder to specify, and it is not even trivial to
define a good notion of behavior and equivalence for them, while execution traces are perfectly adequate for deterministic systems. Debugging
non-deterministic systems can be a nightmare since transient bugs may not
be reproduced. Analyzing systems is also much more difficult since the
state space tends to explode. Therefore, it is important to reserve non-determinism for places where it is really mandatory, i.e. interactive systems,
and to forget about it for reactive systems. Historically, it was long thought
that concurrency and non-determinism had to go together. As we shall see
in the sequel, this is wrong. The main merit of synchronous languages is
probably to have reconciled concurrency and determinism.

## 5 Constructive Causality — 5.1.1 Non-Reactive and Non-Deterministic Programs

In our class of application, reactivity and determinism are the minimal requirements a program should obey. A program is reactive if it provides a
well-defined output for each input. A program is deterministic if it produces
only one output for each input.

Here is the simplest example of a non-reactive program:

    module P3:
    output O;
    present O else emit O end
    end module

Broadcasting means that a signal is present if and only if it is emitted.
Here, O cannot be present, otherwise it would not be emitted and therefore absent; it cannot be absent either, otherwise it would be emitted and
therefore present.

Here is the simplest example of a reactive non-deterministic program:

    module P4:
    output O;
    present O then emit O end
    end module

[...]

The problems we mentioned are generally called causality problems. They
resemble deadlocks in asynchronous languages, and they are indeed "instantaneous deadlocks". To avoid them, most synchronous languages require
signal dependency to be acyclic. In this case, it is obvious that any signal
has one and only one status and one and only one value, i.e. that programs
are reactive and deterministic.
