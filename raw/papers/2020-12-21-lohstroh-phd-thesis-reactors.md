# Reactors: A Deterministic Model of Concurrent Computation for Reactive Systems (Marten Lohstroh, PhD thesis, UC Berkeley, UCB/EECS-2020-235)

> Source: https://www2.eecs.berkeley.edu/Pubs/TechRpts/2020/EECS-2020-235.pdf
> Collected: 2026-12-02
> Published: 2020-12-21

- Note: EXCERPT. Full text is ~390 KB. Kept: abstract; Ch. 1.1-1.4 (motivation, actor nondeterminism, achieving determinism, contributions, related work); Ch. 2.5-2.6 (formalization, dependency analysis); Ch. 3.8 (semantics, determinism argument); Ch. 6.1-6.3 (further work, applications, final remarks). Cut: front matter lists, Ch. 2.1-2.4, 2.7-2.8, 3.1-3.7, 4, 5, bibliography, appendix, index. Math is partly garbled by pdftotext.

[... excerpt: thesis lines 54-130 of the pdftotext output ...]

Abstract

Reactors: A Deterministic Model of Concurrent Computation
for Reactive Systems
by
Hendrik Marten Frank Lohstroh
Doctor of Philosophy in Computer Science
University of California, Berkeley
Professor Edward A. Lee, Chair
Actors have become widespread in programming languages and programming frameworks
focused on parallel and distributed computing. While actors provide a more disciplined
model for concurrency than threads, their interactions, if not constrained, admit nondeterminism. As a consequence, actor programs may exhibit unintended behaviors and are less
amenable to rigorous testing. The same problem exists in other dominant concurrency models, such as threads, shared-memory models, publish-subscribe systems, and service-oriented
architectures.
We propose “reactors,” a new model of concurrent computation that combines synchronousreactive principles with a sophisticated model of time to enable determinism while preserving
much of the style and performance of actors. Reactors promote modularity and allow for distributed execution. The relationship that reactors establish between events across timelines
allows for:
1. the construction of programs that react predictably to unpredictable external events;
2. the formulation of deadlines that grant control over timing; and
3. the preservation of a deterministic distributed execution semantics under quantifiable
assumptions.
We bring the deterministic concurrency and time-based semantics of reactors to the
world of mainstream programming languages through Lingua Franca (LF), a polyglot
coordination language with support (so far) for C, C++, Python, and TypeScript. In LF,
program logic is given in one or more of those target languages, enabling developers to use
familiar languages and integrate extensive libraries and legacy code.
The main contributions of this work consist of a formalization of reactors, the implementation of an efficient runtime system for the execution of reactors, and the design and
implementation of LF.

i

To Rusi and Luka.

ii

Contents
Contents

ii

List of Algorithms

iii

List of Figures

v

List of Code Listings

vii

List of Tables

ix

1 Introduction
1.1 Motivation . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . .
1.2 Background . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . .
1.3 Contributions . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . .
1.4 Related Work . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . .
1.5 Outline . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . .

1
1
4
11
12
17

2 Reactors
2.1 Ports, Hierarchy, and Actions . . . . . . . . . . . . . . . . . . . . . . . . . .
2.2 State Variables . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . .
2.3 Connections . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . .
2.4 Example: Drive-by-wire System . . . . . . . . . . . . . . . . . . . . . . . . .
2.5 Formalization . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . .
2.6 Dependency Analysis . . . . . . . . . . . . . . . . . . . . . . . . . . . . . . .

[... excerpt: thesis lines 550-1325 of the pdftotext output ...]

1.1

Motivation

While Alan Turing’s “computing machines” [210] remain the bedrock of modern-day computing, many of the tasks performed by computers today are not to compute in the ChurchTuring sense i.e., to produce a final result given some input. Rather, their purpose is to
maintain an ongoing interaction with their environment. This is the case for embedded software that runs in electronics like modems and television sets, but also for operating systems
that run servers, personal computers, and mobile devices, as well as for control software used
in avionics, aerospace, and automotive applications. This broad class of so-called reactive
systems [154] encompasses a substantial and growing portion of the computing systems we
surround ourselves with.
There are two important aspects of reactive systems that not a part of Turing’s model:
1. Concurrency; and
2. Time.
The work in this thesis incorporates these aspects as first-class concepts in “reactors,” a
deterministic model of concurrent computation for reactive systems. Before examining this
new model, we explore how nondeterminism arises in a strongly related model of concurrent
computation called actors. We also survey existing approaches to curbing nondeterminism
in actor systems, some of which has served as foundations for reactors.

Concurrency
Concurrency has been a central theme in computing ever since the development of operating
systems and computer networks that started in the early 1950s. Major work was done
1

CHAPTER 1. INTRODUCTION

2

in the late 70s by Hoare with his “communicating sequential processes” (CSP) [96] and
in the early 80s by Milner with his “calculus of communicating systems” (CCS) [164] and
Bergstra and Klop with their “algebra of communicating processes” (ACP) [22]. A later
incarnation of CCS (also developed by Milner) called the π-calculus [165] adds expressivity
by allowing configuration changes in the network between concurrent computations. Several
variants of the π-calculus have been developed over the following decades, such as the ambient
calculus [40] and join-calculus [72]. The focus of these process calculi and algebras is to enable
formal reasoning about equivalences between processes (e.g., using bisimulation). What all of
these models have in common is that they interpret concurrency as a matter of interleaving.
That is, a situation where processes take turns.
The idea of “taking turns,” however, presupposes some kind of arbitrator or centralized
controller, and in systems that are composed of a mixture of computational and physical
processes, an interleaving semantics fails to accurately describe the dynamics. After all,
physical processes cannot be paused and may not be atomic. It is for this reason that in
the field that studies cyber-physical systems (CPS) [125] an alternative approach to
modeling concurrency, in which behavior is not necessarily reducible to an interleaving of
processes, is often favored. This kind of model is also referred to as real concurrency [154]
or true concurrency [184]. The actor model, introduced by Hewitt, Bishop, and Steiger [95]
in the early 70s features real concurrency. Actors were given an operational semantics by
Greif [84], a denotational semantics by Clinger [48], and a transition semantics by Agha [1].
Loosely, actors are concurrent objects that communicate by sending each other messages.
Under this loose definition, an enormous number of actor programming languages and models
have been developed, although many are called by other names, including dataflow, process
networks, synchronous-reactive languages, and discrete-event systems, all of which we discuss
in more detail in Section 1.2. A narrower definition, originally developed by Hewitt and his
doctoral students [94, 2], appears in several popular software frameworks such as Scala
actors [87], Akka [185], CAF [45] and Ray [168], and programming languages, like Erlang [9]
and P [59]. Unlike various related dataflow models, the Hewitt actor model, as it is known,
is nondeterministic, meaning that given an initial state and a set of inputs, a program can
exhibit more than one behavior.
Actors are not alone in this. Most common software engineering approaches for expressing concurrent programs, including actors, but also threads [128], reactive programming [14],
publish-subscribe systems [160], and even single-threaded event loops [6], make it very difficult construct deterministic programs. This is in stark contract with Turing model’s of
sequential computation, in which all programs are deterministic. But without a deterministic execution semantics, concurrent software tends to become intractable to rigorously test,
let alone formally verify. We argue, therefore, that loss of determinism is a significant price
to pay.
Actors have much in common with objects—a paradigm focused on reducing code replication and increasing modularity via data encapsulation—but unlike objects, actors provide
a better model for concurrency than threads [128], the default model for objects. Indeed,
each actor is presumed to operate concurrently alongside other actors with which it may

CHAPTER 1. INTRODUCTION

3

exchange messages. Objects, in contrast, are often designed assuming a single thread of control, and retrofitting them to be “thread safe” is challenging and error prone. The inherent
concurrency of actors makes them ideal for programming reactive systems. However, the lack
of any guarantees with respect to the ordering of messages and the absence of a notion of
time make this model less useful for specifying systems in which repeatable behavior and/or
timely execution are important.
Extra machinery can be introduced for the formal specification and analysis of systems
composed of Hewitt actors. For instance, Real-time Maude [173], a timed rewriting logic
framework and temporal model checking tool, has been applied to actors [61]. Similarly,
the modeling language Rebeca performs analysis that uses a model checker to ensure that
nondeterminism allowed in the model does not lead to behaviors that violate timing requirements [106]. Alternatively, constraints can be placed on actors’ allowable behaviors so that
they adhere to a stricter rule set, satisfying desirable properties (e.g., deadlock freedom,
schedulability, bounded memory usage, and deterministic execution) by construction.

Time
Ren and Agha [183] have proposed giving actors a temporal semantics. As in our work, they
assume a sufficiently well synchronized common physical time base shared by all actors, and
they express timing requirements as constraints on message handling. Their work differs
from ours, however, in that they build off a standard actor language, thereby inheriting its
nondeterministic ordering of message handling, and they rely on separately imposing timing
constraints to control the order when needed. In contrast, we use logical timestamps to
define the order of message handling and ensure determinism.
Dataflow models are also closely related to the actor model. The (untimed) dataflow
model has also been extended with formal contracts [215] that allow guarantees, e.g., for
scheduling. There are timed models of dataflow [199], and even some structured approaches
to use timing semantics in dataflow to execute time-critical applications in cyber-physical
systems [80]. Fredlund et al. proposed timed extension of McErlang as a model checker
of timed Erlang programs [62]. In this extension, a new API is introduced to provide the
definition and manipulation of timestamps.
Even though many software applications are not particularly time sensitive, a semantic
notion of time and the use of measurements of the passing of physical time can be powerful
tools for achieving consistency in distributed systems [117, 223, 124]. Google’s Cloud Spanner [50], for example, uses timestamps derived from physical clocks to define the behavior
of a distributed database system; Spanner provides an existence proof that this technique
works at scale. Moreover, logical time, as used in synchronous languages [20], for example,
can provide a foundation for a deterministic semantics in concurrent programs.

CHAPTER 1. INTRODUCTION

4

Listing 1.1: Actor network that is deterministic under reasonable assumptions
1
2
3
4
5

actor X {
count = 1;

handler dbl () {
count *= 2;
}

6
handler inc ( arg ) {
7
count += arg ;
8
print count ;
9
}
10 }
11 actor Y {
12
13
14
15
16
17 }

1.2

handler main {
x = new X () ;
x . dbl () ;
x . inc (1) ;

}

Background

Let us examine the problem of nondeterminism in the actor model and what can be done
about it. We begin by illustrating the concern with a simple example, given in Listing 1.1.
It uses a pseudo-code syntax that is a mashup of several of the concrete languages mentioned
above. This code defines an actor class X that has a single integer state variable count that
is initialized to 1. It has two message handlers, named dbl() and inc(). When invoked,
these handlers will double and increment count, respectively.
The actor named Y with handler main creates an instance of X and sends it two messages,
dbl and inc. Note that although many actor languages make these look like remote procedure calls, presumably because such syntax is familiar to programmers, they are not remote
procedure calls. Lines 14 and 15 send messages and return immediately. The semantics of
actors is “send and forget,” a key feature that enables parallel and distributed execution.
The program in Listing 1.1 is deterministic under mild assumptions about message delivery and processing. First, we need to assume that messages are delivered reliably in the same
order that they are sent. Since dbl is sent before inc, actor x will execute handler dbl()
before handler inc(). Second, we need to assume that handlers are mutually exclusive.1
That is, once a handler begins executing, it executes to completion before any other handler
in the same actor begins executing. This assumption prevents a race condition between
Lines 4 and 7. Thus, in this program, Line 4 will execute before Line 7 and the printed
output will be 3.
1

This assumption can be relaxed by statically analyzing the code of the handlers and enforcing mutual
exclusion only between handlers that share state variables.

CHAPTER 1. INTRODUCTION

5

Listing 1.2: Modifications of the code in Listing 1.1 yielding a nondeterministic program
1
2
3
4
5

actor Y {
handler main {
x = new X () ;
z = new Relay () ;
z . rly ( x ) ;

6
x . inc (1) ;
7
}
8 }
9 actor Relay {
10
handler rly ( x ) {
11
x . dbl () ;
12
13 }

}

Consider now the seemingly minor elaboration shown in Listing 1.2. This program introduces a third actor class, Relay, which has a single handler rly that simply relays a
message, in this case dbl, to the actor x passed to it. This is about as close as one can get
to a “no op” in an actor-oriented program. It is an actor that, when it receives a message,
simply passes the message on. However, this innocent change has profound consequences.
The execution is no longer deterministic under any reasonable assumptions about message
delivery. The printed value could be either 2 or 3, depending on whether dbl() or inc() is
invoked first. (The final value of count will be 3 or 4.)
A similar example written in the concrete syntax of Ray [168] is shown in Listing 1.3.
Ray extends the metaphor of remote procedure calls by integrating futures [16] into the
language. In Ray, message handlers can return values. The semantics is still “send and
forget,” so when a message is sent, a “future” is returned. A future is a placeholder data
structure for the returned result. Execution can continue until returned result is actually
needed, at which point the sender of the message can call ray.get() on the future. The
call to ray.get() blocks until the result is actually received. Nevertheless, the program in
Listing 1.3 remains nondeterministic; it is capable of producing either 5 or 6 as a result. You
can easily verify this by inserting sleep() statements from Python’s time module to alter
the timing of the execution.
The blocking behavior of ray.get() provides a mechanism, one not available in any other
actor language that we know of, for controlling the execution of a network of actors. This
mechanism could be used, for example, to make the program in Listing 1.3 deterministic.
The test function could be replaced with the code in Listing 1.4. This code forces the
main actor to block until the result of the invocation of dbl() is received before sending the
inc message. This solution, however, requires a very savvy programmer and largely defeats
the purpose of the futures. We doubt that many Ray programs will be written with such
controls.

CHAPTER 1. INTRODUCTION

