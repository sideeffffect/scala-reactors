# Deterministic Concurrency (book draft v0.09): excerpts of Sections 1.1, 7.3, 7.4

> Source: https://ptolemy.berkeley.edu/~eal/books/DC/DeterministicConcurrency_Digital_09.pdf
> Collected: 2026-12-02
> Published: 2026-10-02

- Author: Edward Ashford Lee. "Work in Progress, Version 0.09 - DRAFT, October 2, 2026". 532 pages.
  Lee says in his ICFP 2026 talk that ACM will publish it.
- Extracted with `pdftotext` (no `-layout`). Math symbols and formulas are partly garbled by the
  extraction; check the PDF for exact formulas.
- Cut: everything except Section 1.1 "Determinism as a Property of Models" and Sections 7.3
  "Metric Space Semantics" and 7.4 "Generalized Ultrametric Semantics". Full text is ~1.1 MB.
  Chapter list (for reference): 1 Determinism; 2 Concurrency (incl. 2.3 The CAL Theorem);
  3 Nondeterministic Concurrency; 4 Process Networks; 5 Dataflow; 6 Synchronous Reactive Models;
  7 Discrete-Event Systems; 8 Reactors (8.1 model, 8.2 federated, 8.3 consistency-availability
  tradeoff, 8.4 generalizing); 9 Epilogue; appendices incl. B.4 Fixed-Point Theorems.

## Section 1.1 Determinism as a Property of Models


For most of my professional research career, I have sought more deterministic
mechanisms for solving various engineering problems. My focus has always
been on systems that combine the clean and neat world of computation with the
messy and unpredictable physical world. Why the obsession with deterministic
mechanisms? My wife, who is an expert in stochastic models, gives me a hard
time about this obsession, observing, correctly, that deterministic models are just
a special case. Why not, then, focus on the more general set of nondeterministic
models?
Today, our society relies heavily on deterministic engineered systems. The balances in our bank accounts are a consequence of the inputs to the bank’s computing
systems. The email received is the email that was sent. The files on our computers
contain the data that we put there. Our cars start when we push the start button.
None of these is perfect, of course. Files and communication can get corrupted
and machinery can fail. But for many systems, we easily see trillions of bits of
information before encountering an error and years of reliable operation before
encountering a failure.
None of this reliability comes for free. A great deal of engineering effort has gone
into making the behavior of these systems repeatable. The underlying physics,
a sea of electrons sloshing around, for example, offers no such repeatability. We
should be in awe of these systems, but we are not because we have gotten used
to their dependability. In the early days of computing, vacuum tubes would
fail frequently enough that programs had to be kept short so that they would
complete before a failure occurred. Computer memories were nowhere near
reliable enough to replace paper ledgers. And cars frequently would not start.
But today, computers operate continuously for months and years, performing
billions of operations per second without error. When errors do occur, a second
layer kicks in, using error-correcting codes or redundant systems to self-correct.
As a result, paper ledgers have vanished. And cars start.

4

E. A. Lee, Deterministic Concurrency

DETERMINISM
There are many reasons for this dependability, but for the purposes of this book,
I would like to focus on my obsession: the principle of determinism. I am not
talking about the philosophical view that everything that happens is an inevitable
consequence of pre-existing conditions, although that concept is related. I am
instead talking about an engineering principle, where a model defines exactly
one correct behavior for a system in response to its inputs. Like the philosophical
concept of determinism, the engineering version has many fine points, subtleties,
and consequences that are subject to debate. My purpose in this chapter is to
address these fine points. I will start informally, but I will not shy away from
subtleties.
The first issue is that I will treat determinism as a property of a model, not as a
property of a physical artifact.
Example 1.1: Consider a logic gate, an AND gate for example. Is it deterministic? This is, of course, a trick question. If what we mean by “an
AND gate” is a piece of silicon, then the answer to this question depends on
whether the underlying physics of electrons sloshing through semiconductor atoms buffeted by thermal noise under the influence of electric fields is
deterministic. I will consider later in the chapter the question of whether
modern physics can answer that question, but suffice it to say, for now, that
there is a different interpretation of the question that makes it much easier
to answer.
If what we mean by “an AND gate” is a model, an abstraction, that given
two boolean inputs, produces the output “true” if the two boolean inputs
are “true” and otherwise produces the output “false,” then this AND gate
is deterministic. It defines exactly one correct behavior for each pattern of
inputs. This model, however, leaves a great deal unsaid. When must the
inputs be provided? When is the output provided? How are “true” and
“false” to be represented in the physical world? Who or what is the observer
of the output? What can that observer perceive about the AND gate?
Determinism does not require that all aspects of a system be prescribed. It
only requires that what we construe as “behavior” be prescribed.
Implicitly, I have assumed that what we mean by “inputs” is a pair of
boolean values from the set {true, false} and what we mean by “behavior” is
producing a boolean output chosen from the same set. This is a mathemat-

E. A. Lee, Deterministic Concurrency

5

DETERMINISM
ical abstraction, not a physical artifact. If an observer is able to perceive, for
example, the temperature of the AND gate, then this could be construed as
part of its behavior, and the AND gate is no longer deterministic. Many
possible temperatures are consistent with correct behavior of the AND gate.
The abstraction also says nothing about the time at which these inputs are
presented and the output is produced, so if the timing is observable, then
again the AND gate is no longer deterministic.
Whether something is deterministic or not, therefore, depends on what can be
observed about it and whether we consider these observations part of the “behavior.”
1.1.1

Engineering Models vs. Scientific Models

A mathematical abstraction is a model. What makes this model useful? In my
book, Plato and the Nerd (Lee, 2017), I observe that the purpose of a scientific
model is to emulate a physical system. For an engineering model, the purpose
of the physical system is to emulate the model. The mathematical abstraction of
the AND gate that I have given is a rather poor model of electrons sloshing in
silicon, so it is not likely to be used as a scientific model. The model is valuable
because we are able to construct silicon that behaves like the model, not because
it accurately describes what electrons do as they move through silicon atoms.
Hence, it is more useful as an engineering model than as a scientific model.
In this book, I will focus primarily on deterministic engineering models, and
hence, whether the physical world is in fact deterministic is not nearly as important as whether we can coerce the physical world to behave like a deterministic
model. The reality today is that humanity has figured out how to get silicon
electronics to behave like deterministic models with astonishing fidelity.
Of course, no model is perfect, and no physical realization is perfect. The famous
quote from George Box, “all models are wrong, but some are useful” (Box and
Draper, 1987), applies to scientific models, where it is incumbent on the model to
match the physical world. The mirror image, “all physical realizations are wrong,
but some are useful” (Lee and Sirjani, 2018), applies to engineering models, where
it is incumbent on the physical world to match the model.

6

E. A. Lee, Deterministic Concurrency

DETERMINISM
The rest of this chapter takes this distinction as given. I will analyze why deterministic engineering models are valuable, why they are not at odds with uncertainty
or fault tolerance, how they relate to models of the physical world, and in what
sense a set of deterministic models that includes both Newton’s laws and discrete
events is incomplete.
1.1.2

Determinism, Causation, and Randomness

Determinism in philosophy is the principle that every action is a consequence
of its preconditions and that fixed rules uniquely determine these consequences.
The closely related principle of causation (or causality) is that the preconditions
and the rules cause the consequences. Nondeterminism, under this principle, can
be thought of as uncaused action. Many people find it difficult to accept that
there can be uncaused action and will go to great lengths to find some cause when
none is obvious, resorting eventually to God or some other supernatural cause
when all else fails.
Causation is an explanation of why something happens. Instead of focusing on
why, we can focus on what happens. In this view, it is the uniqueness of the
consequences that is the core of the concept of determinism, not causation. There
is only one possible consequence of each precondition. This uniqueness is the
property I focus on in this book.
Nondeterminism is closely related to the concept of randomness, but there are
important distinctions. In vernacular use, a random event is an unpredictable
one. But even deterministic processes can be unpredictable, so under this view,
randomness does not imply nondeterminism. Nondeterministic processes are
always unpredictable, however, so nondeterminism does imply randomness in
this vernacular understanding of the word.
There is a more technical interpretation to the word “random,” however, which
seeks to quantify the likelihood of various possible outcomes with probabilities.
Nondeterminism, in contrast, is about possibilities, not probabilities. It says nothing about likelihoods.
This more technical interpretation of randomness leads to a deeper split with
nondeterminism, making these concepts almost orthogonal. Consider what we
mean by “likelihood” and “probability.” In the classical frequentist interpretation

E. A. Lee, Deterministic Concurrency

7

DETERMINISM
of these concepts, a probability is a prediction of the proportion of repeated
experiments that will turn out some way. For example, what fraction of die tosses
will produce snake eyes? But no repeat of any experiment begins with the same
preconditions as the previous experiment, so this frequentist interpretation has
no need for nondeterminism.
Some experiments cannot be repeated, and yet we consider them random and assign them probabilities. For example, what is the probability of a major earthquake
in San Francisco in the next 30 years? This probability has no valid frequentist
interpretation. In the Bayesian interpretation, a probability is a measure of how
much we know about the outcomes, not a measure of how frequently they occur
(see Chapter 11 of Lee (2017) for a discussion of the frequentists vs. the Bayesians).
Once again, randomness has no need for nondeterminism. If we know little about
some deterministic system, we can consider its outcomes to be random and assign
them probabilities. Whether the underlying system is nondeterministic becomes
irrelevant.
1.1.3

