# Actor Model of Computation: Scalable Robust Information Systems (Carl Hewitt)

> Source: https://arxiv.org/abs/1008.1459 (PDF https://arxiv.org/pdf/1008.1459, version v38)
> Collected: 2026-12-06
> Published: 2010-08-09 (v1); v38 updated 2015-01-21

---

_Note: 75-page PDF (arXiv v38) converted with `pdftotext -layout`; only selected passages kept, verbatim (footnote markers, footnotes and page numbers as extracted)._

## Excerpt: Abstract and Fundamental concepts (pp. 1-4)

```text
Actor Model of Computation:
Scalable Robust Information Systems
Carl Hewitt

             This article is dedicated to Alonzo Church and Dana Scott.

The Actor Model is a mathematical theory that treats “Actors” as the universal
primitives of digital computation.

Hypothesis:i All physically possible computation can be directly
              implemented using Actors.

The model has been used both as a framework for a theoretical understanding
of concurrency, and as the theoretical basis for several practical
implementations of concurrent systems. The advent of massive concurrency
through client-cloud computing and many-core computer architectures has
galvanized interest in the Actor Model.
Message passing using types is the foundation of system communication:
        Messages are the unit of communication1
        Types enable secure communication with any Actor

When an Actor receives a message, it can concurrently:
  send messages to (unforgeable) addresses of Actors that it has;
  create new Actors;
  designate how to handle the next message it receives.
The Actor Model can be used as a framework for modeling, understanding, and
reasoning about, a wide range of concurrent systems. For example:
   Electronic mail (e-mail) can be modeled as an Actor system. Mail
      accounts are modeled as Actors and email addresses as Actor addresses.
   Web Services can be modeled with endpoints modeled as Actor
      addresses.
   Objects with locks (e.g. as in Java and C#) can be modeled as Actors.
   Functional and Logic programs can be implemented using Actors.
Actor technology will see significant application for integrating all kinds of
digital information for individuals, groups, and organizations so their
information usefully links together.


i
    This hypothesis is an update to [Church 1936] that all physically computable
     functions can be implemented using the lambda calculus. It is a consequence of
     the Actor Model that there are some computations that cannot be implemented in
     the lambda calculus.
                                            1
Information integration needs to make use of the following information system
principles:
        Persistence. Information is collected and indexed.
        Concurrency: Work proceeds interactively and concurrently,
         overlapping in time.
        Quasi-commutativity: Information can be used regardless of whether it
         initiates new work or become relevant to ongoing work.
        Sponsorship: Sponsors provide resources for computation, i.e.,
         processing, storage, and communications.
        Pluralism: Information is heterogeneous, overlapping and often
         inconsistent. There is no central arbiter of truth.
        Provenance: The provenance of information is carefully tracked and
         recorded.
The Actor Model is intended to provide a foundation for inconsistency robust
information integration. Inconsistencyi robustness is information system
performance2 in the face of continual pervasive inconsistencies---a shift from
the previously dominant paradigms of inconsistency denial3 and inconsistency
elimination attempting to sweep inconsistencies under the rug. Inconsistency
robustness is both an observed phenomenon and a desired feature.

The Actor Model is a mathematical theory of computation that treats “Actors”
as the universal primitives of concurrent digital computation [Hewitt, Bishop,
and Steiger 1973; Hewitt 1977]. The model has been used both as a framework
for a theoretical understanding of concurrency, and as the theoretical basis for
several practical implementations of concurrent systems.

Unlike previous models of computation, the Actor Model was inspired by
physical laws. It was also influenced by the programming languages Lisp
[McCarthy et. al. 1962], Simula-67 [Dahl and Nygaard 1967] and Smalltalk-
72 [Kay 1975], as well as ideas for Petri Nets [Petri 1962], capability systems
[Dennis and van Horn 1966] and packet switching [Baran 1964]. The advent
of massive concurrency through client-cloud computing and many-core
computer architectures has galvanized interest in the Actor Model [Hewitt
2009b].




i
    An inference system is inconsistent when it is possible to derive both a proposition
     and its negation.
       A contradiction is manifest when both a proposition and its negation are asserted
     even if by different parties, e.g., New York Times said “Snowden is a
     whistleblower.”, but NSA said “Snowden is not a whistleblower.”
                                           2
It is important to distinguish the following:
     • modeling arbitrary computational systems using Actors.i It is difficult
         to find physical computational systems (regardless of how
         idiosyncratic) that cannot be modeled using Actors.
     • securely implementing practical computational applications using
         Actors remains an active area of research and development.

Fundamental concepts
An Actor receives a messages, it can concurrently:4
     send messages to (unforgeable) addresses of Actors;
     create new Actorsii
     designate how to handle the next message it receives.

Decoupling the sender from the communications it sends was a fundamental
advance of the Actor Model enabling asynchronous communication and
control structures as patterns of passing messages [Hewitt 1977].

An Actor can only communicate with another Actor to which it has an
address.iii Addresses can be implemented in a variety of ways:
     direct physical attachment
     memory or disk addresses
     network addresses
     email addresses

The Actor Model is characterized by inherent concurrency of computation
within and among Actors, dynamic creation of Actors, inclusion of Actor
addresses in messages, and interaction only through direct asynchronous
message passing with no restriction on message reception order.

The Actor Model differs from its predecessors and most current models of
computation in that the Actor Model assumes the following:
    Concurrent execution in processing a message.
    The following are not required by an Actor: a thread, a mailbox, a
       message queue, its own operating system process, etc.iv


i
  An Actor can be implemented directly in hardware.
ii
    with new addresses
iii
    In the literature, an Actor address is sometimes called a “capability”[Dennis and
    van Horn 1966] because it provides the capability to send a message.
iv
    For example, if an Actor were required to have a mailbox then, the mailbox would
    be an Actor that is required to have its own mailbox…
```