Listing 1.3: A nondeterministic actor network in the syntax of Ray
1
2
3
4
5
6
7
8
9
10
11
12

import ray
@ray . remote

class X () :
def __init__ ( self ) :
self . count = 1

def dbl ( self ) :

self . count *= 2

return self . count

def inc ( self , arg ) :

self . count += arg

return self . count
@ray . remote

13 class Relay () :
14
def rly ( self , x ) :
15
return ray . get ( x . dbl . remote () )
16
17 def test () :
18
x = X . remote ()
19
20
21
22
23
24
25
26

r = Relay . remote ()
f1 = r . rly . remote ( x )
f2 = x . inc . remote (1)
return ray . get ( f1 ) + ray . get ( f2 )
ray . init ()
result = test ()
print ( result )

Listing 1.4: Modifications of the program in Listing 1.3 to make it deterministic
1 def
2
3
4
5
6
7

test () :
x = X . remote ()
r = Relay . remote ()
f1 = r . rly . remote ( x )
part = ray . get ( f1 )
f2 = x . inc . remote (1)
return part + ray . get ( f2 )

6

CHAPTER 1. INTRODUCTION

7

This type of nondeterminism is endemic to the Hewitt actor model. Moreover, without
the blocking futures of Ray, it is difficult to change the program in Listing 1.2 to consistently
print 3. One way would be to modify class X so that it always invokes dbl() before inc(),
but this is a much more restrictive actor that may as well have only one message handler that
doubles the state and then increments it. Alternatively, we could set up another message
handler in X that tells it which handler to invoke first, but we would have to ensure that
messages to that handler are invoked before any other. Moreover, the semantics now becomes
complex. Should a message telling X to invoke dbl() first apply only to the next dbl message
or to all subsequent ones? What if two dbl messages arrive with no intervening inc message?
Since such a simple program results in unfixable nondeterminism, we can only conclude
that the Hewitt actor model should be used only in applications where determinism is not
required. While there are many such applications, even for those, we pay a price. The code
becomes much more difficult to test. Standard testing techniques are based on presenting
input test vectors and checking the behavior of the program against results known to be
good; in the face of nondeterminism, the entire set of known-good results may be difficult
to determine and too vast to enumerate.
To underscore the challenges that nondeterministic software poses to testability, we cite
Toyota’s unintended acceleration case. In the early 2000s, there were a number of serious
car accidents involving Toyota vehicles that appeared to suffer from unintended acceleration. The US Department of Transportation contracted NASA to study Toyota software
to determine whether software was capable of causing unintended acceleration. The NASA
study [171] was unable to find a “smoking gun,” but they concluded that the software was
“untestable” and that it was impossible to rule out the possibility of unintended acceleration [111]. The software used a style of design that tolerates a seemingly innocuous form
of nondeterminism. Specifically, many state variables, representing for example the most
recent readings from a sensor, were accessed unguarded by a multiplicity of threads. We
suspect that this style of design seemed reasonable to the software engineers because one
should always use the “most recent” value of a sensor. But the software becomes untestable
because, given any fixed set of inputs, the number of possible behaviors is vast.
Not all concurrent software is used in such safety-critical scenarios, of course, but all
software benefits from testability. The Toyota software did not use Hewitt actors, but many
Hewitt actor programs share a similar form of nondeterminism. Messages are handled in
order of arrival, so the state of an actor represents the effects of the “most recent” messages.
There exists a large body of prior work that can be framed as extensions of the Hewitt
actor model that yield a deterministic model of computation using any of various techniques,
some of which have a long history. These include various dataflow dialects, process networks,
synchronous-reactive models, and discrete-event models. We will explore these next.

CHAPTER 1. INTRODUCTION

8

Achieving Determinism
A system is deterministic2 if, given an initial state and a set of inputs, it has exactly one
possible behavior. For this definition to be useful, we have to define “state,” “inputs,” and
“behavior.” For example, if we include in our notion of “behavior” the timing of actions,
then no computer program in any modern programming language is deterministic. In our
discussion above, the actor programs have no inputs, the initial state is count = 1 in an
instance of actor X, and the “behavior” is the result printed. Timing is not part of the model
and therefore irrelevant to the definition of determinism.
Determinism is a property of a model, not a property of a physical realization of a
system [134]. A Turing machine, for example, provides a deterministic model of computation
that does not include timing. The “input” is a sequence of bits, and the “behavior” consists of
sequential transformations of that sequence. Any particular physical realization of a Turing
machine will have properties that are absent from Turing’s model, such as timing, but we
could construct a different model that did consider timing part of the “behavior.” Such a
model would be nondeterministic. Newtonian mechanics, to give another example, provides a
deterministic model of mechanical systems. The initial state of a system is the positions of its
parts, the “inputs” are forces, and the “behavior” is motion in a three-dimensional space over
a time continuum. Quantum mechanics, on the other hand, cannot predict the exact location
of a particle in space, only the probability of finding it at different locations [30]. Thus, if
“behavior” is motion (change of position over time), then the quantum mechanical model of
the system is not deterministic. The same physical system, therefore, is deterministic or not
depending on the model.
Determinism for Software
Whether a software system is deterministic, depends on our model of the software. A simple
model of a program defines initial state as the starting values of all variables, the inputs as
a static bit sequence (a binary number) available all at once at the start of execution, and
the output as a bit sequence produced all at once upon termination of the program. This is
the classic Church-Turing view of computation.
This classic model, however, has difficulty with many practical software systems. A web
server, for example, does not have inputs that can be defined as a binary number available
all at once at the start of execution. Nor does it terminate and produce a final output. An
alternative model for a web server defines its inputs as a (potentially unbounded) sequence
of binary numbers, and the “behavior” as sequence of binary numbers produced as outputs.
In this model, whether the web server is deterministic may be an important question.
2

Following Milner [166], some use the term determinacy to refer strictly to input/output relations that
are functions in the mathematical sense of the word, and determinism to include some notion of behavior
(such as a particular sequence to computational steps taken to yield a certain result). We use these terms
interchangeably.

CHAPTER 1. INTRODUCTION

9

In a concurrent or distributed software system, however, defining the inputs as a sequence
of binary numbers may be problematic. A distributed database, like Google Spanner [50], for
example, accepts inputs at a globally distributed collection of data centers. It is impossible
to tell whether a query arriving in Dallas arrives before or after a query arriving Seattle.3 In
Google Spanner, however, when a query comes in to a data center, it is assigned a numerical
timestamp. The “inputs” to the global database are defined as an unbounded collection of
timestamped queries, and the “behavior” is the set of responses to those queries. Under
this model, Spanner is deterministic. We emphasize that this is not an assertion about any
physical realization of Spanner, which could exhibit behaviors that deviate from the model
(if, for example, hardware failures undermine the assumptions of the model). It is the model
that is deterministic, not the physical realization.
Consider again the actor programs in Listing 1.2 and 1.3. If we wish for these programs
to be deterministic, we have to somehow constrain the order in which message handlers are
invoked. We have an intuitive expectation that dbl() should be invoked before inc(), but
that is not what the programs say. The programs, as written and as interpreted by modern
actor frameworks, do not specify the order in which these handlers should be invoked. Thus,
it will not be sufficient to simply improve the implementation of the actor framework. We
have to also change the model.
Coordination for Determinism
Let us focus on the actor network sketched in Listing 1.2. Since actor Y first sends a message
that has the eventual effect of doubling count of actor X and then sends a second message to
increment count of X, let us assume that it is the design intent that the doubling occur before
the incrementing. Any technique that ensures this ordering across concurrently executing
actors will require some coordination. There are many ways to accomplish this, many of
which date back several decades. Here, we will outline a few of them.
In 1974, Gilles Kahn showed that networks of asynchronously executing processes could
achieve deterministic computation and provided a mathematical model for such processes
(Scott-continuous functions over sequence domains) [103]. In 1977, Kahn and MacQueen
showed that a very simple execution policy using blocking reads guarantees such determinacy [104]. Using the Kahn-MacQueen principle, actor X in Listing 1.2 could be replaced
with X KPN (for Kahn Process Network), shown in Listing 1.5. Instead of separate message
handlers, a process in a KPN is a single threaded program that performs blocking reads on
inputs. The await calls in Listing 1.5 perform such blocking reads. That code ensures that
doubling count will occur before incrementing it even if actor Y sends its output messages
in opposite order.
This way of encoding the design intent, however, has some disadvantages. Suppose that
the Relay actor, instead of just relaying messages, filters them according to some condition,
3

Fundamentally, it is not only difficult to decide which query arrives first, it is impossible to even define
what this means. Under the theory of relativity, the ordering of geographically separated events depends on
the observer.

CHAPTER 1. INTRODUCTION

10

Listing 1.5: Variant of X in Listing 1.2 to encode design intent using blocking reads
1
2
3
4
5

actor X_KPN {
handler main {

6
7
8
9
10 }

count = 1;
await ( dbl ) ;
count *= 2;
arg = await ( inc ) ;
count += arg ;
print count ;
}

Listing 1.6: Modification of actor Relay in Listing 1.2 to filter messages
1

actor Relay {
handler rly ( X x ) {

2
3
4
5 }

if ( some condition ) { x . dbl () ; }
}

as shown in Listing 1.6. Now the X KPN will permanently block awaiting a dbl message. The
filtering logic would have to repeated in the X KPN actor, which would have to surround the
blocking read of dbl with a conditional. Moreover, the condition would have to be available
now to X KPN, making the Relay actor rather superfluous. Indeed, our experience building
KPN models is that conditionals tend to have to be replicated throughout a network of
connected actors, thereby compromising the modularity of the design.
Another family of techniques that are used to coordinate concurrent executions for determinism fall under the heading of dataflow and also date back to the 1970s [57, 170]. Modern
versions use carefully crafted notions of “firing rules” [129], which specify preconditions for
an actor to react to inputs. Actors can dynamically switch between firing rules governed
by some conditions, but once again the conditions need to be shared across components to
maintain coordination. One particularly elegant mechanism for governing such sharing is
scenario-aware dataflow, where a state machine governs the coordinated switching between
firing rules [205]. Although dataflow models are generally untimed, there have been some
efforts to augment them with limited temporal semantics [80]. Kahn process networks and
most dataflow models lack the notion of a message handler, something that appears in most
modern realizations of Hewitt actors. Although message handlers are merely a convenience,
for complex actors, they significantly simplify the design.
Another family of coordination techniques that can deliver deterministic execution uses
the synchronous-reactive (SR) principle [20]. Under this principle, actors (conceptually)
react simultaneously and instantaneously at each tick of a global (conceptual) clock. Like
Kahn networks, the underlying semantics is based on fixed points of monotonic functions on

CHAPTER 1. INTRODUCTION

11

a complete partial order [66] and determinism is assured. Unlike Kahn networks, however,
the global clock provides a form of temporal semantics. This proves valuable when designing
systems where time is important to the behavior of the system, as is the case with many
cyber-physical systems. Some generalizations include multiclock versions [24]. Many projects
have demonstrated that despite the semantic model of simultaneous and instantaneous execution, it is possible to implement such models in parallel and on distributed machines using
strategies generally called physically asynchronous, logically synchronous (PALS) [195].
A fourth alternative, and the one that is the focus of this thesis, is based on discreteevent (DE) systems, which have historically been used for simulation [221, 41], but can
also be used as a deterministic execution model for actors. DE is a generalization of SR,
where there is a quantitative measure of time elapsing between ticks of the global clock [132].
In DE models, every message sent between actors has a timestamp, which is a numerical
value, and all messages are processed in timestamp order. The underlying semantics of these
models is based on generalized ultrametric spaces rather than complete partial orders, but
this semantics similarly guarantees determinism [140].

1.3

Contributions

The main contributions of this work consist of:
1. a formalization of reactors—a deterministic model of concurrent computation for reactive systems;
2. the implementation of an efficient runtime system for the execution of reactors; and
3. the design and implementation of Lingua Franca (LF)—a polyglot coordination
language based on reactors.
These contributions are meant to enable a methodology for the design and implementation of
concurrent systems that are deterministic by default. Our approach strives for understandable concurrency, improved analyzability, and scalable testing. Central to our programming
model is a semantic notion of time that allows for the existence of multiple timelines and
makes an explicit distinction between logical time and physical time. We leverage this distinction to allow for the formulation of deadlines, as well as the injection of sporadic events
into a running system such that it is able to provide deterministic responses to external
stimuli. The relationship between logical time and physical time that reactors establish
can also be exploited to implement a fully distributed coordination scheme that preserves
determinacy under quantifiable assumptions.
We show that a runtime environment implemented in a language that support threads
can automatically exploit parallelism in reactor programs. We also demonstrate that it is
possible execute reactors under an earliest-deadline-first scheduling policy. Our preliminary
performance evaluation suggests that the determinism of reactors does not come at the cost
of a performance loss when compared to ordinary actors.

CHAPTER 1. INTRODUCTION

12

The explicit data dependencies of reactors allow for a “black box” coordination approach
which is the key enabler of the polyglot nature of LF Using LF, it is possible to integrate
reactors with legacy software and the extensive libraries that are an important factor in the
popularity of existing programming languages. LF is also capable of generating “federated”
programs which consist of reactors mapped to across hosts that communicate over a network.

1.4

Related Work