The Practical Value of Determinism

Let me begin by pointing out that our engineering toolkits are full of extremely
useful deterministic models. Differential equations are deterministic (with some
important exceptions that I will discuss below). Most computer programming languages, if we exclude their mechanisms for concurrency, are deterministic. Synchronous digital logic, the most widely used electronic circuit design paradigm,
is deterministic (and concurrent). Instruction set architectures are mostly deterministic. TCP/IP (Transmission Control Protocol/Internet Protocol), the central
protocol on the internet, is deterministic in the sense that a stream of bits in yields
the same stream of bits out (as long as the connection holds), even though packets
may be dropped (even deliberately to shape traffic), arrive out of order, or traverse
different paths. Computer memory is deterministic, even when it is built on unreliable components, as demonstrated for example by the RAID project (redundant
arrays of inexpensive disks) (Patterson et al., 1988). Today, it is even possible to
build deterministic cloud services on top of farms of unreliable servers.
All of the above are deterministic models, in the engineering sense of Section 1.1.1.
The physical realizations are not, and they do not need to be. We would not

8

E. A. Lee, Deterministic Concurrency

DETERMINISM
spend so much effort making them faithful to the models if determinism were not
valuable.
There are many reasons why determinism is valuable. Here are a few:
1. Repeatability. Every engineer tests a design while developing it. Such
testing is valuable only under the assumption that if a system works once,
it will work again in largely the same way. The behavior is repeatable given
the same inputs. This principle is systematized in test-driven design, where
collections of regression tests have well-defined correct behaviors. When
a change is made to a design, the regression tests will reveal whether the
change has resulted in some unexpected behavior.
2. Consistency. When two agents come to a conclusion, it is often valuable
that the conclusions be the same. Your bank and you usually agree on
your bank balance. You both keep track of that balance using deterministic
computations. Given the same input information, both will produce the
same results. Consistency is discussed in much more detail in Chapter 2.
3. Predictability. If behaviors in response to certain inputs are predictable,
then they do not need to be discovered through testing or by surprise after deployment. As I will explain below, determinism does not assure
predictability, but nondeterminism assures unpredictability. Some deterministic models are predictable.
4. Fault detection. A deterministic model gives an unambiguous definition
of “correct behavior.” This enables fault detection. Any behavior that
deviates from the correct behavior is faulty behavior, meaning that some
assumption has not been satisfied. An AND gate, for example, will not
behave in conformance with the model if the temperature is too high. A
CRC check on a value read from memory (something computed using a
deterministic algorithm) reveals whether the memory has experienced a
fault that caused a bit to flip. Both of these faults would be harder to detect
without a deterministic model defining correct behavior.
5. Simplicity. In a deterministic design, one input implies one behavior. In a
nondeterministic design, it is easy to get an exponentially growing number
of allowed behaviors. This makes comprehensive testing much more challenging. It can also compromise the ability to analyze a model using, for
example, formal methods.
E. A. Lee, Deterministic Concurrency

9

DETERMINISM
6. Unsurprising behavior. Often, we want engineered systems to be boring.
They should not surprise us with unexpected behaviors. When a computer
programmer gets unexpected behaviors from a multithreaded program, for
example, it can be extremely disruptive, costly, and difficult to fix (Lee,
2006b).
7. Composability. When building large systems out of smaller components,
having a clear understanding of the possible behaviors of those smaller
components becomes essential. Deterministic models of those components
makes this far easier.
When engineers are forced to move beyond these deterministic mechanisms,
building correct designs becomes far more difficult. Unfortunately, many of
today’s most popular programming frameworks supporting parallel and distributed computing make it quite difficult to achieve deterministic behaviors
(several of these frameworks are analyzed in Chapter 3).
1.1.4

The Practical Value of Nondeterminism

None of what I have said implies that nondeterminism has no value. Nondeterministic models can also be valuable. Here are a few reasons:
1. Abstraction. A nondeterministic model may provide a much simpler abstraction of a deterministic model (Cousot and Cousot, 1977). Note that this
does not contradict Property 5 above (simplicity). The nondeterministic
model is simpler, but if it is a sound abstraction, the number of behaviors
allowed by the model cannot possibly be smaller than those of the model
it abstracts. A smaller model may be easier to understand. It may also be
easier to formally analyze, as long as the formal analysis does not require
exhaustively exploring all possible behaviors.
2. Uncertainty. Nondeterministic models are useful as scientific models of
systems where our knowledge of their behavior is incomplete. For example,
modeling a human operator of a car is probably not a reasonable task for
deterministic modeling. Such a model of a human operator, however, is
almost certainly a scientific model, not an engineering model.
10

E. A. Lee, Deterministic Concurrency

DETERMINISM
3. Deferred design decisions. For engineering models, nondeterminism can
be a useful way to capture deferred design decisions. Deferred design
decisions represent a different form of uncertainty. It is uncertainty about
the model, not uncertainty about what is being modeled.
4. Security. Many techniques for securing software systems rely on good
random number generators. Pseudo-random number generators are deterministic, a weakness that opens a vulnerability. Seeding a pseudo-random
number generator with the result of a nondeterministic process can help.
5. Surprising behavior. We don’t always want engineered systems to be
boring. An automated musical accompanist, for example, might be enriched
by unpredictable behavior. Any artificial intelligence attempting to exhibit
human-like behavior will also need to at least appear to be nondeterministic
(see my book (Lee, 2020, Chapter 10) for a discussion of the connection
between creativity and nondeterminism).
We might be tempted to include an additional property, Don’t care. A model
may have many acceptable behaviors in response to a given input. Serverless
architectures on the internet, for example, are useful because computations in
response to inputs can be mapped to any available server. It is irrelevant to
correctness in what order and where these computations are performed. However,
if we really don’t care, then the model should not include the properties we do not
care about. Hence, a deterministic model is still entirely appropriate. It should
not be visible to any observer which server is used.
Notice that valid uses of determinism and nondeterminism are quite different
from one another, which suggests that engineers should consciously choose between them. This is rarely easy. For example, when writing multithreaded or
distributed software, almost all available languages, frameworks, and middleware are nondeterministic by default (see Chapter 3). Achieving determinism is
left to the designer and is sometimes impossibly difficult (Lee, 2006b; Lohstroh
and Lee, 2019).
Probabilistic, stochastic, or random models (I will treat these words as synonyms)
are also useful, but as I pointed out in Section 1.1.2, the concept represented
by these words is largely orthogonal to nondeterminism. In the Bayesian interpretation of probability, it is irrelevant whether the thing being observed is

E. A. Lee, Deterministic Concurrency

11

DETERMINISM
deterministic. What is relevant is whether the observation can be anticipated
given prior knowledge.

## Section 7.3 Metric Space Semantics and Section 7.4 Generalized Ultrametric Semantics


We now consider the composition of discrete-event components to form a discreteevent system and develop a formal semantics based on metric spaces.
7.3.1

Composition of Discrete-Event Components

Consider the composition of discrete-event components F1 , F2 , · · · , Fk to form a
discrete-event system by connecting output signals to input signals. Exactly as
done for synchronous systems in Chapter 6, Figure 6.4, and for process networks

E. A. Lee, Deterministic Concurrency

311

DISCRETE-EVENT SYSTEMS
in Chapter 4, Figures 4.2 and 4.3, the determination of the overall behavior of the
system reduces to finding a fixed point of a function.
Suppose each component Fi has mi inputs and ni outputs, for i = 1, 2, · · · , k.
The composition forms a closed system if every input signal of a component is
connected to an output signal of a component in the system. Note that even if
we wish to model a system that accepts input from the environment, we can still
model it as a closed system by adding a component with zero inputs where the
outputs are the signals from the environment. Let
N=

k
X

ni

i=1

be the total number of outputs of the components, and let s = (s1 , s2 , · · · , sN ) be
the tuple of signals that are the outputs of the components. Then, following the
pattern of Figures 4.2 and 6.4, there is a function F : SN → SN that is the parallel
composition of the functions F1 , F2 , · · · , Fk . The behavior of the system is given by
the fixed point of F,
F(s) = s,
(7.1)
where s is the tuple of signals that are the outputs of the components. Using the
mathematics of metric spaces, we can find a fixed point of this function F. If that
fixed point exists, it is the behavior of the system. If the fixed point is unique,
then the system is deterministic.
7.3.2

Causality and Contracting Functions

Suppose that for the tag set G of a discrete-event signal or tuple of signals, there is
an order-preserving one-to-one mapping T : G → R+ from tags to non-negative
real numbers representing time. We call T (g) the timestamp corresponding to the
tag g. In such a model, we can use the Cantor metric (see Appendix B) to define
a metric space on the set of discrete-event signals. Then we can apply the Banach
fixed-point theorem to find a fixed point of a function, at least for some systems.
We can define a metric space on the set of discrete-event signals S = (G → V ∪{ϵ}),
where the Cantor metric is given by
d(s1 , s2 ) = 2−τ ,
312

E. A. Lee, Deterministic Concurrency

DISCRETE-EVENT SYSTEMS
where τ is the timestamp of the earliest event in s1 not in s2 or vice versa. In other
words, τ is the time at which the two signals first differ. This is the Cantor metric
of Section B.3.1, but with a somewhat simpler definition because of the discrete
nature of the tag set of the signals. This metric extends easily to tuples of signals
and gives us a useful characterization of components in a discrete-event system.