## Excerpt: Actor addresses in messages; Indeterminacy and Quasi-commutativity; Locality and Security (pp. 4-6)

```text
computation. Also, the Actor Model is based on communication rather that a
global state with an associated memory model as in Turing Machines, CSP
[Hoare 1978], Java [Sun 1995, 2004], C++11 [ISO 2011], X86 [AMD 2011],
etc.

A natural development of the Actor Model was to allow Actor addresses in
messages. A computation might need to send a message to a recipient from
which it would later receive a response. The way to do this is to send a
communication which has the message along with the address of another Actor
called the customer along with the message. The recipient could then cause a
response message to be sent to the customer.

Of course, any Actor could be used as a customer to receive a response
message. By using customers, common control structures such a recursion, co-
routines, hierarchical parallelism, futures [Baker and Hewitt 1977, Hewitt
2011], etc. can be implemented.

Indeterminacy and Quasi-commutativity
The Actor Model supports indeterminacy because the reception order of
messages can affect future behavior.

Operations are said to be quasi-commutative to the extent that it doesn’t matter
in which order they occur. To the extent possible, quasi-commutativity is used
to reduce indeterminacy.
Locality and Security
Locality and security are important characteristics of the Actor Model[Baker
and Hewitt 1977].7
Locality and security mean that in processing a message: an Actor can send
messages only to addresses for which it has information by the following
means:
    1. that it receives in the message
    2. that it already had before it received the message
    3. that it creates while processing the message.

In the Actor Model, there is no hypothesis of simultaneous change in multiple
locations. In this way it differs from some other models of concurrency, e.g.,
                                      5
the Petri net model in which tokens are simultaneously removed from multiple
locations and placed in other locations.
The security of Actors can be protected in the following ways:
    hardwiring in which Actors are physically connected
    every-word-tagged memory.
    virtual machines as in Java virtual machine, Common Language
       Runtime, etc.
    signing and/or encryption of Actors and their addresses
A delicate point in the Actor Model is the ability to synthesize the address of
an Actor. In some cases security can be used to prevent the synthesis of
addresses in practice using the following:
     every-word-tagged memory
     signing and encryption of messages

```

## Excerpt: Axioms of locality; arbiters and indeterminacy (pp. 36-38)

```text
because the sender of a message is not intrinsic to the semantics of a
communication.34
In contrast to previous global state model, computation in the Actor Model is
conceived as distributed in space where computational devices called Actors
communicate asynchronously using addresses of Actors and the entire
computation is not in any well-defined state.35 The local state of a serialized
Actor is defined when it receives a message and at other times may be
indeterminate.




                                       37
Axioms of locality including Organizational and Operational hold as follows:
     Organization: The local storage of an Actor can include addresses
      only
     1. that were provided when it was created
     2. that have been received in messages
     3. that are for Actors created here
     Operation: In response to a message received, an Actor can
      1. create more Actors
      2. send messagesi to addresses in the following:
           the message it has just received
           its local storage
      3. update its local storage for the next message
In concrete terms for Actor systems, typically we cannot observe the details by
which the order in which an Actor processes messages has been determined.
Attempting to do so affects the results. Instead of observing the internals of
arbitration processes of Actor computations, we await outcomes.36
Indeterminacy in arbiters produces indeterminacy in Actors.ii
                                           Inverter




              Input1
                             Nand
                                                       Nor          Output1

                         `



                                          Nxor




                                                       Nor          Output2
                             Nand
              Input2

                                           Inverter




                        Arbiter Concurrency Primitive37
After the above circuit is started, it can remain in a meta-stable state for an
unbounded period of time before it finally asserts either Output1 or Output2. So
there is an inconsistency between the nondeterministic state model of
computation and the circuit model of arbiters.38
The internal processes of arbiters are not public processes. Attempting to
observe them affects their outcomes. Instead of observing the internals of
arbitration processes, we necessarily await outcomes. Indeterminacy in arbiters



i
   Likewise the messages sent can contain addresses only
        1. that were provided when the Actor was created
        2. that have been received in messages
        3. that are for Actors created here
ii
   The dashed lines are used only to disambiguate crossing wires.
                                         38
produces indeterminacy in Actors. The reason that we await outcomes is that
we have no realistic alternative.
The Actor Model integrated the following:
     the lambda calculus
     interrupts
```