Actors
The work in this thesis is closely related to languages and frameworks that evolve around the
actor model [94, 2]. Actor based languages include Erlang [9], Scala actors [87], Salsa [212],
Rebeca [198], and P [58]. Noteworthy actor frameworks are Akka [185], Ray [168], and
CAF [45]. The flexibility of actors allows building systems that are scalable and resilient to
failures, but this comes at the cost of inherent nondeterminism, which poses challenges to
verify the correctness of actor systems. Rebeca provides a formalism and model checking
techniques for analyzing and verifying actor networks. While this can improve confidence
in a correct implementation, the programmer is still responsible for finding this correct
implementation. P goes a step further in that it also has an efficient runtime system and
compiler that generates code with reasonable performance. P now also has a verifier based
on the UCLID5 modeling and verification language [193].
The concept of “reactive isolates” [178] (coincidentally, later also called “reactors”) was
introduced to modularity combine different communication protocols inside the same actor
(realized in the Scala-based Reactors.IO framework [176]). A key difference with Hewitt
actors is that reactive isolates have separate channels for receiving messages from other
actors and internal event streams to compose reactions. Their channels are analogous to
our input ports. They have no analogy to our output ports, however. A channel in reactive
isolates is a direct reference to an isolate that other isolates can send messages to. Like classic
actors, reactive isolates do not feature a semantic notion of time, and their communication
is asynchronous with no guarantees on message arrival order.

Active Objects
Also related are a family of so-called “active object” languages [29], which approach the problem of concurrent execution by generalizing object-oriented programming with asynchronous
method calls and (sometimes) futures, techniques that allow for parallel and distributed execution. Ensuring determinacy, however, is not a priority, and even support for avoiding
the common pitfalls of threads [128] is sparse in some of these languages. Very recent
work by Henrio, Johnson, and Pun [91], studies the problem of active objects with guaranteed deterministic behavior, which they relate to the satisfaction of confluence properties
between execution steps. They propose a core language for active objects in which well-

CHAPTER 1. INTRODUCTION

13

typed programs exhibit deterministic behavior. However, there appears to be no concrete
programming language implementation that leverages these ideas yet.

Content-addressable Memory
The “generative communication” paradigm of Linda [81] aims to unify the notion of process
creation and data exchange by encapsulating them in the same operation—the creation of a
tuple—and carrying out the distribution of tasks and delivery of data in an abstract middleware layer. While this approach achieves a nice separation of concerns between computation
and coordination, it places the order in which events are observed beyond the programmer’s
control. As such, a shared memory model provides very little support to the programmer
for achieving determinism. Tuple space may be thought as a form of distributed shared
memory [167].

Synchronous Languages
The use of synchronous-reactive principles to deterministically coordinate concurrent software has a long history, with notable contributions like Reactive C [33], SL [34], SyncCharts [7], and ReactiveML [153]. A modern variant of SyncCharts, SCCharts [88], composes
finite state machines under a synchronous semantics. It has been recently augmented with a
semantic notion of time [188] based on the concept of dynamic ticks [213, 189]. Like reactors,
components can inform the scheduler at what logical time to trigger reactions.
Synchronous languages, such as Esterel [26], Lustre [86], and Signal [21], make an
abstract notion of time an essential part of the language. Signal and Multiclock Esterel
[24], explicitly support a multiplicity of abstract timelines. Signal supports asynchronous
actions and nondeterministic merging of signals. Some care is required when comparing our
work to these efforts, however. We use the term “clock” in a more classical way as something
that measures the passage of physical time. In the synchronous language use of the term
“clock,” a sequence of events sent from one reactor to another has an associated “clock,”
which is the sequence of tags associated with those events. Since these clocks can all be
different, LF supports at least the multiplicity of timelines like those in Multiclock Esterel.
A federated execution of LF also has the capability of decoupling logical time advance,
so despite our tags coming from a totally ordered set, LF achieves properties similar to
the polychrony of Signal. LF can even accomplish the nondeterminism of Signal by
using physical connections. Like LF, Signal can be used effectively to design distributed
systems [77]. A major difference, however, is that LF is a coordination language, with the
program logic expressed in a target language (C, C++, Python, or TypeScript), whereas
Signal is a complete standalone programming language.

CHAPTER 1. INTRODUCTION

14

Dataflow and Process Networks
The embedded systems community commonly uses variants of the actor model with deterministic semantics such as dataflow models [57, 27, 120] and process networks [103, 121].
The fixed graph topologies inherent to these models, enable improved static analysis and optimization [79], but the static topology also limits flexibility and the application’s capability
to react to external events.
Other works that follow a deterministic-by-construction approach but are more focussed
on parallel computing are LVars [115], FlowPools [177] and isolation types [37]. LVars ensure
determinism by allowing only monotonic writes and “threshold” reads that block until a lower
bound is reached. FlowPools are a data structure for composable deterministic parallel
dataflow computation through the use of functional programming abstractions. Isolation
types let programmers declare what data they wish to share between concurrently executing
tasks, and those tasks fork and join isolated revisions of the shared data.

Reactive Programming
Reactors have an overlap with the reactive programming paradigm. In reactive programming
language runtimes, programs are also internally represented by a dependency graph for the
purpose of automatically (re)computing parts of a program whenever values change. The
reactive programming community is mostly focussed on asynchronous, event-driven, and
interactive applications. Sometimes a framework or language is already called “reactive” if
it implements the observer pattern [78]. A wide range of reactive software technologies is
available [14] including programming frameworks like ReactiveX [161] and Reactors.IO [176]
as well as language-level constructs like event loops [207], futures [16], and promises [73]. All
synchronization in actor and reactive programming frameworks needs to be added explicitly
by the programmer. Futures are commonly used to avoid the explicit use of continuation
messages, which gives the “feel” of imperative code but does not prevent programming errors
due to nondeterminism. Finding such errors in reactive systems is particularly difficult [17,
148]. Even more problems arise if languages, frameworks and libraries do not enforce the
underlying model and invite the programmer to break its semantics [203].

Hardware Description Languages
Another family of languages that are related to LF are hardware description languages
(HDLs) such as Verilog [206] and VHDL [8], which can be used to model a digital system at
many levels of abstraction, ranging from the algorithmic level to the gate level. These concurrent programming languages follow both the dataflow and reactive programming paradigm.
They are mostly aimed at electronic design automation to describe digital and mixed-signal
systems such as field-programmable gate arrays and integrated circuits, but they can be used
as a general-purpose parallel programming language as well. Verilog is nondeterministic [64]

CHAPTER 1. INTRODUCTION

15

in ways that VHDL is not4 [150] as it updates its internal state and advances to the next tick
only after having handled all pending requests. Unlike reactors, the outputs of components
in VHDL often have to be manually brought into alignment with “delta cycles” (akin to microsteps in our superdense time model). This is because outputs are always produced with a
(microstep) delay in VHDL, whereas reactors can produce output logically instantaneously.
Also noteworthy are the guarded atomic actions of another HDL called Bluespec [11], which
bear resemblance to the reactions of reactors.

Frameworks for System-level Modeling
System-level modeling frameworks such as SystemC [135, 202], and the related SpecC [76]
are closely related to hardware description languages. Programs written in these using these
frameworks compile down to executable programs that implement a discrete-event model
much like reactors do. Where LF is intended for the coordination of software components in
deployed systems, the goal of these frameworks is to aid tasks like design space exploration
and performance modeling.

Modeling and Simulation Tools
A lot of valuable lessons learned in the Ptolemy project [179] and from related modeling
and simulation tools such as Simulink [52] and LabVIEW [28] have been reapplied in the
design of and implementation of reactors and LF. The influence that the Ptolemy project has
had on this work is difficult to overstate. There is a significant overlap between the reactor
model and the discrete-event domain in Ptolemy II, but there are important differences.
The most fundamental difference is that reactors are a departure from the actor abstract
semantics [209] that form the blueprint of all models of computation implemented in Ptolemy
II. Where a Ptolemy actor has a single “fire” function, reactors can have multiple reactions,
some, all, or none of which could execute at any given logical time (depending on which
triggers are present). Reactors and Ptolemy actors share the notion of ports, but the notion
of actions (and their physical or logical “origin” that lets their events be linked to either a
physical or logical timeline) are unique to reactors. The focus of reactors is on performance
and interaction with the physical world, whereas Ptolemy is aimed at the modeling and
simulation of cyber-physical systems.

Accessors
Reactors could be viewed as a continuation of the work on accessors [119, 36], which are
actors that interface asynchronous atomic callbacks through a deterministic coordination
layer based on discrete events [145]. Reactors can fulfill the same role as accessors and
4

Strict determinism was lost with the ’93 revision of the VHDL standard, which introduced shared global
variables [98].

CHAPTER 1. INTRODUCTION

16

serve as proxies for remote services, sensors, or actuators. The reactor model’s notion of
actions and reactions resolves an awkwardness that exists in accessors due the fact that their
functionality is broken down in a set of distinct handlers even though they still have a single
“fire” function that causes all handlers to be invoked when the component fires, making
it difficult to schedule the execution of a specific handler. Accessors also feature runtime
mutations, but the dynamic substitution mechanism only takes into account whether the port
types match, not whether the modification could introduce causality loops, for example. In
[102], accessors were augmented with labeled logical clock domains (LLCDs), which allow
asynchronous events to be scheduled relative to the last-known time in a particular clock
domain. In reactors, this would be synonymous with asynchronously scheduling an event on
a logical action, which we explicitly prohibit as this could cause logical time to lag arbitrarily
far behind of physical time, or allow attempts to schedule events in the past with respect
to the current logical time. In a federated reactor program such behavior could also lead to
one federate blocking the advancement of logical time in other federates.

Real-Time Languages
Time naturally plays an essential role in application design for real-time systems [201, 112].
Many languages such as Real-Time Euclid [110], Ada [38], or Real-time Java [208, 214] provide support for modeling temporal as well as behavioral application aspects. Commonly,
such languages focus on time-predictability and are often limited to specifying schedules of
periodic tasks, whereas the primary focus of LF is coordination based deterministic coordination of periodic as well as sporadic tasks. Ada is one of the few languages other than
C that have seen a considerable degree of adoption in avionics, air traffic control, railways,
banking, military and space technology [70]. Another notable exception is the synchronous
language SCADE [23]. Ada’s tasking system is based on an event-driven scheduling model,
but unlike that of reactors, it is nondeterministic [15]. While LF has potential as a language
for designing hard real-time properties, we consider this a secondary goal.
Like LF, Timed C [172] has a logical time that does not elapse during the execution of
a function (except at explicit “timing points”). Moreover, like LF, priorities are inferred
from timing information in the program. The deadlines of LF are all “soft deadlines” in the
terminology of Timed C, meaning that the tasks are run to completion even if they will lead
to a deadline violation. It would be useful further work to realize the “firm deadlines” of
Timed C, but these require the use of low-level C primitives setjmp and longjmp, and it is
not clear that it is possible to provide these in our polyglot approach.
Giotto [92] provides an abstract programming model for the implementation of embedded control systems with hard real-time constraints. In Giotto, platform-independent concerns (functionality and timing) are separated from platform-dependent ones (mapping and
scheduling). Unlike LF, Giotto is a purely task-based model. It is augmented with modes,
which allows for more flexibility, but it is not equipped with the ability to handle sporadic
events, which reactors are able to do via physical actions.

CHAPTER 1. INTRODUCTION

17

The logical execution time (LET) paradigm [108], where logical time delays are used to
“mask” physical delays in the system so that all delays are predictable and exact, is fully
compatible with reactors.

Verification of Timing Properties
One of the distinguishing features of reactors is its model of time. There exist formalisms that
also embrace a multiplicity of time lines in parallel and distributed systems. The MARTE
profile of UML, and its Time Model and CCSL (Clock Constraint Specification Language)
[152] specify constraints among instants in a multiplicity of clocks. TimeSquare analyzes
systems of constraints in CCSL [56]. CCSL can be used for embedded systems with distinct
clocking mechanisms [174]. (such as time-driven combined with crankshaft-rotation driven).
TESL (Tagged Events Specification Language), which is based in part on CCSL, like LF,
uses explicit tags and ensures determinism [31]. Neither TESL nor CCSL is a programming
language, but rather a language for modeling timing relationships. They could prove useful
for analyzing LF programs.

1.5

[... excerpt: thesis lines 1645-2860 of the pdftotext output ...]

2.5

Formalization

In this section we formalize the concept of reactors and specify their behavior as it is guided
algorithmically by the runtime environment that performs their execution. The provided
algorithms ought to be interpreted as an abstract reference implementation, and, as such,
delineate the dynamic semantics of reactors. For readers who prefer to read programming
language syntax and code examples over mathematical notation, it may be advisable to skip
over this material and continue reading at the start of Chapter 3. Specific parts of the
formalization that offer clarification of aspects not fully covered in the remaining chapters
will be referred back to, making it easy to consult them whenever a more formal explanation
is preferable. Appendix A also provides a summary of our model as a quick reference for
looking up the meaning of symbols we use in our notation.
Some central concepts we will introduce are described by lists of elements. In order to
simplify notation, we will use the symbol for the element of a list to also denote a function
that maps the list to the element corresponding to that symbol. For example, if x = (a, b),
we reuse the symbols a and b to be functions that map x to its elements a and b, respectively.
Thus, we will commonly use the notation a(x), where x is a list, and a is the symbol of one
of the elements in that list.
First, we need to introduce some notation. Let Σ be a set. We refer to the elements of Σ
as identifiers. We will use identifiers to uniquely refer to various objects to be introduced.
There is no need to further define the structure of identifiers.
Let V be a set, which we refer to as the set of values. This set represents the data
values exchanged between or within reactors. Similarly, we do not assume any structure in

CHAPTER 2. REACTORS

24

the values, i.e., reactors are untyped. We define one distinguished element in the value set:
ε ∈ V is called the absent value.