Sidebar: Background on Metric Space Semantics
Early work using metric spaces in the context of concurrent systems is due to
Reed and Roscoe (1988a), who applied the concept to a timed version of communicating sequential processes (CSP) (Hoare, 1978). This work was extended by
Yates (1993), who related the metric space approach to Kahn process networks
(Kahn, 1974). Their work was later extended by Lee (1999), who used it to define a fixed-point semantics for discrete-event systems. Naundorf (2000) showed
that strictly contracting functions have a unique fixed point, thereby extending
the results beyond delta contracting functions. However, he did not provide a
constructive procedure to find the fixed point. Cataldo et al. (2006) extended
the results to use generalized ultrametric spaces from Priess-Crampe and Ribenboim (1996) to handle what they call eventually delta contracting functions. Liu
et al. (2006a) and Matsikoudis and Lee (2013, 2015) further extend this work to
encompass continuous-time systems and Zeno systems. Most of these results
are reviewed in this chapter.

E. A. Lee, Deterministic Concurrency

313

DISCRETE-EVENT SYSTEMS
Definition 7.8. A causal component is a discrete-event component
Fi : Sm → Sn
such that for all discrete-event tuples s1 , s2 ∈ Sm ,
d(Fi (s1 ), Fi (s2 )) ≤ d(s1 , s2 ),
where d is the Cantor metric.
The component is strictly causal if for all discrete-event tuples s1 , s2 ∈ Sm where
s 1 , s2 ,
d(Fi (s1 ), Fi (s2 )) < d(s1 , s2 ).
The component is delta causal if there exists a non-negative real number δ < 1 such
that for all discrete-event tuples s1 , s2 ∈ Sm ,
d(Fi (s1 ), Fi (s2 )) ≤ δd(s1 , s2 ).
There is a powerful intuition behind these definitions. A causal component is one
whose output at any time cannot depend on future inputs. Consider two possible
m-tuple inputs s and s′ to a component Fi . The statement
d(Fi (s), Fi (s′ )) ≤ d(s, s′ )
declares that the time at which the outputs Fi (s) and Fi (s′ ) for these two inputs
differ cannot be earlier than the time at which the inputs s and s′ differ. This is
the essence of causality. An output cannot depend on the future.
A strictly causal component is one whose output at any time cannot depend on
the current or future inputs. A delta causal component is one whose output at
any time can only depend on inputs that are at least a non-zero amount of time
old.
Example 7.6: The function F given in Example 7.5 is strictly causal under
the Cantor metric because every output occurs strictly later than the input
that causes it.
Note that these definitions work also for components with either no inputs or no
outputs. If m = 0 (there are no inputs), then the domain of the function Fi is a
singleton set, so all inputs are identical. Hence,
d(Fi (s), Fi (s′ )) = d(s, s′ ) = 0.
314

E. A. Lee, Deterministic Concurrency

DISCRETE-EVENT SYSTEMS
Such a function is causal, strictly causal, and delta causal with δ = 0.
If n = 0 (there are no outputs), then the range of the function F is a singleton set,
so all outputs are identical. Hence,
d(F(s1 ), F(s2 )) = 0 ≤ d(s1 , s2 ).
Such a function is again causal, strictly causal, and delta causal with δ = 0.
Notice that causality here is defined only for functions on tuples of discrete-event
signals, and only for those with non-negative real-valued timestamps that are
distinct for distinct tags. For more general signals, such as continuous-time signals
or signals with no earliest event, the situation is more subtle, and it is possible
to define components that are strictly causal, for example, but do not meet the
above definition. Consider the following example, taken from Matsikoudis and
Lee (2015).
Example 7.7: Consider the tag set G = Z, value set V = Z, and the function
F : S → S given by



s(g − 1) + 1 if s(g − 1) , ϵ
F(s)(g) = 

0
otherwise
This function is intuitively causal, strictly causal, and delta causal because
there is a delay of one time unit from any input event to the corresponding
output event. But it does not satisfy the above definition for strictly causal.
First, it is not clear how to define timestamps for this tag set, since the
timestamps must be given by an order-preserving mapping from tags to
non-negative real numbers. We can try using the identity function T (g) = g
and mechanically applying the Cantor metric, but this leads to difficulties.
Consider two possible inputs s1 and s2 where s1 (g) = 1 and s2 (g) = 2 for
all g ∈ G. These are not discrete-event signals because they do not have an
earliest event. Attempting to apply the Cantor metric to these signals can
only yield d(s1 , s2 ) = ∞, which is not a valid metric. These signals differ over
all tags, so the earliest time at which the two signals differ must be τ = −∞,
and 2−τ = 2∞ = ∞. Similarly, d(F(s1 ), F(s2 )) = ∞ for the same reason. Hence,

E. A. Lee, Deterministic Concurrency

315

DISCRETE-EVENT SYSTEMS
it is not true that d(F(s1 ), F(s2 )) < d(s1 , s2 ) for all s1 , s2 ∈ S, so this function
does not satisfy the definition of strictly causal.
Another problematic example is given by Liu et al. (2006a).
Example 7.8: Consider the tag set G = R+ , value set V = R, and the
function F : S → S given by



limh→g+ s(h) if the right limit exists
F(s)(g) = 

0
otherwise
where limh→g+ s(h) is the limit of s(h) as h approaches g from the right.
Assume the timestamps are given by T (g) = g.
This function satisfies the property that d(F(s), F(s′ )) ≤ d(s, s′ ) for all s, s′ ∈ S
under the Cantor metric, but it is not intuitively causal. To see this, consider
two possible inputs s and s′ where for all g ∈ G, s(g) = 0 and



0 if g ≤ 1
′
s (g) = 

1 if g > 1
By the Cantor metric, d(s, s′ ) = 2−τ = 1/2, where τ is the greatest lower
bound of the set of all g such that s(g) , s′ (g). Then F(s)(g) = 0 for all g ∈ G
and F(s′ ) is given by


0 if g < 1

F(s′ )(g) = 

1 if g ≥ 1
By the Cantor metric, d(F(s), F(s′ )) = 2−τ = 1/2, the same as the distance
between the inputs. Nevertheless, while the inputs are identical for all g in
the interval [0, 1], the outputs differ at g = 1. Hence, the output depends on
future inputs, so this function is not intuitively causal, despite seeming to
satisfy the definition of causality. However, these signals are not discreteevent signals because their tag sets are not discrete sets.
In Definition 7.8, causality is defined for discrete-event components, which map
m-tuples of discrete-event signals to n-tuples of discrete-event signals, for some
m, n ∈ N. It bears a strong resemblance to the definition of contracting functions
316

E. A. Lee, Deterministic Concurrency

DISCRETE-EVENT SYSTEMS
(see Section B.3.3 in the metric spaces appendix), but those are defined only
on endofunctions, where the domain and codomain are the same set. When
analyzing compositions of components, however, we ultimately want to consider
an endofunction, as explained above in Section 7.3.1.
A closed system F composed of causal components F1 , F2 , · · · , Fk is itself causal.
Similarly, a closed system composed of strictly causal components is strictly
causal, and a closed system composed of delta causal components is delta causal.
A closed system F is an endofunction on SN ,
F : SN → SN .

(7.2)

For such an endofunction, causality corresponds to the definition of contracting
functions in Section B.3.3 of the metric spaces appendix. A causal system is a
contraction. A strictly causal system is a strictly contracting function. A delta
causal system is a delta contracting function.
7.3.3

Fixed-Point Semantics

Given a closed system F modeled as an endofunction (7.2), if it is delta causal, we
can find a unique fixed point of F by applying the Banach fixed-point theorem
(Theorem B.2 in the metric space appendix). This fixed point is the behavior of the
system. However, we must be careful, because the Banach fixed-point theorem
only applies to delta causal functions on complete metric spaces.
Proposition 7.1. The set of discrete-event signals (or tuples) with the Cantor metric
forms a complete metric space.
Proof. Let {s1 , s2 , · · · } be a Cauchy sequence of discrete-event signals in SN .
This means that for all ϵ > 0, there exists an integer k such that for all m, n ≥ k,
d(sm , sn ) < ϵ,
where d is the Cantor metric. We must show that this sequence converges to a
signal s ∈ SN . This means that for all ϵ′ > 0, there exists an integer k′ such that
for all m ≥ k′ ,
d(sm , s) < ϵ′ .

E. A. Lee, Deterministic Concurrency

317

DISCRETE-EVENT SYSTEMS
Choose some ϵ′ > 0 and let

τ = log2 (1/ϵ′ ).

Note that by choosing a small enough ϵ′ , we can make τ as large as we want.
Because the sequence is Cauchy, we can choose ϵ = ϵ′ , and then there is an integer
k such that all signals sm , sn , m, n ≥ k, are identical up to but not necessarily
including time τ.
Let s be a signal where, for any choice of ϵ′ > 0, and hence any arbitrarily large
τ, s is identical to sk up to but not necessarily including time τ. Then, for all
m ≥ k,
d(sm , s) < ϵ′ .
Hence, the sequence sm converges to s.
It remains to show that the limit s is a discrete-event signal. Suppose, toward
a contradiction, that s is not a discrete-event signal. Then there exists some
tag g ∈ G(s) that has infinitely many predecessors. Since T : G → R+ is orderpreserving, the predecessors of g all have timestamps less than T (g). Choose
any τ > T (g). By construction of s, there is an sk that agrees with s up to but
not including time τ. But such an sk would not be a discrete-event signal, a
contradiction. Hence, s must be a discrete-event signal.
□