Notions of Time
Reactors use a superdense model of time [133, 151]. In this model, a time instant is
represented by a tag [123]. A tag is denoted by a pair, of which the first element is a
time value—an integer representation of time in some predefined unit (e.g., milliseconds or
nanoseconds)—and the second element denotes a microstep index. Formally, the set of tags
G = T × N, where T is order-isomorphic with the natural numbers and N is the set of
non-negative integers. Two tags are equal if and only if both their time value and microstep
index are equal. We define a total order on G lexicographically: if (t, m), (t0 , m0 ) ∈ G, we
say that (t, m) < (t0 , m0 ) if and only if (t < t0 ) ∨ (t = t0 ∧ m < m0 ) . G has an addition operation that operates element-wise. Using an integer representation for time ensures that
addition is associative [51], which is not normally the case when using floating-point representations1 . Given a tag g = (t, m), we can extract the time value and the microstep using
the conventional projection operator π, where π1 (g) = t and π2 (g) = m.
Definition 1 (Logical time). Logical time is a monotonically increasing sequence of tags
of the form g = (t, m), where t is referred to as the time value and to m as the microstep
index.
Remark 1 (Time units). The time values of logical time and physical time must be given
in some unit of measurement. In order to meaningfully relate two time values, their units
must be the same. Whenever we omit units in expressions that relate time values, we simply
assume the units match. Microstep indices, on the other hand, are unitless.
While we use logical time to track the progress our computation, we use physical time
to understand the order of events observed in the physical world and order these events
with respect to events on our logical timeline. We assume a background Newtonian time
τ ∈ R, but in our notation we will only refer to time values T ∈ T that represent imperfect
measurements of it. We use the same set for time values drawn from physical clocks as the
time values that originate from logical clocks because we are interested in cyber-physical
systems, which conjoin the dynamics of the physical world with that of the software. This
allows us to take the current physical time T and place it on our logical timeline by converting
it to a tag g = (T, 0). Likewise, we can take a tag g = (t, m) and compare its time value
π1 (g) to T .
Definition 2 (Physical time). Physical time refers to a time value T ∈ T that is obtained
from a clock on the execution platform.
1
Recent work by Ahrens, Demmel, and Nguyen [4] describes a method that achieves reproducible summation independent of summation order using only standard floating-point operations, but at a 7x performance
cost. New floating-point operations described in the IEEE Floating Point Standard-2019 [97] can be used to
reduce the cost of their algorithm.

CHAPTER 2. REACTORS

25

Tagged Events
Definition 3 (Event). An event e is defined as a list e = (a, v, g), where a ∈ Σ is called
the event’s action, v ∈ V its value, and g ∈ G the tag. Events inherit an order from their
tags. If e and e0 are events, we say that e < e0 if and only if g(e) < g(e0 ). Finally, e and e0
are logically simultaneous if and only if g(e) = g(e0 ).
Given an action a, we define T (a) to identify the reactions that are triggered by a (see
Table 2.1).
Events
Event instance
Event action
Event value
Event tag
Triggered reactions

e = (a, v, g)
a∈A
v∈V
g∈G
T (a) = {n ∈ N (C(a)) | a ∈ T (n)}

Table 2.1: A formal model of events.

Reactors
We now proceed to define reactors.
Definition 4 (Reactor). A reactor r is a list r = (I, O, A, S, N , M, R, P, {•, }), where
1. I ⊆ Σ is a set of inputs,
2. O ⊆ Σ × V a set of outputs,
3. A × V a set of actions,
4. S ⊆ Σ × V a set of state variables,
5. N a set of reactions,
6. M ⊆ N a set of mutations,
7. R a set of contained reactors,
8. P : N → P the priority function, and
9. {•, } distinguished triggers called startup and shutdown, respectively.
Given two reactors r and r0 , the sets I(r), O(r), A(r), S(r), I(r0 ), O(r0 ), A(r0 ), and
S(r0 ) are all pairwise disjoint. Similarly, the sets R(r) and R(r0 ) are disjoint, and so are
the sets N (r) and N (r0 ) and M(r) and M(r0 ).

CHAPTER 2. REACTORS

26

While input ports, output ports, and state simply bind identifiers to values, actions
are more elaborate because they need to provide the runtime scheduler with additional
information.
The reactor tuple distinguishes between reactions and mutations which are a subset of
reactions that are capable of changing the internal structure (i.e., the contents of R and N ) of
the containing reactor. Because such structural changes have further-reaching consequences
than the mere triggering of reactions, additional dependencies are implied by mutations (see
Section 2.6).
Reactors can contain other reactors, which are listed in reactor set R. We use the
following definition to navigate the hierarchy of a reactor.
Definition 5 (Container function). The container function C maps a reactor r to the
reactor which contains it. The function returns > (pronounced “top”) if no reactor contains
r. Since the sets R(r), R(r0 ) are disjoint for r 6= r0 , C is well-defined. Let r be a reactor. If
C(r) = >, we say that r is top-level. We also define the container function for reactions:
let n be a reaction; then C(n) yields the reactor r such that n ∈ N (r). The same applies to
mutations. Finally, we define the container function for inputs, outputs, and actions: let i,
o, and a be an input, output, and action, respectively, of three reactors r, r0 , and r00 . Then
C(i) = r if and only if i ∈ I(r), C(o) = r0 if and only if o ∈ O(r0 ), and C(a) = r00 if and
only if a ∈ A(r00 ). Similarly, the function C is well-defined here since all the relevant sets
are pairwise disjoint for two distinct reactors.
Remark 2 (Hierarchy). We define an atomic reactor as above, with an empty contained
reactor set R. We call these degree-0 reactors. Then, for n ≥ 1 we define a reactor of degree
n as a reactor with a set R of reactors of degree at most n − 1. Moreover, the reactor set of
a degree-n reactor contains at least one reactor of degree n − 1.
Using P, the reactor imposes an order on its constituent reactions to serialize the execution of simultaneously triggered reactions. It does this by mapping all contained reactors R
to P, which is defined as follows.
Definition 6 (Priority set). Let Z be the set of integer numbers, Z+ the set of integers larger
than zero, Z− the set of integers smaller than zero, and ∗ a symbol which is not an integer.
The priority set, P, is given by P = Z− ∪ Z+ ∪ {∗}. The set P is a partial order given by
the order in Z extended with ∗ ≤ ∗ and p < ∗ for all p ∈ Z− .
The use of ∗ is to allow particular reactions of the same reactor to be executed in parallel
if is statically known that they do not touch the reactor’s state.
Remark 3 (Connections). Notice that connections are not modeled explicitly in this formalization. Instead, we represent connections with reactions whose only purpose is to relay
the value from one port to another. These so-called relay reactions are assigned the priority ∗, meaning they can execute concurrently with other reactions in the containing reactor.
To preserve determinacy, it must be checked that if there exist two or more reactions that

CHAPTER 2. REACTORS

27

Reactors
Reactor instance
Set of input ports for r
Set of output ports for r
Set of actions for r
Set of state variables for r
Set of reactions contained in r
Set of mutations contained in r
Set of contained reactors of r
Priority function
Startup trigger for r
Shutdown trigger for r
Reactor containing reactor r

r = (I, O, A, S, N , M, R, P, {•, }) ∈ R
I(r) ⊆ {p ∈ P | C(p) = r}
O(r) ⊆ {p ∈ P | C(p) = r}
A(r) ⊆ {a ∈ A | C(a) = r}
S(r) ⊆ Σ × V
N (r) ⊆ {n ∈ N | C(n) = r}
M(r) ⊆ N (r)
R(r) ⊆ {r0 ∈ R | C(r0 ) = r}
P(r) : N (r) → P
•(r)
(r)
C(r) ⊆ R

Table 2.2: A formal model of reactors.
share a particular port p among their effects, those reactions must be strictly well-ordered in
P, i.e., ∀n, n0 ∈ D∨ (p) . C(n) = C(n0 ) ∧ n 6= n0 =⇒ P(n) < P(n0 ) ∨ P(n0 ) < P(n). It
should be emphasized that this choice was made merely to simplify the formalization. Any
concrete runtime implementation could avoid this level of indirection and set the value of
downstream ports directly.
Finally, each reactor has two reserved triggers: • and  which are used to signal the
starting up or shutting down of the reactor, respectively. While these can be used to trigger
reactions, the reaction code cannot schedule them. They can be seen as “hooks” for executing
code at the beginning or end of a reactor’s life cycle.

Ports
Definition 7 (Port). A port is defined as p = (p, v), where
1. p ∈ Σ is the port identifier; and
2. v ∈ V is the port value;
We will find it convenient to have auxiliary functions that return the reactions which have
a given port as one of their sources (which include triggers), and the reactions which have
a given port as their effect. To this end, we define the maps N (i) and N ∨ (p), respectively.
Their definition is shown in Table 2.3.

CHAPTER 2. REACTORS

28

Ports
Port instance
Port identifier
Port value

p = (x, v) ∈ P
x∈Σ
v∈V n


Reactions with p as an effect

o


S
p
∈
D(n)
N (p) = n ∈
N
(r)
∪
N
(C(p))
r∈R(C(p))
o
n
S


∨
p ∈ D∨ (n)
N (p) = n ∈
r∈R(C(p)) N (r) ∪ N (C(p))

Reactor containing p

C(p) ⊆ R

Reactions with p as a source

Table 2.3: A formal model of ports.

Actions
Definition 8 (Action). An action is defined as a = (x, v, o, d, s, p), where
1. x ∈ Σ is the action identifier;
2. v ∈ V is the action value;
3. o ∈ O is the action origin, which specifies whether events on this action are to be
scheduled relative to logical time or relative to physical time;
4. d ∈ {t ∈ T | t ≥ 0} is the minimum delay of an event scheduled on this action with
respect to the last-processed tag;
5. s ∈ {t ∈ T | t ≥ 0} ∪ ⊥ is the minimum spacing between any two events that are
subsequently scheduled on this action, or ⊥ if no constraint applies; and
6. p ∈ P is the spacing violation policy of the action, which determines how violations
of the minimum spacing requirement are handled.

Action Origin
When an event is being scheduled on an action, this event will have a tag that is computed
based on the minimum delay d, possibly an additional delay, and the current logical time
or the current physical time, depending on whether the action’s origin is logical or physical,
respectively. An action a for which o(a) = Logical is called a logical action; a physical
action, on the other hand, is an action a for which o(a) = Logical.
Definition 9 (Origins).
O = {Logical, Physical}

CHAPTER 2. REACTORS

29

While this logic is detailed in Algorithm 2 in Section 2.5, the intent behind distinguishing
logical and physical actions is that logical actions must only be scheduled during reactions,
at well-defined logical time instants, whereas physical actions can be scheduled at any time,
asynchronously (from another thread of execution), in response to something happening in
the physical world. After all, there is no well-defined current logical time outside of the
context of a reaction. Hence, for physical actions, not only the value of the event is an input
to the system, but so is be the timestamp that will determine its tag.
The subtle interaction between logical and physical time in the reactor model can be
understood as establishing an interface between inherently asynchronous and nondeterministic concurrent tasks on the one hand (e.g., a sensor that monitors a physical process) and
deterministic computational tasks that benefit from testability and could require precise and
predictable timing on the other (e.g., to drive an actuator to influence said physical process).
Rather than superimposing a deterministic world view on things that are inherently unpredictable, or, rejecting determinism entirely (and fundamentally compromising testability),
reactors provide a model of computation that that reconciles these disparate views.
Event Spacing
In order to prevent overwhelming the runtime environment by inundating with events, actions
can be parameterized with a constraint on the volume of events that can be scheduled per a
given time interval. Having such constraint is critical for enabling schedulability analysis in
the face of sporadic events.
Definition 10 (Minimum event spacing). We define the minimum spacing of an action
a, denoted as s(a), to be the non-negative minimum distance between the tags of any two
subsequently scheduled events on a. If s(a) = 0 then the minimum distance is one microstep.
If a minimum spacing has been specified (i.e., it is not ⊥), then a policy determines how
violations if the spacing requirement are handled. For instance, a broken sensor or unforeseen
circumstance in the physical part of a cyber-physical system could cause a flood of events to
be scheduled. The policy then specifies how the runtime system has to cope with this.
Definition 11 (Spacing violation policies). We define the spacing violation policy of an
action a, p(a) ∈ P, where
P = {Defer, Drop, Replace}.

The exact meaning of these policies is clarified in Algorithm 2, but they can be summarized as follows:
• Drop: Ignore the scheduling request;
• Replace: Attempt to update the previously scheduled event if it has not been handled
yet; defer the event otherwise; and

CHAPTER 2. REACTORS

30

• Defer: Schedule the event, but adjust its tag so that it satisfies the minimum spacing
requirement.
Actions
Action instance
Action identifier
Action value
Action origin
Minimum delay
Minimum spacing
Spacing violation policy
Last scheduled event
Reactor containing a

a = (x, v, o, d, s, p) ∈ A
x∈Σ
v∈V
o ∈ {Logical, Physical}
d ∈ {t ∈ T | t ≥ 0}
s ∈ {t ∈ T | t ≥ 0} ∪ ⊥
p ∈ {Defer, Drop, Replace}
L(a) ⊆ ({a} × V × G) ∪ ⊥
C(a) ⊆ R

Table 2.4: A formal model of actions.
In order to enforce a minimum spacing between scheduled events, some bookkeeping is
required. For this, we introduce the following function that maps a given action to the last
event that has been scheduled on that action, or ⊥ if there is no such event:
L(a) ⊆ ({a} × V × G) ∪ ⊥.

Reactions
Definition 12 (Reaction). A reaction n is defined as n = (D, T , B, D∨ , H, ∆, B∆ ), where
S
1. D ⊆ I(C(n)) ∪ r∈R(C(n)) O(r) is a set of sources, ports whose value the reaction may
read;
2. T ⊆ D ∪ A(C(n)) ∪ {•, } is a set of triggers, whose presence cause the execution of
the reaction;
3. B is the body of the reaction (i.e., the code that runs when the reaction executes);
S
4. D∨ ⊆ O(C(n)) ∪ r∈R(C(n)) I(r) is the set of effects, ports whose value the reaction
may write;
5. H ⊆ A(C(n)) is the set of schedulable actions, actions for which n can generate
events;
6. ∆ ∈ {t ∈ T | t ≥ 0} ∪ ⊥ is a deadline that, if not ⊥, imposes a bound on the extent to
which logical time is allowed to lag behind physical time when the reaction is triggered
and ready to execute; and

CHAPTER 2. REACTORS

31

7. B∆ is the body of a deadline miss handler, which is an alternative reaction body to
be executed when the deadline has been violated.
Reactions
n = (D, T , B, D∨ , H,
S∆, B∆ ) ∈ N 
D(n) ⊆ I(C(n)) ∪
r∈R(C(n)) O(r)

Reaction instance
Set of reaction sources
Set of reaction triggers
Reaction body
Set of reaction effects

T (n) ⊆ D(n) ∪ A(C(n)) ∪ {•, }
B(n)
S

D∨ (n) ⊆ O(C(n)) ∪
I(r)
r∈R(C(n))

Set of schedulable actions
Reactor containing reaction n

H(n) ⊆ A(C(n))
C(n) ⊆ (
R

Reaction priority

P(n) ∈

Priority of unordered reactions
Deadline
Deadline miss handler

∀p ∈ Z− ∀q ∈ Z+ .(p < ∗) ∧ (q ≮ ∗) ∧ (∗ ≮ q) ∧ (∗ ≤ ∗)
∆(n) ∈ {t ∈ T | t ≥ 0} ∪ ⊥
B∆ (n)

Z−
Z+ ∪ {∗}

if n ∈ M(C(n))
otherwise

Table 2.5: A formal model of reactions.

Remark 4 (Reaction priority). Reaction priority determines the order in which reactions
of the same reactor execute when triggered at the same logical time instant. P maps mutations
to elements that are strictly less than the elements that it maps reactions to (see Table 2.5).
Thus, a reactor’s mutations will always have precedence over its reactions. The priority set
includes a special priority element ∗ which is incomparable with the positive integers. It
can be assigned to reactions that may execute in arbitrary order and therefore may execute
concurrently, but only after all mutations of the reactor have finished executing.

API for Reactions
A reactor program executes in the context of a runtime environment that provides the
following procedures:
• currentTag: Returns tag g = (t, m), the last observed logical time;
• get: Returns the value associated with given port/action at the current tag;
• physicalTime: Returns T , the last observed physical time;
• schedule: Schedules a given action with minimum delay of one microstep; and
• set: Binds a given value to a given port at the current tag;

CHAPTER 2. REACTORS

32

• requestStop: To request the execution of the entire program to halt.
These procedures are the only means provided for code in the body of an ordinary
reaction or deadline miss handler to interact with other reactors. While set and set facilitate
synchronous communication with reactions in other reactors, schedule is intended to trigger
reactions at a later tag within the same reactor, via an action. Actions can have a minimum
delay associated with them, which schedule uses to determine the tag of the resulting event.
Moreover, an action must have a specified origin: logical or physical. When scheduled, an
action with a logical origin (i.e., a logical action) will have an event occur with a tag relative
to the last known logical time. On the other hand, actions with a physical origin (i.e., physical
actions) allow events to be tagged based on a time value obtained from the platform (i.e., a
physical clock).

Data Structures
Definition 13 (Event queue). We define the event queue QE as a set of scheduled events,
to be handled no earlier than the moment at which physical time matches the time value of
their tag.
Definition 14 (Reaction queue). We define the reaction queue QR as a set of triggered
reactions, to be executed in order of precedence at the current logical time.
Definition 15 (Defunct reactor stack). We define the defunct reactor stack SD as a set
of defunct reactors (i.e, reactors that have been marked for deletion and are reacting to  at
the current logical time), to be removed from their container after the last reaction at the
current logical time has concluded.
While we define QE and QR as ordinary sets in this formalization, any concrete implementation of a reactor runtime environment would use priority queues for these. Likewise,
SD is an ordinary set could conveniently be substituted with a stack to ensure that reactors
are removed in the correct order (i.e., remove contained reactors before removing their container). While QE stores events that are to trigger reactions at some future instant, QR only
stores reactions that have been triggered at the current logical time. Events are retrieved
from QE ordered by tag (smallest tag first). Reactions are retrieved from QR ordered by
precedence, which is determined through dependency analysis (see Section 2.6).

Event Generation
We now discuss how events are created. The body of a reaction is a container for application
code. Let n be a reaction. Then the body B(n) of this reaction is allowed to invoke the
following two functions that affect the execution environment: schedule and set.

CHAPTER 2. REACTORS

33

Setting Ports
A reaction can only execute set on its declared effects. The execution of set in the body of
a reaction propagates the set value to downstream ports and adds triggered reactions to QR ,
the set of reactions to be executed at the current logical time. set is shown in Algorithm 1.
Algorithm 1 Set a value on port p and trigger reactions
1: procedure set(p, value)
2:
v(p) ← value
3:
reactions ← T (p)
4:
lock(mutex)
5:
QR ← QR ∪ reactions
6:
unlock(mutex)
7: end procedure

. Obtain lock to ensure integrity of the reaction queue
. Queue triggered reactions for execution
. Release the lock

The name of this procedure was chosen carefully to reflect its semantics. Its invocation
is analogous to the setting of a variable, not the sending of a message. Of subsequent
invocations of set on the same port at the same logical time only the last value will be
observed by other reactors. Reactions triggered by the setting of a port are queued for
execution at the same logical time instant.
Thread Synchronization
The procedures given as part of this formalization assume a multi-threaded execution platform. While it is not necessary for a reactor runtime environment to execute reactions in
parallel, there are clear circumstances under which it could. The fact that opportunities
for parallelization are statically known for a reactor program makes is a major attraction of
the reactor model. While a non-threaded runtime environment would be somewhat simpler
to explain, the complications introduced by threads are limited. Most importantly, thread
synchronization is required to protect the integrity of concurrently accessed data structures.
Specifically, QE and QR , as well as the variable g that holds the current logical time, must
be protected from data races. We achieve this using a single mutex lock, as shown in
Algorithm 1, Lines 4–6. A major advantage of this design is that the use of a single lock
ensures deadlock-freedom.
Threads do not only enable the parallel execution of independent reactions; they are also
useful for facilitating non-blocking interactions with the (physical) environment—think of
asynchronous callbacks or code in an interrupt service routine. Communication between such
asynchronously executing code and the runtime system designed to occur through physical
actions. Here, too, thread synchronization is necessary to protect the integrity of the event
queue QE and the variable that stores the logical time g.

CHAPTER 2. REACTORS

34

Scheduling Actions
A reaction can only call schedule on its set of schedulable actions. An invocation of
schedule amounts to a request to have an event occur on a given action at some future
instant. The logic used by the runtime environment to handle such request is shown in
Algorithm 2, which is summarized as follows:
Algorithm 2 Schedule an action a.
1: procedure schedule(a, additionalDelay, value)
2:
delay ← d(a) + additionalDelay
3:
lock(mutex)
. Ensure exclusive access to g and QE
4:
if o(a) = Logical then
5:
if delay = 0 then
. Compute tag for logical action
6:
tag ← currentTag()
. Preserve microsteps if delay is zero
7:
else
8:
tag ← (π1 (currentTag()) + delay, 0)
. Ignore microsteps otherwise
9:
end if
10:
else
11:
tag ← (physicalTime() + delay, 0)
. Compute tag for physical action
12:
end if
13:
if s(a) = ⊥ then
. Defer to next available microstep
0
0
0
14:
conflicts ← {e ∈ QE | a(e ) = a ∧ π1 (g(e )) = π1 (tag)}
15:
tag ← max({tag} ∪ {g(e0 ) | e0 ∈ conflicts}) + (0, 1)
16:
else if L(a) 6= ⊥ then
. Determine whether tag is “too early”
17:
if (tag < g(L(a)) + s(a)) ∨ (tag = g(L(a)) ∧ s(a) = 0) then
18:
if p(a) = Drop then
19:
unlock(mutex)
20:
return
. Do not schedule
21:
else if p(a) = Replace ∧L(a) ∈ QE then
22:
v(L(a)) ← value
. Update the value of the last event if still in QE
23:
unlock(mutex)
24:
return
25:
else
26:
tag ← max(g(L(a)) + (s(a), 0), g(L(a)) + (0, 1))
. Defer the event
27:
end if
28:
end if
29:
end if
30:
e ← (a, value, tag)
31:
QE ← QE ∪ {e}
. Enqueue the event
32:
L(a) ← e
. Record e as the last event for a
33:
unlock(mutex)
34: end procedure

CHAPTER 2. REACTORS

35

• L2 Compute the scheduling delay by adding the minimum delay of the given action
d(a) and specified the additional delay.
• L4–12: Compute a preliminary tag. If the action’s origin is Logical, then do this based
on the current logical time g. Microsteps are only preserved if the computed scheduling
delay is zero. If the action’s origin is Physical, then compute the preliminary tag based
on the current physical time.
• If no minimum spacing has been specified, then determine whether there are any events
already queued for the same action that have a tag with a time value that matches the
computed tag. We call these events conflicting.
– L15: If there exist conflicting events, then adjust the timestamp of the computed
tag to have a microstep larger than the greatest tag among the conflicting events.
If there are no conflicts, just add one microstep to the computed tag.
• L16: If a minimum spacing has been specified, enforce it according to the specified
policy. If no policy has been specified, the assumed policy is Defer. Enforcement is
only necessary if a previous event has been scheduled on the same action with a tag
that is closer to the computed tag than is permitted by the minimum spacing, or when
the minimum spacing is zero and the tag of the last-scheduled event matches the time
value of the computed tag.
– L19 If the policy is Drop, simply drop the event and return without having inserted
a new event into the event queue.
– L22 If the policy is Replace and the previously scheduled event L(a) is still on
the event queue, then update its value and return. No new event will be inserted
in the event queue.
– L26: If either the policy is Defer or it is Replace but the previously scheduled
event L(a) has already left the event queue, then recompute the tag to satisfy
the minimum spacing requirement. If the minimum spacing is greater than zero,
then let the new tag be the tag of the previously scheduled event g(L(a)) with
the time value offset by the minimum spacing. If the minimum spacing is zero,
then let the new tag be g(L(a)) plus one microstep.
• L30–L32: Proceed to schedule the event by inserting it into the event queue.
Causality
Logical actions are always scheduled with a minimum delay of one microstep. A microstep
delay is an increment of the index in superdense time [133, 151, 13] with respect to the
current logical time. Actions therefore do not imply causal dependencies and cannot give
rise to causality loops. As such, they are excluded from the dependency analysis described
in Section 2.6.

CHAPTER 2. REACTORS

36

Monotonicity
The additional delay parameter of schedule is useful for specifying “variable” delays, but
it also enables non-monotonic scheduling behavior. That is, an event e can get scheduled
after another event e0 has already been inserted into the event queue and g(e) < g(e0 ).
One practical implication of this sort of this behavior is that a computationally expensive
search (O(|QE |) for a min-heap) is necessary to determine whether conflicting events already
exist in the event queue (see L14 in Algorithm 2). It should be noted that specifying a
minimum spacing also forces monotonicity, reducing the detection of conflicts to an O(1)
operation. The monotonicity of microsteps is enforced irrespective of the minimum spacing
since microsteps cannot be controlled explicitly by the programmer (the delay parameter
passed to schedule is a time value, not a tag).
Requesting Termination
Finally, reaction code can request termination of the entire program using the procedure
requestStop, shown in Algorithm 3, which only has the side effect of determining the
logical time at which the runtime will perform its last series of reactions. When executing
on a single machine, the delay between the tag of the request and the resulting gstop is one
microstep. The picture is inherently more complex in a distributed execution setting, which
is why we leave δstop unspecified. To see how the runtime responds after gstop has been set,
refer to the doStep procedure in Algorithm 12.
Algorithm 3 Request execution to come to a halt
1: procedure requestStop()
2:
gstop ← min(gstop , g + δstop )
3: end procedure

. δstop is determined by the execution platform

Mutations
Mutations are reactions that have the capability to structurally change a reactor (specifically: R and N ) during the course of execution. These changes can be carried out using the
following API extension that is available only to mutations:
• create: Creates a new reactor instance given a reference to a reactor class;
• delete: Deletes the reactor identified by a given references from its container;
• connect: Connects the ports of two reactors; and
• disconnect: Disconnects the ports of two reactors.

CHAPTER 2. REACTORS

37

Creating New Reactors
A new reactor can be created using the create procedure (see Algorithm 4), which creates
an instance from a given class and adds it to the set of contained reactors of the instance
serving as the container of the new instance. If create is called at (t, m), then any reaction
of the newly-created reactor and any reactor in its containment hierarchy that is triggered
by • will execute at (t, m) also (see start in Algorithm 5), but not before the last mutation
of the new reactor’s container has finished executing (see Section 2.6).
Algorithm 4 Create a reactor instance given a reactor class and a container instance
1: procedure create(class, container)
2:
r ← ν(class, cinst )
3:
cinst ← cinst + 1
4:
R(container) ← R(container) ∪ {r}
5:
start(r)
6: end procedure

. Get a new instance
. Atomic update of the instantiation counter
. Add instance r to the container
. Trigger startup reactions

Algorithm 5 Start the execution of a reactor
1: procedure start(r)
2:
QR ← QR ∪ T (•(r))
3:
for each r0 ∈ R(r) do
4:
start(r0 )
5:
end for
6: end procedure

. Stage for execution all reactions triggered by •(r)

Deleting Existing Reactors
A reactor can also be deleted at runtime. If delete (see Algorithm 6) is called at (t, m),
then the given reactor is marked for deletion, any of its reactions triggered by  are queued
for execution, and delete is called recursively on all reactors that the given reactor contains.
All reactors deleted at (t, m) will have their shutdown reactions triggered at (t, m). When
the runtime has finished executing all reactions triggered at (t, m), all reactors marked for
deletion have any connections that they may still have removed, and the runtime frees any
resources they might occupy (see Algorithm 12). When the next step is executed at (t0 , m0 )
where t0 ≥ t ∧ m > m0 , reactors that were deleted at (t, m) no longer exist.
Creating New Connections
Using connect (see Algorithm 7), a mutation m can connect any ports that are in its
sources D(m) or effects D∨ (m), or ports of reactors that it created at runtime. Connection
creation is, like reactor creation, logically instantaneous. All mutations of a container are

CHAPTER 2. REACTORS

38

Algorithm 6 Delete a given reactor
1: procedure delete(r)
2:
SD ← SD ∪ {r}
3:
for each r0 ∈ R(r) do
4:
delete(r0 )
5:
end for
6:
QR ← QR ∪ T ((r))
7: end procedure

. Mark r for removal at the end of the current step

. Stage for execution all of r’s reactions triggered by 

Algorithm 7 Connect port p to downstream port p0
1: procedure connect(p, p0 )
2:
if p ∈ O(C(p)) ∧ p0 ∈ I(C(p0 )) then
3:
r ← C(C(p))
. Connect output to downstream input
4:
else
5:
if p ∈ I(C(p)) ∧ p0 ∈ I(C(p0 )) then
. Connect input to contained input
6:
r ← C(p)
7:
else if p ∈ O(C(p)) ∧ p0 ∈ O(C(p0 )) then
. Connect contained output to output
0
8:
r ← C(p )
9:
else
10:
error: Cannot connect input to output.
11:
end if
12:
end if
13:
if D∨ (p0 ) 6= ∅ then
. Check for conflicts
14:
error: Connection would break strict total ordering among reactions that affect p0 .
15:
end if
16:
before ← δr
. Record causality interface δr before change
17:
n ← ({p}, {p}, {set(p0 , get(p))}, {p0 }, ∅, ⊥, {})
18:
N (r) ← N (r) ∪ {n}; P ← P ∪ {(n, ∗)}
. Add relay reaction
19:
after ← δr
. Record causality interface δr after change
20:
if before 6= after ∨ isCyclic(γN (r)) then
. Check for changed δr and causality loops
21:
N (r) ← N (r) \ {n}
. Undo adding relay reaction
22:
error: Connection would create direct feedthrough or causality loop.
23:
end if
24:
if v(p) 6= ε ∧ p ∈ I(r) then
25:
lock(mutex)
26:
QR ← QR ∪ {n}
. Propagate input to contained input
27:
unlock(mutex)
28:
end if
29: end procedure

CHAPTER 2. REACTORS

39

executed to completion before the start of any reaction of any contained reactor, including
newly created reactors. Every contained reactor, including newly created reactors, will react
to events that are present at the current logical time. If a connection is made between an
upstream port that has a value, that value is also propagated to the downstream port that
it is connected to.
We summarize connect as follows.
• L2–7: Determine the containing reactor to add the connection to, based on whether
this is an output-to-input, input-to-input or output-to-output connection.
• L10: Do not create input-to-output connections.
• L13–15: Do not proceed if the downstream port is already listed as an effect of an
existing reaction.
• L16 Before enacting any changes, record the causality interface of the container.
• L17–L18: As explained in Remark 3, we use relay reactions to realize connections. We
add the relay reaction to the appropriate container and assign it the priority ∗.
• L19 After making the change, again the record the causality interface of the container.
• L20–L23: Verify that the new connection has not altered the causality interface of the
container or introduced cycles in the reaction graph of the container. If either of these
things happened, remove the added relay reaction and report an error. For definitions
of reaction graph γN (r) and causality interface δr , see Section 2.6 (Definitions 16 and
18, respectively).
• L26: Finally, if the upstream port is an input of the containing reactor and it has a
value, propagate the value to the downstream port.
Deleting Existing Connections
A mutation can also disconnect any two ports that it declares as a source or effect. It can also
disconnect any ports of reactors that it has created at runtime (if it stored a reference to those
instances). As with the creation of connections, these changes are reflected instantaneously,
and are not witnessed by any contained reactors until they have been finalized for that time
step. It is not necessary to remove connections to/from or inside a reactor that is deleted,
as this will be taken care of automatically at the end of the time step at which the deletion
happens. However, if the goal is to prevent certain reactions from occurring at the time of
deletion, or to prevent any outputs created at time of a reactor’s destruction from being
witnessed by other reactors, one can remove connections manually to achieve this.
Of course, disconnect essentially performs the inverse operation of connect. For
completeness, disconnect is described in Algorithm 8.

CHAPTER 2. REACTORS

40

Algorithm 8 Disconnect p from downstream port p0
1: procedure disconnect(p, p0 )
2:
if p ∈ O(C(p)) ∧ p0 ∈ I(C(p0 )) then
3:
r ← C(C(p))
. Disconnect output from downstream input
4:
else
5:
if p ∈ I(C(p)) ∧ p0 ∈ I(C(p0 )) then
. Disconnect input from contained input
6:
r ← C(p)
7:
else if p ∈ O(C(p)) ∧ p0 ∈ O(C(p0 )) then . Disconnect contained output from output
8:
r ← C(p0 )
9:
else
10:
return
11:
end if
12:
n ← {n ∈ r | p ∈ D(n) ∧ B(n) = {set(p0 , get(p))} ∧ p0 ∈ D∨ (n)}
13:
N (r) \ {n}; P ← P \ {(n, P(n))}
. Remove relay reaction
14:
end if
15:
if v(p) 6= ε ∧ p ∈ I(r) then
16:
lock(mutex)
17:
QR ← QR \ {n}
. Prevent propagation of input to contained input
18:
unlock(mutex)
19:
end if
20: end procedure

2.6

Dependency Analysis

In the reactor model, each event has a tag. Reactions to events occur at a logical time equal
to the tags of the events that are present, and logical time does not advance during a reaction.
A port or action can have at most one event at any logical time. At any given logical time
g = (t, m), multiple reactions may be triggered. Some care is needed to ensure that triggered
reactions execute in the correct order. Specifically, no reaction is to be executed before the
values of all sources and reactor state that it depends have been determined. If during a
reaction n triggered by an event with some tag g a particular trigger or source is absent,
then it must be guaranteed that no event appears on that port or action with a tag equal to
(or smaller than) g during or after the execution of n.
To determine the necessary constraints on the execution order of reactions, we first arrange reactions as vertices in a dependency graph using Algorithm 9, in which edges between
reactions are implied by 1) the sources and effects of reactions; 2) priority with respect to
other reactions within the same reactor; and 3) mutations. We can then use this graph
decide whether a reaction r depends on another reaction r0 and thus weather or it would be
safe to execute r before or during r0 . In a concrete implementation, one could assign each
reaction an index based on a topological sort of the dependency graph and simply order
reactions by index. This topic is discussed in more depth in Chapter 4.