The following theorem now follows immediately from the Banach fixed-point
theorem (Theorem B.2).
Theorem 7.1. A delta-causal discrete-event system F has a unique fixed point that is
the limit of the sequence,
s1 = F(s0 )
s2 = F(s1 )
..
.
sn+1 = F(sn ),
..
.

n≥1

for any starting point s0 ∈ SN .

318

E. A. Lee, Deterministic Concurrency

DISCRETE-EVENT SYSTEMS

Figure 7.2: A unit delay feedback system.
7.3.4

Eventually Delta Contracting Systems

To use the Banach fixed-point theorem, we need to constrain the system function
F to be delta contracting. This turns out to be a rather severe constraint, one that is
not automatically met by many systems. However, most practical systems yield
to a simple transformation that gives us a delta contracting system.
First, note that every delta causal component introduces a time delay from input
events to output events that are affected by those input events. Suppose FD : S →
S is a delta causal component with some positive δ < 1. Suppose that g is the first
tag at which two discrete-event signals s1 and s2 differ. Then, because FD is delta
causal,
d(FD (s1 ), FD (s2 )) ≤ δd(s1 , s2 ) = δ2−T (g) .
Let D = − log2 (δ), so δ = 2−D . Note that D is positive because δ < 1. Then,
d(FD (s1 ), FD (s2 )) ≤ 2−D 2−T (g) = 2−(T (g)+D) .
Hence, the earliest tag at which FD (s1 ) and FD (s2 ) differ is at least D time units
after the earliest tag at which s1 and s2 differ. Consequently, FD is a delay component with delay at least D. Such delay components immediately yield to the
Banach fixed-point theorem for finding the fixed point of the system. Consider
the following example.
Example 7.9: Consider the rather trivial feedback system shown in Figure
7.2, where FD is a unit delay component with delay D = 1. That is, for each
input event with tag g and value v, the output event has the same value v
and tag g′ such that T (g′ ) = T (g) + 1. The unique fixed point of this system
is the empty signal, λ. To see this, let s0 be any signal whose earliest event

E. A. Lee, Deterministic Concurrency

319

DISCRETE-EVENT SYSTEMS
has tag g0 . Then consider the sequence,
s1 = FD (s0 )
s2 = FD (s1 )
..
.
sn = FD (sn−1 )
..
.
By the Banach fixed-point theorem (Theorem B.2), this sequence converges
to the unique fixed point of FD . The earliest event in sn has tag gn such that
T (gn ) ≥ T (g0 ) + nD. Hence,
d(sn , λ) = 2−T (gn ) ≤ 2−T (g0 )−nD = 2−T (g0 ) 2−nD .
This distance converges to zero as n → ∞, so the sequence converges to the
empty signal.
If you observe that real-world components take time to process inputs and produce outputs, then every real-world component is a delay component. Hence, it
might seem sensible to assume a lower bound on the delay from input to output.
This assumption was first used by Zeigler (1976), then by Yates (1993) and Yates
and Gao (1993), then by Müller and Scholz (1997), and later even in my own
work (Lee, 1999; Lee and Sangiovanni-Vincentelli, 1998; Liu and Lee, 2003). The
same idea had also been used in the context of timed communicating sequential
processes by Reed and Roscoe (1988b).
However, models and software systems are often designed without any such
assumption. The synchronous semantics of Chapter 6 is an example, where
components react logically instantaneously. And many discrete-event modeling
languages, such as Ptolemy II (Lee et al., 2014a), also include components that react
instantaneously. There is no difficulty in realizing these, so it is unfortunate if the
formal semantics cannot handle them. Consider the following simple example.

320

E. A. Lee, Deterministic Concurrency

DISCRETE-EVENT SYSTEMS

Figure 7.3: A composition that does not immediately lead to a delta causal model.

Example 7.10: Consider the composition shown in Figure 7.3(a), where FD
is the unit delay component of Example 7.9 and F1 is defined as follows:



if g = ⊥G
1
F1 (s)(g) = 

s(g) otherwise
This component outputs an initial value of v = 1, and then subsequently
forwards the input value to the output. The component is causal, but neither
strictly nor delta causal. As a consequence, when we arrange the system
as shown in Figure 7.3(b), which follows the pattern of Figures 4.2 and
6.4, the composition function F is not delta causal. Therefore, we cannot
immediately apply the Banach fixed-point theorem to find the fixed point
of the system.
Suppose, however, that we cascade two instances of the function F, as
shown in Figure 7.3(c). This still represents the same system, but now the

E. A. Lee, Deterministic Concurrency

321

DISCRETE-EVENT SYSTEMS
composition function F2 is delta causal. We can now apply the Banach
fixed-point theorem (Theorem B.2) to find the fixed point of the system.
For simplicity, let s0 = λ be the empty signal (any signal will do, but the
empty signal is simplest). Also, for simplicity, let G = R+ , and let T be the
identity function. Then the sequence of iterates is:
s1 = F2 (s0 ) where E(s1 ) = {(0, 1), (1, 1)}
s2 = F2 (s1 ) where E(s2 ) = {(0, 1), (1, 1), (2, 1), (3, 1)}
..
.
sn = F2 (sn−1 ) where E(sn ) = {(0, 1), (1, 1), (2, 1), (3, 1), · · · , (2n − 2, 1), (2n − 1, 1)}
..
.
The limit of this sequence is the signal s with event set
E(s) = {(0, 1), (1, 1), (2, 1), (3, 1), · · · }.
This signal is the unique fixed point of F2 . It is the clock signal of Example
7.3, which has an event every one time unit.
This approach can be generalized.
Definition 7.9. (Cataldo et al., 2006) A discrete-event system endofunction F is eventually delta contracting if there exists an E ∈ N, E > 0, such that the composition FE
is delta contracting.
Fortunately, there is a very practical rule that ensures that a system is eventually
delta contracting. Informally, we need for every cycle formed by a composition
of causal components F1 , F2 , · · · , Fn to include at least one delta causal function.
Applying this rule, however, requires a bit more work, as illustrated by the
following example.
Example 7.11: Consider the composition in Figure 7.4(a), where F1 : S → S2
is causal but not delta causal. As before, the simple feedback construction
in Figure 7.4(b) does not immediately yield to application of the Banach
fixed point theorem because F is not a delta contraction.

322

E. A. Lee, Deterministic Concurrency

DISCRETE-EVENT SYSTEMS

Figure 7.4: Another composition that does not immediately lead to a delta causal
model.
Suppose, however, that the path from the input to the first output of F1 is
delta causal. That is, if the function F1 is decomposed into two functions
of the form F1,i : S → S for i ∈ {1, 2}, as shown in Figure 7.4(c), then F1,1
is delta causal, while F1,2 is only causal. This model is identical to that of
Figure 7.4(b), and it still does not provide a delta contraction.
However, if we now form F2 , as shown in Figure 7.4(d), it becomes immediately evident that F2 is a delta contraction. Every path from one of its inputs
to one of its outputs passes through a delta causal component.
Any function of the form F j : SK → SM can be similarly decomposed into M
distinct functions F j,i : SK → S, i ∈ {1, · · · , M}, to construct an identical model.

E. A. Lee, Deterministic Concurrency

323

DISCRETE-EVENT SYSTEMS
So now, the only requirement for constructing a delta contracting system is that
every cycle in the decomposed model contain at least one delta causal component.
Proposition 7.2. Consider a closed system composed of causal components
F1 , F2 , · · · , Fn , and let G be the dependency graph constructed using the decomposed
functions F j,i , j ∈ {1, · · · , n}, i ∈ {1, · · · M j }, where M j is the number of outputs of F j . In
the graph G, we have one node per subcomponent and an edge from F j,i to F j′ ,i′ whenever
the output of F j,i is connected to an input of F j′ ,i′ . If every directed cycle in G contains
at least one delta causal component, then the system is eventually delta contracting.
Moreover, FE is delta contracting for E = p + 1, where p is the number of components
on the longest path in G that contains no delta causal component.
Proof. Passing a signal difference through a component adds a delay to the
earliest time at which two signals differ: a causal component adds a delay of
at least 0, and a delta causal component F j,i with constant δ j,i adds a delay of
at least D j,i = − log2 δ j,i > 0 (with D j,i = ∞ when δ j,i = 0). Let D = min{D j,i :
F j,i is delta causal}, which is positive. Let G′ be the subgraph of G obtained by
deleting every delta causal component and its incident edges. Since every cycle
of G contains a delta causal component, G′ is acyclic. Hence, every directed walk
in G′ is a simple path (a path with no repeated nodes) with at most p nodes,
where p is the number of components on the longest path in G′ . (If G itself is
acyclic, no cycle contains any component and the same bound holds with p ≤ n.)
Now take any two signal tuples s, s′ ∈ SN and let τ be the earliest time at which
they differ, so d(s, s′ ) = 2−τ . Each application of F advances the dependence of
an output by one component, so a signal in FE (s) depends on s only through
directed walks j1 → j2 → · · · → jE of E successive components in G, and the
earliest time that signal can differ is at least τ plus the total delay accumulated
along the walk. If such a walk contained no delta causal component, it would
be a walk of E = p + 1 nodes in G′ ; but G′ is acyclic, so its walks are simple and
have at most p nodes, a contradiction. Hence, every such walk passes through at
least one delta causal component and accumulates delay at least D. Therefore,
the earliest time at which FE (s) and FE (s′ ) differ is at least τ + D, so
d(FE (s), FE (s′ )) ≤ 2−(τ+D) = 2−D d(s, s′ ).
Since 2−D < 1, the composition FE is delta contracting, and the system is eventually delta contracting.
□
324

E. A. Lee, Deterministic Concurrency

DISCRETE-EVENT SYSTEMS

Example 7.12: In Example 7.10, Figure 7.3(a), when we remove the delay component, we get a graph with just one node. The longest path in
this remaining graph has length p = 1, so the system is eventually delta
contracting with E = p + 1 = 2, just as we found in Example 7.10.
Example 7.13: In Example 7.11, Figure 7.4, when we remove the delay
subcomponent F1,1 , we get a graph with two nodes. Note, however, that
F2 , which has no outputs, is also a delta causal component (with δ = 0). So
we should remove it as well, leaving us with a graph with just one node.
The longest path in this remaining graph has length p = 1, so the system is
eventually delta contracting with E = p + 1 = 2, just as we found in Example
7.11.
Given an eventually delta contracting system, we can use the Banach fixed-point
theorem to find the fixed point of FE . Fortunately, this also gives us a fixed point
of the original system F.
Proposition 7.3. If F is eventually delta contracting with some E > 0, and s is the
unique fixed point of FE , then s is a fixed point of F.
Proof. We only need to consider E > 1. Because FE is delta contracting, by the
Banach fixed-point theorem (Theorem B.2), it has a unique fixed point s, where
FE (s) = s. Suppose that F(s) = s′ . We can now show that s′ = s. Note that
FE−1 (F(s)) = FE−1 (s′ ) = s. Now apply F to both sides to get,
F(FE−1 (s′ )) = F(s) = s′ ,
or
FE (s′ ) = s′ .
Since s is the unique fixed point of FE , it follows that s′ = s. Hence, s is a fixed
point of F.
□
With this proposition, we now have a constructive procedure to find the fixed
point of any eventually delta contracting system. We just form the composition
FE and apply the Banach fixed-point theorem to find the fixed point.
E. A. Lee, Deterministic Concurrency

325

DISCRETE-EVENT SYSTEMS

Figure 7.5: A system that is not eventually delta contracting and also not Zeno.
7.3.5

Zeno Behaviors

Note that having an eventually delta contracting system provides some protection
against Zeno behaviors, but not an assurance. A trivial example is a system with
one component with no inputs and one output, where the output is a Zeno signal.
This system is eventually delta contracting with E = 1, but it is also Zeno.
We might conjecture that if a system is not eventually delta contracting, then it
must be Zeno. But this is not the case, as shown in the following example.
Example 7.14: Consider the system shown in Figure 7.5, where F1 is defined
identically to the function F1 in Example 7.10. F1 is causal, but not strictly
causal or delta causal. Assume again that G = R+ and T is the identity
function.
Now define FA as follows: if the input signal s has the following event set:
E(s) = {(g1 , v1 ), (g2 , v2 ), (g3 , v3 ), · · · },
then the output signal FA (s) = s′ has the following event set:
E(s′ ) = {(g1 + 1/2, v1 ), (g2 + 1/3, v2 ), (g3 + 1/4, v3 ), · · · }.
In other words, the n-th input is delayed by 1/(n + 1) time units.
This system is not eventually delta contracting, but it is also not Zeno. There
are a finite number of events in any finite time, even though the number of
events per unit time grows without bound. A plot of the signal from time
0 to time 5 is shown in Figure 7.6.

326

E. A. Lee, Deterministic Concurrency

DISCRETE-EVENT SYSTEMS
Non-Zeno Signal
1.0
0.5
0.0
0.0

0.5

1.0

1.5

2.0

2.5

3.0

3.5

4.0

4.5

5.0

Figure 7.6: A plot of the signal from Example 7.14 from time 0 to time 5.

Figure 7.7: System discussed in sidebar on page 328 that will be Zeno if the Collatz
conjecture is false and non-Zeno if it is true.
It can be extraordinarily difficult to determine if a system is Zeno, as discussed in
the sidebar on page 328.
7.4

Generalized Ultrametric Semantics

Most but not all practical discrete-event systems can be modeled as eventually
delta contracting systems. But there are exceptions. The system in Example 7.14 is
not eventually delta contracting, but also not practically useful. Zeno systems are
also not eventually delta contracting and usually not practically useful. However,
in the next chapter, we will see a programming model that makes it easy to

Figure 7.8: A plot of the signal that will be Zeno if the Collatz conjecture is false.
E. A. Lee, Deterministic Concurrency

327

DISCRETE-EVENT SYSTEMS

Sidebar: Difficulty of Determining Zeno Behaviors
We give here an example, due to Ben Lickly, which illustrates intuitively why
it is difficult to determine whether a given DE model is Zeno. It depends
on an unsolved mathematical puzzle known as the Collatz conjecture. If this
conjecture is true, this system is discrete and non-Zeno, even though it is not
eventually delta contracting. If the conjecture is false, then this model defines a
Zeno signal where an infinite number of events occur in a finite time.
The structure of the model is shown in Figure 7.7. The tag set is G = R+ ,
the value set is V = N, and the timestamp function is T (g) = g. FC receives
a new positive integer once per time unit and begins a process of determining
whether this integer is a counterexample to the Collatz conjecture. In the plot
in Figure 7.8, the numbers start at 5 at time 0 and increase by 1 each time unit.
For each input event with value v, if v is even, then FC divides it by 2, otherwise
it multiplies it by 3 and adds 1. If the result is 1, then FC stops working with
this positive integer; it is not a counterexample to the Collatz conjecture, which
is that this process will always eventually reach 1. If the result is not 1, then FC
feeds the result back to itself via a delay component FD′ to repeat the calculation.
The FD′ component works as follows: Each value received on the input is
forwarded to the output at a later logical time. The delay applied to the n-th
event is 1/2n , where n counts the number of events received since (and including)
the most recent event whose logical time was an integer multiple of one time
unit. For example, with inputs starting at time 2:
• input at 2.000 s (n = 1) is delayed 0.500 s → emitted at 2.500 s
• input at 2.500 s (n = 2) is delayed 0.250 s → emitted at 2.750 s
• input at 2.750 s (n = 3) is delayed 0.125 s → emitted at 2.875 s · · ·
The output times therefore form a geometric series that asymptotically approaches the next integer time unit but never reaches it. If a fresh input does
arrive exactly on an integer-time-unit mark (typically because some other component scheduled an event there), the counter n restarts at 1.
As shown in Figure 7.8, for the first number 5 at time 0, the calculated numbers
are 16, 8, 4, 2, 1 (the last one not shown) at times 0.5, 0.75, 0.875, 0.9375, and
0.96875. If any counterexample is found, then an infinite number of events will
be circulated around the feedback loop before the next one-time-unit boundary.
328

E. A. Lee, Deterministic Concurrency

DISCRETE-EVENT SYSTEMS
construct useful programs that are not eventually delta contracting. Moreover,
that model uses superdense time, a tag system that does not map easily to nonnegative real numbers, a requirement for using the Cantor metric and the Banach
fixed-point theorem. Specifically, with superdense time, there is no injective order
preserving function T : G → R+ .
The principles we have shown so far in this chapter can be generalized to handle a
larger class of models. Using a different metric, it is possible to handle all systems
that are eventually strictly contracting, even Zeno systems. A constructive proce-

Sidebar: Lipschitz Continuous Functions in Metric Spaces
The fixed-point theorems used here bear a close resemblance to the fixed-point
theorems used in Chapters 4 and 6. As shown in Proposition B.5, a delta causal
component realizes a Lipschitz continuous function. Definition B.7 of continuity
is consistent with Definition A.9, where metric spaces replace CPOs. To see this,
use the notion of a Scott topology (see sidebar on page 183) and the topological
definition of the limit of a sequence of real numbers (see sidebar on page 182).
Consider a metric space (X, d). An open neighborhood around an x ∈ X is a
set of points given by
N(x, r) = {x′ ∈ X | d(x, x′ ) < r},
for some real number r (called the radius). For the Cantor metric with discreteevent signals, such an open neighborhood is the set of all signals that share a
common prefix. Specifically, for some signal s1 , N(s1 , r) is the set of signals that
are identical to s1 up to and including time τ = log2 (1/r).
Unlike the CPOs of Chapter 4, the set of discrete-event signals with the Cantor
metric forms a Hausdorff space. This means that given any two distinct signals
s1 and s2 , there are open neighborhoods U1 and U2 such that s1 ∈ U1 , s2 ∈ U2 , and
U1 ∩ U2 = ∅. Let r = d(s1 , s2 ) > 0 (since s1 , s2 ). Let x1 ∈ N(s1 , r) and x2 ∈ N(s2 , r).
We can now show that x1 , x2 , so N(s1 , r) and N(s2 , r) must be disjoint. To show
that x1 , x2 , observe that x1 is identical to s1 up to time τ, and x2 is identical to
s2 up to time τ. But since r = d(s1 , s2 ), τ = log2 (1/r), and s1 and s2 differ at time
τ, it follows that x1 , x2 . Note that this latter statement relies on the assumption
that the signals are discrete.

E. A. Lee, Deterministic Concurrency

329

DISCRETE-EVENT SYSTEMS
dure exists for finding the unique fixed point. The methods even extend beyond
discrete-event systems to include systems operating on non-discrete signals, such
as continuous-time systems, but we will not pursue those here.
7.4.1

A Generalized Distance Function