CHAPTER 2. REACTORS

41

Definition 16 (Reaction graph). Let r be a reactor. The reaction graph γN (r) is a graph
whose vertices are all reactions contained in the hierarchy of r and whose directed edges
denote dependencies between vertices. It is computed according to Algorithm 9.

Dependencies on Mutations
Before discussing Algorithm 9, let us consider one particular kind of dependency that must
appear in the reaction graph; those between a reaction n and mutations that might affect
the structure of its container C(r). Specifically, we need to ensure that each first reaction
(by priority) of a reactor depends on the last mutation (again, by priority) that exists up the
hierarchy. Without such dependency, reactions could start executing while their upstream
connections are being rerouted or their container is being deleted. We define an auxiliary
function in order to find the nearest mutation:

{m ∈ M | ∀m0 ∈ M(C(r)) . P (m0 ) ≤ P (m)}



mut(r) = mut(C(C(r)))



∅

if C(r) 6= > ∧ M(C(r)) 6= ∅,
if C(r) 6= > ∧ C(C(r)) 6= >
∧ M(C(r)) = ∅,
otherwise.

Algorithm 9 Return the reaction graph of reactor r
1: function γN (r)
S
2:
(V, E) ← r0 ∈R(r) γN (r0 )
3:
V ← V ∪ NS
(r)
{n} × N ∨ (p)
4:
E←E∪

. Contained reactors
. Reactions
. Sources

n∈N (r)
p∈D(n)

5:

E←E∪

S

N (p) × {n}

. Effects

n∈N (r)
p∈D∨ (n)

6:

E←E∪

S

{(n, n0 ) | P(n0 ) < P(n)}

. Reaction priority

n,n0 ∈N (r)

7:
E ← E ∪ {n ∈ N (r) | ∀n0 ∈ N (r) . P(n) = ∗ ∨ P(n) ≤ P(n0 )} × mut(r)
8:
return (V, E)
9: end function

. Mutations

The reaction graph is constructed as follows:
• L2. Make the vertices and edges of the dependency graphs of the constituent reactors
of r part of the graph of r. We define the union of graphs to operate element-wise (i.e.,
on the vertex sets and edge sets).
• L3. Make the reactions of r vertices of the graph.

CHAPTER 2. REACTORS

42

• L4-5. Relate each reaction of r to other reactions based on its sources and effects. Note
that the function N , when applied to ports, returns the reactions that list the given
port as a source; N ∨ returns the reactions that list the given port as an effect.
• L6. For all reactions of this reactor, add an edge to the graph between two reactions
when the priority of one is smaller than the priority of the other (i.e., C(n) = C(n0 ) ∧
(P(n) < P(n0 )))
• L7. Make the first reaction of each contained reactor r0 dependent on the last mutation
that can affect the container r (if there is one). This mutation may be located further
up the containment hierarchy. The dependency ensures that no contained reactions
execute before mutations performed on the container are finalized.
After computing the dependency graph G using Algorithm 9, the graph must be checked
for directed cycles. Cyclic dependency graphs must be rejected, as they represent causality
loops; we do not handle them. If G is acyclic, then its reachability relation is a partial
order [49]. It is this partial order that determines the execution order of reactions during
the execution of a reactor.
We define isCyclic : V × (V × V ) → {true, f alse} as
(
true if ∃v ∈ V.(v, v) ∈ E + ,
isCyclic(V, E) =
f alse otherwise.
Note that while actions may be featured in a reaction’s sources and effects, they excluded
from the dependency analysis because actions are always scheduled at least one microstep
into the future.
Definition 17 (Reaction precedence). Given a top-level reactor r and its reaction graph
γN (r) = (VR , ER ), a reaction n is said to be dependent on another reaction n0 , or equivalently, n0 precedes n, if and only if n0 is reachable from n, meaning that there exists a
sequence of adjacent vertices in Gr (i.e., a path) which starts in r and ends in r0 . In order to
be able to test for the existence of a dependency between two reactions, we define the predicate
≺r : N × N → {true, f alse} which we define as follows:
(
true if (n, n0 ) ∈ ER+
≺r (n0 , n) =
f alse otherwise
where ER+ denotes the transitive closure of ER .
In a dependency graph, a directed edge denotes a “depends on” relation between two
nodes. A dependency graph can also be encoded as a precedence graph, in which directed
edges denote a “happens before” relation, a term that became famous due to Lamport’s
logical clock algorithm for achieving a causal ordering of events in a distributed system [118].

CHAPTER 2. REACTORS

43

These representations are topologically identical, but the polarity of the edges is inverse.
In the context of concurrency control in databases, precedence graphs are also commonly
referred to as “conflict graphs” or “serializability graphs” [196]. In Definition 17, we chose
to clarify what it means for there to exist a dependency between two reactions in terms of
precedence because it aligns with the flow of information between reactions. Suppose we
have two reactions n and n0 where n depends on n0 we can equally say that n0 precedes n
(i.e, n0 ≺ n) which is equivalent to say that n0 is upstream relative to n, or, alternatively,
n is downstream of n.
Similarly, we can construct a port graph for any given reactor—a dependency graph of
which the vertices are ports (see Algorithm 10). This graph forms the basis of the definition
of a reactor’s causality interface (see Definition 18).
Algorithm 10 Report the dependencies between all ports in reactor r
1: function γP (r)
S
2:
(V, E) ← r0 ∈R(r) γP (r0 )
3:
V ← V ∪ I(r)
S ∪ O(r)
4:
E←E∪
D∨ (n) × D(n)

. Contained reactors
. Ports
. Reactions

n∈N (r)

5:
return (V, E)
6: end function

Definition 18 (Causality Interface). Given a top-level reactor r and its port graph γP (r) =
(VP , EP ), a port p is said to be dependent on another port p0 if and only if p0 is reachable
from p. In order to be able to test for the existence of a dependency between two ports, we
use a causality interface, a predicate δr : I(r) × O(r) → {true, f alse} which we define
(cf. [224]) as follows:
(
true if (n, n0 ) ∈ EP+
δr (n0 , n) =
f alse otherwise
where EP+ denotes the transitive closure of EP .

Causality Loops
The dependencies imposed by reaction priority (i.e., the ordering of reactions within the
same reactor) can have an unexpected side effect of introducing causality loops, which are
cycles in the reaction graph. To explore this problem, let us examine a simple “rock, paper,
scissors” game, illustrated in Figure 2.3. This simultaneous, two-player, zero-sum game,
has only two possible outcomes: a draw, or a win for one player and a loss for the other.
In case of a draw, the game repeats after approximately one second. The game works as
follows. At the same logical time instant, each player picks either a rock, paper, or scissors,

CHAPTER 2. REACTORS

44

and observes the other player’s pick to determine the winner. A rock is defeated by paper.
Paper is defeated by scissors. Scissors are defeated by a rock. The first reaction of each
Player, triggered by either • or its logical action, randomly picks a symbol. The second
reaction, triggered by the observe input, compares the two picks and either claims victory or
scheduled the logical action in case of a draw. Naturally, each player has to pick a symbol
before observing the other player’s pick, or else they would be cheating. Interestingly, this
kind of cheating is actually impossible using reactors.
RockPaperScissors
Player
observe

2

L

Player

1

min delay: 1sec

reveal

observe

2

L

1

min delay: 1sec

reveal

Figure 2.3: A reactor implementation of a simple “rock, paper, scissors” game.
If we were to swap the priorities of the two reactions, a causality loop would appear.
While this might not come as a surprise in this particularly simple example, it is often more
difficult to anticipate the emergence of causality loops in reactor programs. For this reason,
a programming environment for reactors has to be equipped with a mechanism to accurately
report these kinds of unanticipated causality loops. In our own IDE (see Section 3.1), we
leverage our diagram synthesis tool to provide such feedback. The automatically synthesized
diagram in Figure 2.4 highlights the direct feedthrough.
RockPaperScissors
Player
observe

1

L
min delay: 1sec

Player
2

reveal

observe

1

L

2

min delay: 1sec

reveal

Figure 2.4: A causality loop due to reaction priority.
The rendering in Figure 2.5 goes a step further by filtering out all elements that are not
part of the causality loop. As these diagrams are interactive, the programmer can simply
click on the involved reactions to quickly navigate to their definition in the code.

2.7

Execution Algorithm

The execution of reactors in a reactor runtime is based on a discrete-event model of
computation that guarantees determinacy, a property that can be proven by showing the

[... excerpt: thesis lines 4720-4993 of the pdftotext output ...]

3.8

Semantics

Lingua Franca, with its timestamped events, is rooted in a discrete-event model of computation. We can leverage prior work with the semantics of discrete-event systems [182, 220,
127, 222, 42, 139, 156, 158] to prove determinism. A program is deterministic if it exhibits
exactly one behavior for each set of inputs. Some care is needed, however, because this
statement requires defining precisely what we mean by “behavior” and “input.”
First, LF cannot be fully dealt with by the DEVS formalism of [222] because there is no
requirement for a nonzero logical time delay from inputs to outputs of reactors. Outputs are
simultaneous (in logical time) with inputs, much like the synchronous languages [20].
Second, LF uses a superdense model of time [151, 155], where there is no requirement for
a delta-causal component in feedback loops. As a consequence, the metric-space semantics of
[182, 220, 127], which uses the Cantor metric and the Banach fixed point theorem, cannot be
used unmodified. We can choose a semantics based on complete partial orders (CPOs)
[139] or on a generalized ultrametric space [42, 156, 158]. Here we choose the latter.
We will not give the full formalism here, since it is well documented in the literature, but
instead will only explain how to map LF onto this formalism. A full understanding will
require reading the prior work.
We use the concept of a signal to represent the sequence of timestamped messages that
flow from output ports to input ports in LF. Formally, a signal is a partial function s : T * V ,
where T is the tag set and V is the set of possible message values. A signal is defined for
tags where there is an event (a message is sent) and is undefined for other tags. For the
purposes of proving determinism, we take “behavior” to be the set of signals produced by a
program execution.
The prior work with ultrametric space semantics assumes a superdense time tag set
T = R × N, but the theory applies for any totally ordered set. There are no real numbers
in LF, so the tag set can be accurately modeled by T = N × N, where N is the set of
natural numbers. The set is ordered lexicographically. Dispensing with real numbers means
that some of the corner cases that arise in a generalized ultrametric semantics do not arise
in LF. One subtlety that we do not escape, however, is the possibility of Zeno systems,

CHAPTER 3. LINGUA FRANCA

79

where one part of the system fails to advance time past a certain finite point while another
part of the system proceeds beyond that point. Consider a program where one portion
advances time only by microsteps and another by metric time. It can be shown that whether
a given program is Zeno is undecidable; a clever demonstration of this has been given by
Ben Lickly [126] who gives an example discrete-event program that is Zeno if the Collatz
conjecture is false and non-Zeno if it is true. This example can also be easily be implemented
in LF, as shown in Listing 3.22. Since Zeno systems are probably not useful, we will simply
assume that our semantics does not include Zeno systems. The only thing remaining to do
is prove that a program is modeled by a strictly contracting endofunction in the generalized
ultrametric space. Determinism will then follow from the existence and uniqueness of a fixed
point for this function.
First, we have to show that each reactor is indeed modeled by a function. This function
has the form
F : (T * V )N → (T * V )M ,
where (T * V ) is the set of all signals, N is the number of input ports, and M is the
number of output ports. Some care is need here because a reaction contains arbitrary code
in a target language, code that LF is not concerned with. If that code is nondeterministic,
e.g., by invoking a random number generator seeded by the current time, then it is far from
obvious how to model the reactor as such a function. But recognizing that our goal is to
show the LF is deterministic (it does not introduce nondeterminism), not that the target
language is deterministic, for each execution of the program, we can take the function to
be the one determined by the particular outcome of every nondeterministic choice in the
target language. This is analogous to the way the prior DE semantic models handle external
inputs. For each execution, the function realized by each component is determined, in part,
by the particular external inputs provided to that execution. For the example of the random
number generator, we can consider the seed to be an external input. The function will be
different for each execution of the program because the input will be different, but it will be
a function nonetheless.
A similar strategy can be used to handle physical actions, which gets assigned a tag
based on the current physical clock of the executing platform. The function realized by a
reactor will depend on that tag, so that function will be different for every execution, but it is
nevertheless a function, rendering the theory applicable. Hence, the tag, not just the value, of
a physical action is considered an external input to the program. Given the inputs, including
the tags assigned to physical actions, the behavior of the program will prove deterministic,
an extremely valuable property (consider that it enables regression testing, for example).
A final subtlety is that LF allows reactions to overwrite an output produced by a previous
reaction. Since these two output values have the same tag, this would seem to make it
impossible to model an output signal as a function whose domain is the set of tags. However,
because of the dependency analysis, which constrains the execution order of reactions, no
other reactor will see the first value. Every other reactor sees only the final value at any
tag, and hence there is no contradiction. That final value is the output from the function

CHAPTER 3. LINGUA FRANCA

Listing 3.22: Stuttering Zeno behavior exhibited if input disproves Collatz conjecture
1
2
3
4
5
6

target TypeScript { keepalive : true };
main reactor Collatz {
logical action check : bigint
physical action response : string
preamble {=

7
8
9
10
11
12
13
14
15
16
17
18
19
20
21
22
23

const readline = require ( ’ readline ’)
const rl = readline . createInterface ({
input : process . stdin ,
output : process . stdout
})
=}

reaction ( startup ) -> response {=
rl . question ( " Enter an integer :\ n " , ( answer : string ) = > {
actions . response . schedule (0 , answer )
rl . close ()
})

=}

reaction ( response ) -> check {=
actions . check . schedule (0 , BigInt ( response ) )

=}

reaction ( check ) -> check {=
let n = check
if ( n !== undefined ) {
console . log ( n )
if ( n <= 1 n ) {
util . requestShutdown ()
} else {
actions . check . schedule (0 ,
( n % 2 n == 0 n ) ? n /2 n : 3 n * n +1 n )
}
}

24
25
26
27
28
29
30
31
32
33 }

=}

80

CHAPTER 3. LINGUA FRANCA

81

F (this also explains why we model reactors, not reactions as functions). We next need to
show that for every execution, the F function for each reactor is contracting in a generalized
ultrametric space. Following [42, 139, 156], we define the generalized ultrametric over the
set (T * V )N of N -tuples of signals to be a function
d : (T * V )N × (T * V )N → Γ
where Γ is the set of down sets of the tag set T , and N is a positive integer. For a particular
pair of tuples of signals s1 , s2 , d(s1 , s2 ) is the largest down set of T where the restrictions of
s1 and s2 to this down set are equal. In other words, d(s1 , s2 ) is the tag set of the largest
common prefix of s1 and s2 .
The set Γ is totally ordered by reverse set containment. Thus, for γ1 , γ2 ∈ Γ, we write
γ1 ≤ γ2 if and only if γ1 ⊇ γ2 . A function F modeling a reactor is a contraction if for all
N -tuples s1 , s2 ∈ (T * V )N ,
d(F (s1 ), F (s2 )) ≤ d(s1 , s2 ).
In words, the tag set of the common prefix of two possible outputs from the function is at
least as big as the tag set of the common prefix of the two possible inputs that produce
these outputs. This property is trivially satisfied by all LF reactors because outputs cannot
depend on events with tags larger than that of the output. In other words, every reactor is
causal (no output event depends on a future input event, one with a larger tag).
One final step is needed. Using the connections between ports to guide function composition, the individual functions Fr for each reactor r can be systematically composed to
construct a function
G : (T * V )P → (T * V )P ,
where P is the total number of signals in the program and G describes the entire program.
The procedure for constructing this function G is systematic (see [131], chapter 6).
An example fashioned after Figure 6.1 of [131] is given in Figure 3.4. Figure 3.4a shows a
cyclic composition of four reactors producing four signals (P = 4). Each reactor is modeled
by a function F1 through F4 . These functions are assembled in parallel in Figure 3.4b to
define an endofunction G that has the four signals as inputs and outputs. Four feedback
connections then route each output to the corresponding input. The constraints of LF ensure
that the graph of reactions (not reactors) is acyclic (any feedback loop in the dependency
graph between reactions must include at least one microstep delay), and hence there always
exists a finite unrolling (the function G applied to its own outputs some number N times)
such that there is no path through the resulting graph of reactions from any input to the
first G to any output of the last G. Since there is no such path, at each logical time, each
output from GN at each logical tag does not depend on any input at that logical tag. In the
example, N = 3 is sufficient (see Figure 3.4c). In general, it is easy to show that N is no
larger than the total number of reactions in the program.
Since any parallel composition of contracting functions is contracting, G is a contracting
function. The function GN , however, is strictly contracting because of the lack of direct

CHAPTER 3. LINGUA FRANCA

(a) Normal composition

82

(b) Feedback composition

(c) Unrolled feedback

Figure 3.4: Constructing a strictly contracting function GN that models an LF program.
paths from any input to any output. Hence, every LF program can be modeled as a feedback
loop with a strictly contracting function GN mapping all signals to all signals. A classic
fixed point theorem [175] tells us that such a function has exactly one fixed point, and
hence there can be only one set of signals that satisfy the program. Hence, the program is
deterministic. That fixed point theorem, however, is not constructive (it gives no way to find
the fixed point). In [42], the classic Banach fixed point theorem, which applies to ordinary
metric spaces, is generalized to apply to generalized ultrametric spaces. That theorem is
constructive. The constructive procedure for finding the fixed point offers an operational
semantics for LF. At the same time,the existence and uniqueness of the fixed point gives a
denotational semantics. These two semantics match and hence are “fully abstract.”
For completeness, one final observation is in order. LF permits the structure of programs
to change at runtime through a mechanism called mutations (see Section 2.5). Logically,
these mutations can be modeled as occurring between logical time steps because, at each
time step, the mutations always precede any reaction that may be affected by the mutation.
Semantically, this is termination of the execution of one deterministic program at the conclusion of a logical time step and starting a new deterministic program at the next logical
time step. Two or more distinct functions G participate in determining the behavior of the
program. As long as the time step is chosen deterministically and the mutation itself is a
function of the inputs, the result is still a deterministic program.

We have to fight chaos, and the most effective
way of doing that is to prevent its emergence.
Edsger W. Dijkstra

Chapter 4
Concurrency and Timing
Precise timing plays an important role in cyber-physical systems [124]. With their increasing
computational demand, so is efficient exploitation of parallelism [12]. In order to effectively
program these systems, there is a need for models with semantics that includes time, and
we need runtime systems that are capable of harnessing the computing power of modern
multi-core systems. The Reactor model and its Lingua Franca implementation is aimed
at meeting these demands. Our approach is in contrast with today’s general-purpose hardware and programming languages, where timing properties of software are emergent rather
than specified, and exploiting concurrency is tedious due to the intrinsic difficulties dealing
with threads [128] or endemic nondeterminism in coordination models like actors or serviceoriented architectures [162]. The state-of-the-art in engineering realtime systems (which
has not changed much since the early 2000s) relies heavily on overly detailed modeling and
analysis or testing for the verification of timing properties [138, 47], but effectively testing
software in the face of nondeterminism is challenging and sometimes infeasible.
Our goal is to chart a path toward a practice where timed behavior can be specified
explicitly and its feasibility assessed statically, at compile-time. We are not there yet, but
we see LF with its ability to specify timing behavior using first-class language constructs
as an important step toward that goal. The key feature of the reactor model that enables this is its multiplicity of timelines and the relationship is establishes between them.
Reactors leverage logical time, following classical synchronous-reactive principles, to cater
deterministic responses to external stimuli that register as events with a tag derived from
physical time (i.e., wall-clock time). This allows for the formulation of deadlines, which are
bounds on the physical time permitted to elapse while reacting to events. While the LF
toolchain currently performs no static WCET-analysis [180] or schedulability analysis [69,
18]—capabilities worth developing in the future—reactors are equipped with a fault handling
mechanism for handling runtime violations of timing constraints. As faults can never be ruled
out completely, we consider static analysis and fault handling complementary approaches to
achieving robustness in time-critical systems.
The deterministic concurrency model of reactors is useful not only for systems that are
time-critical. Any application that seeks to utilize multi-core architectures—even if it does
83

CHAPTER 4. CONCURRENCY AND TIMING

84

not care about timing at all—could benefit from the way reactors transparently exploit
concurrency and help achieve reproducible program behavior.

4.1

[... excerpt: thesis lines 7131-7400 of the pdftotext output ...]

6.1

Further Work

This work opens up a many avenues for further work. Let us discuss some of them.

Performance Analysis
The preliminary benchmarking efforts discussed in Section 4.5 show promising results, but
more work is needed to fully understand the strengths and weaknesses of reactors when
compared to actors. We expect that implementing the remaining benchmarks from the
Savina suite [99] will provide a fuller picture, as well as opportunities for improving LF and
its runtime implementations. We have only recently started to develop tracing capabilities
for our C and C++ runtime implementations, which will certainly be an important aid
in diagnosing performance bottlenecks. It has already revealed that scheduling policies
great affect performance. Further work could focus on exploring trade-offs in the scheduling
of reactions, and finding methods for tuning the runtime scheduler to different types of
workloads.
The runtime support for federated execution of reactors (Chapter 5) is still in a relatively early stage of development and has not yet been subjected to any performance
evaluations. It would be interesting to see how federated reactors would stack up against
well-established message passing frameworks like MPI [85] or actor-based frameworks like
CAF [45], Ray [168], Akka [185], or (Scalable) Distributed Erlang [46].
While benchmarks are important indicators, they seldom serve as predictors of how
well a language or framework fares in practice. The implementation of good demonstrator
applications would certainly help prove the viability of the concepts discussed in this thesis.
In pursuit of such proofs of concept, future work could be aimed at augmenting the Robot
Operating System (ROS) [181] with a deterministic coordination layer based on LF Currently,
ROS relies on a publish-subscribe mechanism for communication between nodes. Another
potential ecosystem in which to leverage reactors is Autoware [105]. Robotics and vehicular
software aside, demonstrator applications that appeal to the imagination could be sought
121

CHAPTER 6. CONCLUSION

122

in the areas of Virtual Reality (VR) or computer music, which are also reactive and timesensitive by nature.

Formal Verification
Existing work around verifying actor-based programs has focused on constructing labelled
transition systems (LTS) and performing model checking to find execution traces that violate
system specifications (e.g., [198]). Dynamic partial-order reduction (DPOR) techniques have
also been successfully leveraged for the verification of actor systems [204]. The verification
of reactor programs presents a new and open problem. Reactors are intended to operate
in cyber-physical systems, which pose a unique challenge to the formulation of verification
problems; the idea of “state” that is central to the concept of model checking, has no welldefined meaning in physical reality without involving the notion of an observer [197]. This
issue aside, one way to furnish support for verifying properties about reactor programs would
be to create an LF target based on a modeling and verification language like UCLID5 [193].
The verification machinery of the target language could then be used to prove or disprove
properties about LF programs.

Runtime Improvements
Support for Mutations
Support for mutations in our runtime implementations is still under development. Our
TypeScript runtime has (so far) made the most progress toward implementing mutations,
and beginnings toward this goal have been made in the C target as well. Several of the Savina
benchmarks (such as the Sieve of Erathosthenes) actually require runtime mutations. While
we have a working C implementation of some of those benchmarks, they currently require
reaching deep into the internals of the runtime library to carry out dynamic reconfiguration
tasks. These procedures need to be abstracted and made available through the low-level API
that we outline in Section 2.5. In addition to that, it would be desirable to have higher-level
API functions for creating common patterns such as fork-join configurations and pipelines.
Preemptive EDF Scheduling
The EDF-based scheduling policy in our C runtime is nonpreemptive, which can lead to
deadline misses that are preventable under a policy in which running reactions could be
paused in order to free up resources to reactions with earlier deadlines. There are various
ways of accomplishing preemption—some being more portable than others. Under a default
round-robin time-sharing policy that is common on most existing Linux and Unix platforms,
“nice values” can be used to increase the priority of a thread. How exactly those thread
priorities affect the scheduling of threads is in the hands of the kernel. It would be interesting
to investigate whether dynamically changing nice values (using the pthreads setpriority
function) could help improve the likelihood of meeting deadlines.

CHAPTER 6. CONCLUSION

123

Lock-free Data Structures
The C and C++ runtime implementations rely on mutual exclusion locks to protect shared
data structures such as the event queue and reaction queue. Contention on locks can be
detrimental to performance, and there may be ways to reduce the reliance on locks by
leveraging lock-free data structures [211] that rely on atomic hardware instructions.
Exposing Even More Parallelism
As mentioned in Section 4.4, there are still unexplored opportunities for exploiting more
parallelism in the runtime system. These opportunities range from optimizations in the
assignment of chain IDs to the relaxation of the barrier synchronization that normally occurs before logical time advances. Aside from the dependencies that are readily exposed in
LF programs, timing information (such as offsets and periods of timers, minimum delays
and minimum spacing for actions) can also be used to inform optimizations in the runtime
scheduler.

Language Improvements
Syntax for Common Patterns
While the explicit connections between reactors enable the dependency analysis required for
the execution of reactors, drawing connections between ports on a one-by-one basis can be
a tedious programming task. The syntactic constructs for multiports and banks of reactors
greatly simplify this task, but only for a subset of useful connection patterns. Matrixlike arrangements, fully-connected connection topologies, or pipelines, for example, are still
difficult to express. Similar problems exist in hardware description languages. In VHDL,
the generate statement allows the digital designer to iteratively replicate and expand logic.
A similar mechanism might be suitable for LF.
Finite state machines (FSMs) are commonly used to model control logic. A reactor
can implement an FSM using state variables; the concept of modes, transitions, and the
behaviors associated with them would be encoded in the bodies of reactions. From a software
engineering perspective, it would be helpful to make these concepts visible at the LF level—in
the code, and, perhaps even more importantly, in the diagram synthesis. Leading examples
of such functionality are SCCharts [89] and the modal models in Ptolemy II [71].
Import and Package System
LF has a simple import system that requires imported classes to be listed explicitly. Name
disambiguation must be performed through an aliasing mechanism in the import statement
itself; there is no use of fully qualified names. The files in which to locate reactor classes are
identified by a (relative) path in the import statement. Whereas imported files are currently
looked up relative to the current location of the source file that is being compiled, we plan

CHAPTER 6. CONCLUSION

124

to develop a package system that will allow the classpath to be augmented using file-based
package descriptions similar to those used in language like Rust and Python.
WCET Analysis in the Compiler
Central to the reactor model is a semantic notion of time that is used to enforce a well-defined
ordering of events. LF is suitable for targeting anything from small bare-iron embedded
controllers to multi-core shared-memory systems and distributed systems. Having time as
a first-class citizen in the language, LF also holds promise as an excellent programming
model for real-time systems. But to fully realize this potential, the LF compiler has to be
augmented with worst-case execution time analysis capabilities. Inspiration for this could
be drawn from Fuhrmann et al. [74]. Given these tools, it should be possible to write LF
programs with hard timing guarantees.
Static Schedule Synthesis
The dynamic scheduling of reactors is very flexible. For programs that do not need this
flexibility, it might be more appropriate the generate a static schedule. For instance, if a
reactor program consists of a network of reactors that abide by the principles of synchronous
dataflow [120], then the execution can be performed according to a static SDF schedule
synthesized by the compiler instead of the generic reactor runtime scheduler.

Targeting Time-predictable Hardware
In order to realize reactor programs with ironclad timing guarantees [147], reactions must be
amenable to WCET analysis, which is necessary to perform schedulability analysis [69, 18].
Platforms that are optimized for predictable timing allow for tighter bounds on WCET and
more accurate release times, allowing for better utilization and tighter synchronization to
physical time, respectively. GameTime [192, 194], a tool for the timing analysis of software,
would be able to achieve much higher accuracy using time-predictable hardware. Two such
predictable-time platforms are Patmos [187] and FlexPRET [225].
Patmos is an architecture that is specifically designed to simplify WCET analysis and is
supported by several WCET analysis tools. At this time we have already successfully run
LF programs on Patmos and have computed WCET for reactions. The multi-threaded C
runtime has also been confirmed to run successfully on Patmos with its recently acquired
support for pthreads 1 . A closer integration between the LF and Patmos compiler is planned.
The FlexPRET microarchitecture is a realization of a PRET machine [137, 122], which
achieves repeatable timing by using a thread-interleaved pipeline, scratchpad memory instead of caches, and a specialized DRAM controller that ensures time-predictable memory
access. FlexPRET [225] distinguishes between soft and hard real-time threads, and supports
1

Thanks to Tórur Biskopstø Strøm at Technical University of Denmark.

CHAPTER 6. CONCLUSION

125

an arbitrary interleaving of threads for better utilization given workloads with limited parallelism. We expect that reactors with their explicit timing constraints provide a suitable
programming model for PRET machines, which far have been lacking good software support. LF programs specify deadlines, periodic activities driven by timers, and asynchronous
external events with constraints on their spacing. The question is how to map reactions onto
hardware threads and synthesize the schedules for hard real-time threads so that deadlines
are met.

Improving Robustness of Federated Execution
Clock Synchronization
Hardware support for synchronizing clocks (IEEE 1588-2008) [67] is becoming more prevalent, but the effort (and required administrative privileges) involved in setting up Time
Sensitive Networking (TSN) could form a barrier to the adoption of federated coordination.
Integrating software-based clock synchronization capability (such as HUYGENS [82]) into
the federated runtime system, could alleviate this problem.
TSN, on the other hand, offers clock synchronization, flow control, and prioritized routing—
capabilities that federated LF programs can take advantage of. Beyond working assumptions
about the network into LF code, an interaction between the LF runtime system and TSN
configuration could potentially be established.
Handling Late Messages
A message that arrives at a federate bearing a timestamp that is earlier than the federate’s
current logical time, exposes a fault condition that can occur in a decentralized federation
when the assumptions about timing are not met. It means that the chosen STP threshold
was too small. An exception like this should probably be handled in an application-specific
way, much like deadline misses are. Adding language support for handling these kinds of
exceptions would be very useful. A sensible response to receiving late messages could be to
increase the STP threshold to reduce the likelihood of receiving late messages in the future.
Detecting Failures
Under decentralized coordination, it is not always detectable when a federate crashes. If an
upstream federate stops sending messages this could either be because it has no events, but
it could also be because message are getting lost, or because the federate itself could have
stopped working. Heartbeat messages [3] could help detect such problems.
Security
Currently, our federated runtime uses a rudimentary form of access control to prevent federates from joining the wrong federation. This should be enhanced to create an encrypted

CHAPTER 6. CONCLUSION

126

virtual private network for each federation. This could leverage recent work on distributed
authentication and authorization [107].
Dynamically Joining or Leaving A Federation
Mutations could also prove useful in a federated context, where it might be desirable for
the number of federates in a federation to change dynamically. To leverage the semantics of
mutations for this, it seems necessary to let the RTI be synonymous with top-level reactor
rather than act as an external entity that only coordinates the execution. A redesign along
these lines would allow a federated reactor to have reactions and mutations (besides contained
reactors), which it currently cannot.
Load Balancing
Federates are currently mapped to hosts manually. It would be useful to have runtime
support for the automatic distribution of reactors and common parallel computing patterns
like MapReduce [55].

6.2

Applications

The work by Menard et al. [162] shows how the federated use of reactors (as explained in
Chapter 5) can be used to correct nondeterminism in a real-world application, namely a
brake assistant demonstrator application that is provided by the AUTOSAR consortium for
their new AUTOSAR AP framework2 . AUTOSAR AP is an attempt to accommodate the
integration of computationally demanding AI-driven control algorithms that are necessary
to achieve autonomous driving. While there has been a lot of attention for the robustness
of AI components themselves (e.g., the vulnerability of image classifiers to adversarial input [116]), how to confidently integrate such components into safety-critical systems remains
a formidable research question. We think that the balance that reactors strike between rigor
and flexibility provides a better match for these kinds of complex integration problems than
established models like actors, publish-subscribe systems, or shared memory architectures,
in which determinism is virtually unattainable, and testing is notoriously hard [204].
Other recent work [217] suggests that there could be a role for reactors in the software
for mobile communication systems such as 5G. The challenges in those kinds of system are
similar to the AI-based automotive applications in the sense that they are computationally
demanding, time sensitive, and highly dynamic.
Another application area in which reactors could prove useful is the realm of Programmable Logical Controllers (PLCs) [191], an old but tenacious technology that has seen
little innovation since the late 1980s. While technology trends towards more sophisticated
networks, multi-core architectures, and increasingly complex microprocessor architectures,
2

https://www.autosar.org/working-groups/adaptive-platform/

CHAPTER 6. CONCLUSION

127

the specialized programming model used in PLCs makes it difficult to accommodate and
take advantage of these technological advances. Reactors could help bridge this gap and
drive a new wave of innovation toward increased flexibility that does not compromise the
safety guarantees that PLCs are known and praised for.

6.3

Final Remarks

The results of this thesis comprise a formal model of reactors; a description of a polyglot
coordination language, compiler toolchain, and runtime system that is capable of delivering determinism in potentially complex and highly concurrent and potentially distributed
reactive systems; and a preliminary evaluation that suggests that the deterministic concurrency of reactors does not come at a prohibitive loss in performance. This is a remarkable
result because asynchronous and nondeterministic models of concurrent computation (e.g.,
actors [95], publish-subscribe [160], distributed shared memory [167]) have been pursued and
implemented in large part for their efficiency and performance in multi-core and distributed
software. The sacrifice of determinacy in these type of systems appears to be commonly
accepted as a necessary cost.
The work in this thesis charts a path forward toward testable and understandable concurrency that is also highly performant. While more work is necessary to draw a final conclusion
on this matter, we have started to lift the veil on what seems to be a false dichotomy between
determinism and the ability to effectively exploit parallelism. We have shown, however, that
preserving determinism imposes a cost in terms of latency, a trade-off that is brought to the
forefront by the relationship that reactors establish between logical time and physical time.
While the emphasis of reactors is on determinacy, asynchrony and nondeterminism can
be realized, through the use of physical actions. Our philosophy is that the interactions
between software components should be deterministic by default. In the reactor model, any
deviation from that default must either constitute an intentional behavior that is allowed
explicitly by the programmer, or it must be due to a fault condition that is to be addressed
at runtime.

128

Bibliography