The Cantor metric maps the amount of time over which two signals are identical
into a non-negative real number. This requires first that there be a non-decreasing
function mapping the tag set G into a time value that is a real number. We can
instead work directly with the set of tags over which two signals are identical.
Recall that the set of signals in Definition 7.1 is the set of functions given by
S = (G → V ∪ {ϵ}),
where G is a totally ordered tag set, V is the value set, and ϵ is the absent value.
Definition 7.10. The generalized distance D(s1 , s2 ) between two signals s1 , s2 ∈ S is
the largest downset over which they are identical:
D(s1 , s2 ) = {g ∈ G | ∀ g′ ∈ G, g′ ≤ g =⇒ s1 (g′ ) = s2 (g′ )}.
A downset is a subset of a poset that contains all elements below each of its
elements. Hence, D(s1 , s2 ) is the set of tags over which s1 and s2 are identical,
stopping before the first tag where they differ. This generalized distance does not
require any mapping to real-valued time.
Let ∆D be the set of all downsets of G ordered by reverse set inclusion. That is,
for δ1 , δ2 ∈ ∆D ,
δ1 ≤ δ2 ⇐⇒ δ1 ⊇ δ2 .
Then ∆D is a pointed poset with bottom element ⊥∆D = G. The generalized
distance function D has the form D : S × S → ∆D .
Proposition 7.4. (S, D, ∆D ) is a generalized ultrametric space.

Proof. The first two properties of a generalized ultrametric distance function
are obvious. To show the third property, let s1 , s2 , s3 ∈ S be three signals. Let
330

E. A. Lee, Deterministic Concurrency

DISCRETE-EVENT SYSTEMS
D(s1 , s2 ) = δ1 and D(s2 , s3 ) = δ2 . The join of δ1 and δ2 , under the reverse set
inclusion order, is the intersection, δ1 ∨ δ2 = δ1 ∩ δ2 . For every tag in this
intersection, s1 is identical to s2 and s2 is identical to s3 . Hence, s1 is identical to
s3 for every tag in δ1 ∩ δ2 . Hence, D(s1 , s3 ) ≤ δ1 ∩ δ2 (they could be identical for
more tags outside this intersection). Therefore, D(s1 , s3 ) ≤ δ1 ∨ δ2 .
□

If the tag set G happens to be the non-negative reals, R+ , then it is easy to see that
if D(s1 , s2 ) ≤ D(s′1 , s′2 ), then d(s1 , s2 ) ≤ d(s′1 , s′2 ), where d is the Cantor metric. But
the reverse implication does not hold in general unless the signals are discreteevent signals. But even for discrete-event signals, the distance function Dis useful
because the tag set G can be any totally ordered set, including superdense time.
There is no need to map the tag set to real numbers.
7.4.2

Prefix Order and the Generalized Ultrametric Space

The set of signals S is a poset under a prefix order. This poset has interesting
connections to the generalized ultrametric space. The following definition will
prove useful:
Definition 7.11. The restriction of a signal s to a downset δ is the signal s ↾ δ defined
by



s(g) if g ∈ δ
(s ↾ δ)(g) = 

ϵ
otherwise
Definition 7.12. The prefix order on signals S is the relation ⊑ defined by
s1 ⊑ s2 ⇐⇒ ∃δ ∈ ∆D , s1 = s2 ↾ δ,
where ∆D is the set of all downsets of G, and s2 ↾ δ is the restriction of s2 to the downset
δ.
In other words, s1 is a prefix of s2 if it matches an initial segment of s2 . (S, ⊑) is
a pointed poset. The bottom element is the empty signal λ. Moreover, this poset
is a lower semilattice, meaning that any two signals have a unique greatest lower
bound.
E. A. Lee, Deterministic Concurrency

331

DISCRETE-EVENT SYSTEMS

Fixed Point

10
5
0

2

4

6

8

10

Figure 7.9: An example used to illustrate the Matsikoudis construction.
Definition 7.13. The longest common prefix or two signals s1 and s2 is the greatest
lower bound, or meet, of two signals s1 and s2 in the prefix order (S, ⊑). This greatest
lower bound is written s1 ⊓ s2 instead of s1 ∧ s2 to match ⊑ vs. ≤.
Once we have a poset, it might be tempting to consider monotonic functions
and use the Kleene fixed-point theorem to find the fixed point. However, many
useful discrete-event components are not monotonic. Nevertheless, a theory that
is more-or-less equivalent to the one developed previously in this chapter and is
based on the Kleene fixed-point theorem has been given by Liu and Lee (2008).
As with the theory using the Cantor metric, it deals with any system that can be
modeled as an eventually delta contracting system. But here, we are interested
in a more general theory that can handle all systems that are eventually strictly
contracting.
Example 7.15: Consider a system where the tag and value sets are the
natural numbers, G = V = N, and the function F is given by


1
if g ≥ 1 and s(g − 1) = ϵ,




F(s)(g) = 
1 + s(g − 1) if g ≥ 1 and s(g − 1) , ϵ,



ϵ
otherwise.
An implementation of this function in Ptolemy II (Ptolemaeus, 2014) is
shown in Figure 7.9, where it is put into a feedback loop to produce a fixed
point.

332

E. A. Lee, Deterministic Concurrency

DISCRETE-EVENT SYSTEMS
This function is not monotonic in the prefix order. For example, consider
two inputs s1 and s2 , where E(s1 ) = {(0, 0)} and E(s2 ) = {(0, 0), (1, 1)}. Then
s1 ⊑ s2 . But F(s1 ) is not a prefix of F(s2 ); they are instead given by the
following event sets:
E(F(s1 )) = {(1, 1), (2, 1), (3, 1), (4, 1), · · · }
E(F(s2 )) = {(1, 1), (2, 2), (3, 1), (4, 1), · · · }.
Consequently, we cannot use the Kleene procedure to find the fixed point
of F.
Example 7.16: The function F in Example 7.5 is also not monotonic in the
prefix order, despite being strictly causal. For a counterexample, consider
two signals s1 , s2 given by their graphs as follows
G(s1 ) = {(0, 0)}
G(s2 ) = {(0, 0), (0.1, 0)}.
The corresponding outputs are
G(F(s1 )) = {(1, 0)}
G(F(s2 )) = {(1, 0), (0.6, 0)}.
Clearly, s1 ⊑ s2 , but it is not the case that F(s1 ) ⊑ F(s2 ).
The prefix order and the generalized ultrametric work well together.
Proposition 7.5. For any s1 , s2 , s3 ∈ S,
D(s1 , s2 ) ≤ D(s1 , s3 ) =⇒ s1 ⊓ s3 ⊑ s1 ⊓ s2 .
Proof. D(s1 , s2 ) is the downset of tags over which s1 and s2 are identical. D(s1 , s3 )
is the downset of tags over which s1 and s3 are identical. D(s1 , s2 ) ≤ D(s1 , s3 ) uses
the reverse set inclusion order on downsets. Hence, D(s1 , s2 ) is a superset of
D(s1 , s3 ), which implies that the common prefix s1 ⊓ s3 is a prefix of the common
prefix s1 ⊓ s2 .
□

E. A. Lee, Deterministic Concurrency

333

DISCRETE-EVENT SYSTEMS
Proposition 7.6. For any s1 , s2 , s3 ∈ S,
D(s1 ⊓ s2 , s1 ⊓ s3 ) ≤ D(s2 , s3 ).
Proof. Let g ∈ D(s2 , s3 ). Then s2 and s3 agree on every g′ ≤ g. For any such g′ ,
s1 agrees with s2 up to g′ if and only if it agrees with s3 up to g′ , or equivalently,
g′ ∈ D(s1 , s2 ) ⇐⇒ g′ ∈ D(s1 , s3 ).
Hence, at each g′ ≤ g, the two restrictions s1 ↾ D(s1 , s2 ) and s1 ↾ D(s1 , s3 ) are
either both s1 (g′ ) or both ϵ, so they agree up to and including g. Thus, g ∈
D(s1 ⊓ s2 , s1 ⊓ s3 ), so
D(s2 , s3 ) ⊆ D(s1 ⊓ s2 , s1 ⊓ s3 ),
which under reverse set inclusion is the claim.

7.4.3

□

Completeness of the Generalized Ultrametric Space

The completeness of this space is important because we will be considering iterative evaluations of the system function F on this space, and we need to know that
the sequence of iterates converges to a fixed point. The notion of convergence
that we use here, however, is a little different from convergence in a metric space.
It is more like the topological notion (see sidebar on page 184). At each point in
the computation, we will have determined a prefix of the signals that ultimately
are the behavior of the system. Each prefix has events in a downset of the tag set
G, and the set of all signals with this prefix is a spherically closed ball, which is
similar to an open neighborhood in a metric space, except that it is closed rather
than open. Hence, as the prefix grows during the computation, we get a chain
of closed balls. To show completeness, we need to show that this chain has a
non-empty intersection, at which point we can use Theorem B.3 to conclude that
the system has a unique fixed point.
First notice that a spherically closed ball Bδ (s) of radius δ is the set of all signals s′
that share a common prefix with s over the downset of tags δ. Any one of these
signals in the ball can be used as the center of the ball. That is, if s′ ∈ Bδ (s), then
Bδ (s′ ) = Bδ (s). A chain of closed balls is a set {Bδi (si ) | i ∈ I} of spherically closed
334

E. A. Lee, Deterministic Concurrency

DISCRETE-EVENT SYSTEMS
balls, for some totally ordered index set I, such that for all i, j ∈ I, i ≤ j implies
Bδi (si ) ⊇ Bδ j (s j ). Each ball in the chain contains all balls with larger indices. Larger
indices therefore correspond to longer prefixes.
Clearly, (s ↾ δ) ∈ Bδ (s). Also, if Bδi (si ) ⊇ Bδ j (s j ), we have (s j ↾ δ j ) ∈ Bδi (si ). Hence,
because any member of a ball can be used as its center, Bδi (si ) = Bδi (s j ↾ δ j ). In
other words, the center of any ball Bδi (si ) can be any (s j ↾ δ j ) corresponding to a
later ball Bδ j (s j ) in the chain. This suggests that a signal s whose events consist
of all the events in the restrictions (s j ↾ δ j )—if such a signal exists and is in the
intersection of the balls—might be a fixed point.
Theorem 7.2. (S, D, ∆D ) is a spherically complete generalized ultrametric space.
Proof. (From Liu et al. (2006b), lemma 2.) Consider a chain of closed balls
{Bδi (si ) | i ∈ I}, where each si is a signal in S, each δi is a downset in ∆D , and I is a
totally ordered index set. Let
[
E(si ↾ δi ).
U=
i∈I

We assert that the signal s such that E(s) = U is a valid signal and is in each
ball Bδi (si ) in the chain. Hence, the intersection of the chain of closed balls is
non-empty.
To prove this assertion, we first show that U is a valid event set for a signal. This
means that for each (g, v), (g, v′ ) ∈ U, v = v′ . That is, the event set U is the graph
of a function s. We will then have to show that s is in each ball Bδi (si ) in the chain.
For the first part, towards a contradiction, suppose there exist (g, v), (g, v′ ) ∈ E
where v , v′ . Without loss of generality, suppose i, j ∈ I and i < j such that
si (g) = v and s j (g) = v′ . Because of the restrictions, it must be true that g ∈ δi , in
which case, because si and s j differ at g,
D(si , s j ) ≰ δi .
Hence, s j < Bδi (si ), which contradicts the assumption that Bδi (si ) ⊇ Bδ j (s j ). Consequently, the signal s such that E(s) = E is a valid signal.
We now show that s ∈ Bδi (si ) for all i ∈ I, or equivalently, that D(s, si ) ≤ δi . Toward
contradiction, suppose there is an i ∈ I such that D(s, si ) ≰ δi . Then there must
E. A. Lee, Deterministic Concurrency

335

DISCRETE-EVENT SYSTEMS
be a j ∈ I and g ∈ δi ∩ δ j such that si (g) , s j (g). It follows that D(si , s j ) ≰ δi
and D(s j , si ) ≰ δ j , in contradiction to the assumption that either Bδi (sT
i ) ⊇ Bδ j (s j )
or Bδ j (s j ) ⊇ Bδi (si ). Hence, D(s, si ) ≤ δi for all i ∈ I. Therefore, s ∈ i∈I Bδi (si ).
Consequently, the intersection of the chain of closed balls is non-empty, so the
space is spherically complete.
□

7.4.4

Fixed Points in the Generalized Ultrametric Space

Now that we have a spherically complete generalized ultrametric space (S, D, ∆D ),
it is trivial to generalize to consider N-tuples of signals.
Proposition 7.7. (SN , D, ∆D ) is a spherically complete generalized ultrametric space,
where D is the generalized distance function generalized to N-tuples of signals.
All of the above arguments generalize trivially to the case of N-tuples of signals.
We now again apply the usual construction of the system function F : SN → SN .
Analogous to the Banach fixed-point formulation, we can define contracting and
strictly contracting functions.
Definition 7.14. A contracting function F : SN → SN is one where for all s1 , s2 ∈
SN ,
D(F(s1 ), F(s2 )) ≤ D(s1 , s2 ),
where D is the generalized distance function. A strictly contracting function is one
where for all s1 , s2 ∈ SN where s1 , s2 ,
D(F(s1 ), F(s2 )) < D(s1 , s2 ).
By Theorem B.3, if F is strictly contracting, then F has a unique fixed point, which
establishes the following theorem:
Theorem 7.3. A closed system modeled by a strictly contracting function F : SN → SN
in the generalized ultrametric space (SN , D, ∆D ) has a unique fixed point.
As before, we can consider eventually strictly contracting functions.

336

E. A. Lee, Deterministic Concurrency

DISCRETE-EVENT SYSTEMS
Definition 7.15. An eventually strictly contracting function F : SN → SN is one
where there exists an E ∈ N, E > 0, such that the composition FE is strictly contracting.
Using the same reasoning as before, we can conclude that a system modeled by
an eventually strictly contracting function has a unique fixed point.
Moreover, Proposition 7.2 is easily generalized from delta causal components to
strictly causal components:
Proposition 7.8. Consider a closed system composed of causal components
F1 , F2 , · · · , Fn , and let G be the dependency graph constructed using the decomposed
functions F j,i , j ∈ {1, · · · , n}, i ∈ {1, · · · M j }, where M j is the number of outputs of F j . In
the graph G, we have one node per subcomponent and an edge from F j,i to F j′ ,i′ whenever
the output of F j,i is connected to an input of F j′ ,i′ . If every directed cycle in G contains at
least one strictly causal component, then the system is eventually strictly contracting.
Moreover, FE is strictly contracting for E = p + 1, where p is the number of components
on the longest path in G that contains no delta causal component.
The proof is the same as the proof of Proposition 7.2, with the only difference
being that we replace delta causal with strictly causal. We now have a simple test
for whether a system is eventually strictly contracting: if every directed cycle in
the dependency graph contains at least one strictly causal component, then the
system is eventually strictly contracting.
7.4.5

Constructive Procedure to Find the Fixed Point

Theorem B.3 does not provide a constructive procedure to find the fixed point.
A procedure for finding the fixed point is given by Matsikoudis and Lee (2015).
They combine the generalized ultrametric space with a poset based on the prefix
order.

E. A. Lee, Deterministic Concurrency

337

DISCRETE-EVENT SYSTEMS
Theorem 7.4. (Matsikoudis and Lee (2015)) For a closed system given by a strictly
contracting function F : SN → SN in the generalized ultrametric space (SN , D, ∆D ), F
has a unique fixed point that can be found by the following procedure: first, define the
function
G(s) = F(s) ⊓ F(F(s)).
Then, start with any s0 ∈ SN such that s0 ⊑ G(s0 ). Iterate G starting with s0 to get a
sequence s0 , s1 , s2 , · · · ,
si+1 = G(si ) = F(si ) ⊓ F(F(si )),

i ∈ N.

Let s be the least upper bound of the sequence. If s is a fixed point of F, we are done.
Otherwise, it will be true that s ⊑ G(s), so we can start over with s0 = s. Repeat this
procedure, getting a potentially transfinite sequence of least upper bounds. The least
upper bound of that sequence is the unique fixed point of F.
Our proof is adapted from Matsikoudis and Lee (2015). First, we need one
definition and some propositions that will be used in the proof.
Definition 7.16. A signal tuple s ∈ SN is a post-fixed point of F if s ⊑ F(s).
F
Throughout, G denotes the function G(s) = F(s) ⊓ F(F(s)), and we write C for
the least upper bound, when it exists, of a set C ⊆ SN under the prefix order ⊑.
Propositions 7.5 and 7.6 and the generalized ultrametric inequality of Proposition
7.4 were stated for signals in S, but, as noted above, they hold verbatim for signal
tuples in SN , with ⊓ and D taken componentwise. Recall also that a contracting
function satisfies D(F(s1 ), F(s2 )) ≤ D(s1 , s2 ), and a strictly contracting function
satisfies D(F(s1 ), F(s2 )) < D(s1 , s2 ) whenever s1 , s2 .
The first proposition records that G always produces a post-fixed point, and that
it advances every post-fixed point.
Proposition 7.9. Let F : SN → SN be a contracting function. Then for every s ∈ SN :
1. G(s) = F(s) ⊓ F(F(s)) is a post-fixed point of F; and
2. If s is a post-fixed point of F, then s ⊑ G(s); i.e., s is a post-fixed point of G.

338

E. A. Lee, Deterministic Concurrency

DISCRETE-EVENT SYSTEMS
Proof. Write a = F(s) and b = F(F(s)), so that b = F(a) and G(s) = a ⊓ b.
For part 1, since F is contracting, applied to the pair a ⊓ b and a,
D(F(G(s)), b) = D(F(a ⊓ b), F(a)) ≤ D(a ⊓ b, a) = D(a ⊓ b, a ⊓ a) ≤ D(b, a),
where the last inequality is Proposition 7.6 (with s1 = a, s2 = b, s3 = a). Hence
D(b, F(G(s))) ≤ D(b, a), and Proposition 7.5 (with s1 = b, s2 = F(G(s)), s3 = a) gives
G(s) = b ⊓ a ⊑ b ⊓ F(G(s)) ⊑ F(G(s)),
so G(s) is a post-fixed point of F.
For part 2, suppose s ⊑ F(s) = a, so that a ⊓ s = s. Since F is contracting,
D(a, b) = D(F(s), F(F(s))) ≤ D(s, F(s)) = D(a, s),
and Proposition 7.5 (with s1 = a, s2 = b, s3 = s) yields
s = a ⊓ s ⊑ a ⊓ b = G(s).

□

The next proposition shows that taking least upper bounds keeps us within the
post-fixed points, which is what allows the construction to continue past a limit.
Proposition 7.10. Let F : SN → SN be a contracting
function, and
F
Flet P be a set of
N
post-fixed points of F whose least upper bound P exists in S . Then P is a post-fixed
point of F.
Proof. Write u =

F

P, and let s ∈ P. Since F is contracting,
D(F(s), F(u)) ≤ D(s, u).

(7.3)

By Proposition 7.6 (with s1 = u, s2 = F(s), s3 = F(u)) and (7.3),
D(u ⊓ F(s), u ⊓ F(u)) ≤ D(F(s), F(u)) ≤ D(s, u).

(7.4)

Because s is a post-fixed point, F(s) ⊓ s = s, so by Proposition 7.6 (with s1 = F(s),
s2 = s, s3 = u),
D(s, u ⊓ F(s)) = D(F(s) ⊓ s, F(s) ⊓ u) ≤ D(s, u).
E. A. Lee, Deterministic Concurrency

(7.5)
339

DISCRETE-EVENT SYSTEMS

Applying the generalized ultrametric inequality to s, u ⊓ F(s), and u ⊓ F(u), and
using (7.4) and (7.5),
D(s, u ⊓ F(u)) ≤ D(s, u ⊓ F(s)) ∨ D(u ⊓ F(s), u ⊓ F(u)) ≤ D(s, u),
because the join (intersection of downsets) of two distances that are each less
than or equal to D(s, u) is again less than or equal to D(s, u). A second application
of the ultrametric inequality, to u, s, and u ⊓ F(u), gives
D(u, u ⊓ F(u)) ≤ D(u, s) ∨ D(s, u ⊓ F(u)) ≤ D(s, u) = D(u, s).
Hence, by Proposition 7.5 (with s1 = u, s2 = u ⊓ F(u), s3 = s), and using s ⊑ u,
s = u ⊓ s ⊑ u ⊓ (u ⊓ F(u)) = u ⊓ F(u).
As this
F holds for every s ∈ P, the tuple u ⊓ F(u) is an upper bound of P. Since
u = P is the least upper bound, u ⊑ u ⊓ F(u); combined with u ⊓ F(u) ⊑ u, this
gives u = u ⊓ F(u), that is, u ⊑ F(u). Thus u is a post-fixed point of F.
□
When F is strictly contracting, the fixed points of G are exactly the fixed points of
F, so it suffices to drive G to a fixed point.
Proposition 7.11. Let F : SN → SN be strictly contracting. Then s is a fixed point of
F if and only if s is a fixed point of G, where G(s) = F(s) ⊓ F(F(s)).
Proof. If F(s) = s, then F(F(s)) = F(s) = s, so G(s) = F(s) ⊓ F(F(s)) = s ⊓ s = s.
Conversely, suppose G(s) = s, that is, s = F(s) ⊓ F(F(s)). By Proposition 7.6 (with
s1 = F(s), s2 = F(F(s)), s3 = F(s)),
D(s, F(s)) = D(F(s) ⊓ F(F(s)), F(s) ⊓ F(s)) ≤ D(F(s), F(F(s))).

(7.6)

Suppose, toward a contradiction, that s , F(s). Then, applying strict contraction
to the distinct tuples s and F(s),
D(F(s), F(F(s))) < D(s, F(s)),
which together with (7.6) gives D(s, F(s)) ≤ D(F(s), F(F(s))) < D(s, F(s)), a contradiction. Hence F(s) = s.
□
340

E. A. Lee, Deterministic Concurrency

DISCRETE-EVENT SYSTEMS
Finally, we record that the limit stages of the construction are always defined,
because the prefix order on signal tuples has least upper bounds of chains.
F
Proposition 7.12. Every nonempty ⊑-chain C ⊆ SN has a least upper bound C, a
tuple of signals where each has the union of the events of the corresponding signals in C.
Proof. It suffices to argue componentwise, so take C to be a chain of signals
in S. Any two members of C are prefix-comparable, and hence agree over their
common prefix:
if s ⊑ s′ then s = s′ ↾ δ for the downset δ = D(s, s′ ). Therefore,
S
the union C of the event sets E(s) and E(s′ ) is single-valued, so it is the event
set of a valid signal u. Each s ∈ C satisfies s ⊑ u, and any upper bound of CFmust
contain every event of every s ∈ C, hence contains u as a prefix. Thus u = C.
□

Proof.
(of Theorem 7.4) Uniqueness of the fixed point is already given by
Theorem B.3; it remains to show that the stated procedure constructs it.
Choose a post-fixed point s0 of F to start; the empty signal tuple λ is one, since
λ ⊑ F(λ), and more generally G(ŝ) is a post-fixed point for every ŝ ∈ SN by
Proposition 7.9.1. Define a transfinite sequence (sα ) by
G
sα+1 = G(sα ) = F(sα ) ⊓ F(F(sα )),
sλ =
sβ for limit ordinals λ.
β<λ

The iteration over the finite ordinals produces the sequence s0 , s1 , s2 , · · · of the
theorem, and sω is the least upper bound of that sequence; the limit stages are
the “start over” steps.
We show by transfinite induction that, for every ordinal α, sα is a well-defined
post-fixed point of F and that sβ ⊑ sα whenever β ≤ α. The base case holds by
the choice of s0 . For a successor α + 1, the induction hypothesis makes sα a postfixed point, so sα ⊑ G(sα ) = sα+1 by Proposition 7.9.2, and sα+1 = G(sα ) is itself a
post-fixed point by Proposition 7.9.1; monotonicity follows from sα ⊑ sα+1 and
the induction hypothesis. For a limit ordinal λ, theF
induction hypothesis makes
{sβ | β < λ} a ⊑-chain of post-fixed points, so sλ = β<λ sβ exists by Proposition
7.12 and is a post-fixed point by Proposition 7.10; it is an upper bound of the
chain, so sβ ⊑ sλ for all β < λ.

E. A. Lee, Deterministic Concurrency

341

DISCRETE-EVENT SYSTEMS

The sequence (sα ) is therefore ⊑-nondecreasing. Because SN is a set, this sequence
cannot be strictly increasing through all the ordinals: a proper class of ordinals
cannot be injected into a set. Hence there are ordinals β < γ with sβ = sγ , and by
monotonicity sβ = sβ+1 , that is, G(sβ ) = sβ . So sβ is a fixed point of G, and since F
is strictly contracting, sβ is a fixed point of F by Proposition 7.11.
If sβ happens to be reached at a finite stage, or as the least upper bound s = sω
of the first ω iterates, we are done. Otherwise s = sω satisfies s ⊑ G(s) but
s , G(s), and the procedure continues from s0 = s, exactly as in the statement of
the theorem. In all cases the construction stabilizes at a fixed point of F, which by
uniqueness is the fixed point of F, and it is the least upper bound of the transfinite
sequence of iterates.
□

Theorem 7.4 gives a constructive procedure to find the fixed point of a strictly
contracting function, even if the fixed point includes Zeno signals and if the
function is not continuous in the prefix order. If F is continuous (and hence
monotonic), then G(s) = F(s), so the construction reduces to the Kleene procedure
(Proposition A.2). But as we will see in the next example, F is often not monotonic
(and hence not continuous).
It is straightforward to extend Theorem 7.4 to any eventually strictly contracting
function.
Corollary 7.1. Let F : SN → SN be eventually strictly contracting with some E > 0.
Then the Matsikoudis construction constructs the fixed point of FE and the resulting
fixed point is a fixed point of F.
Proof. That the Matsikoudis construction constructs the fixed point of FE is
straightforward. The proof that the resulting fixed point is a fixed point of F is
similar to the proof of Proposition 7.3.
□

Therefore, the theorem is very general, applicable to a wide range of systems.
Moreover, although the use of G(s) = F(s) ⊓ F(F(s)) may seem a bit mysterious, it
is actually quite intuitive. Each step of the construction gives an incremental step
342

E. A. Lee, Deterministic Concurrency

DISCRETE-EVENT SYSTEMS
towards the fixed point, adding a (typically) finite number of events to the prefix
of the final answer, as illustrated by the following example.
Example 7.17: Consider again the function F in Example 7.15 and Figure
7.9, which is not monotonic, so we cannot use the Kleene procedure to
find the fixed point of F. Instead, we use the Matsikoudis construction to
find the fixed point. The first step of the construction is shown in Figure
7.10. The initial signal is s0 = λ, the empty signal. The first iterate is
s1 = F(s0 ) ⊓ F(F(s0 )), the common prefix of F(s0 ) and F(F(s0 )), which are
given by:
E(F(s0 )) = {(1, 1), (2, 1), (3, 1), (4, 1), · · · }
E(F(F(s0 ))) = {(1, 1), (2, 2), (3, 2), (4, 2), · · · }.
The common prefix is given by the event set:
E(s1 ) = {(1, 1)},
as illustrated in Figure 7.10. Continuing, s2 = F(s1 ) ⊓ F(F(s1 )), s3 = F(s2 ) ⊓
F(F(s2 )), giving:
E(s2 ) = {(1, 1), (2, 2)},
E(s3 ) = {(1, 1), (2, 2), (3, 3)},
E(s4 ) = {(1, 1), (2, 2), (3, 3), (4, 4)},
..
.
The fixed point is the signal given by
E(s) = {(1, 1), (2, 2), (3, 3), (4, 4), · · · },
as shown in Figure 7.9. For this example, the construction converges in the
first infinite iteration. There is no Zeno behavior.

