# The Semantics of a Simple Language for Parallel Programming (Kahn, IFIP 74)

> Source: https://www.cs.columbia.edu/~sedwards/papers/kahn1974semantics.pdf
> Collected: 2026-12-02
> Published: 1974

Note: Gilles Kahn, Information Processing 74 (Proc. IFIP Congress 74), North-Holland, 1974,
pp. 471-475. The PDF is a scan without a text layer. The excerpts below were transcribed by
reading page images. Underlining in the original is not reproduced.

## Abstract (p. 471)

> In this paper, we describe a simple language for parallel programming. Its semantics is
> studied thoroughly. The desirable properties of this language and its deficiencies are
> exhibited by this theoretical study. Basic results on parallel program schemata are given. We
> hope in this way to make a case for a more formal (i.e. mathematical) approach to the design of
> languages for systems programming and the design of operating systems.

## Section 1 (p. 471): the wait primitive

> The body of a process is an usual Algol program except for invocation of wait on an input line
> (e.g. at (4)) or send a variable on a line of compatible type (e.g. at (5)). The process stays
> blocked on a wait until something is being sent on this line by another process, but nothing
> can prevent a process from performing a send on a line.
> In other words, processes communicate via first-in first-out (fifo) queues.

## Section 2 "Parallel computation" (pp. 471-472)

> Informally speaking, a parallel computation is organized in the following way: some
> autonomous computing stations are connected to each other in a network by communication lines.
> Computing stations exchange information through these lines. A given station computes on data
> coming along its input lines, using some memory of its own, to produce output on some or all of
> its output lines. It is assumed that:
> i) Communication lines are the only way by which computing stations may communicate.
> ii) A communication line transmits information within an impredictable but finite amount of
> time.
> Restrictions are imposed on the behaviour of computing stations:
> iii) At any given time, a computing station is either computing or waiting for information on
> one of its input lines.
> iv) Each computing station follows a sequential program. (We call here sequential program what
> is usually called a program elsewhere).
> Remarks: first, since several computing stations may be computing simultaneously, this model
> indeed exhibits some form of parallelism. Second, restriction iii) means that a computing
> station cannot be waiting on data coming from one or another of its input lines, or
> alternately that no two computing stations are allowed to send data on the same channel.
> Third, we do not restrict the computing stations to have a finite memory.

## Section 2.2.1 "Outline" (p. 472)

> Edges in a schema are thought of as pipes: each edge is able to carry data of a given type
> D (e.g. integer, boolean, pointer, procedure etc...).
> An observer placed on the line witnesses its traffic, a (possibly infinite) sequence of objects
> of type D: it is called the history of the line. Since a computing station has its own memory,
> it is not a partial function from the domains of the inputs into the domain of the outputs, but
> rather a function from the histories of its input lines into the histories of its output lines.

## Section 2.2.4 "Continuous mappings" (p. 472)

> A mapping f from a complete partial order A into a complete partial order B is continuous iff,
> for any increasing chain a of A
> f(lim_A a) = lim_B f(a)
> Note that a continuous mapping is also monotonic, i.e. x ≤ y => f(x) ≤ f(y)

## Section 2.2.5 "Computing stations" (pp. 472-473)

> We are now ready to interpret the nodes in a parallel schema. To each node with input lines
> carrying data in D1, D2, ..., Dn and producing data in D'1, D'2, ... D'p we associate p
> continuous functions from D1^ω x D2^ω x ... Dn^ω into (respectively) D'1^ω, D'2^ω, ... D'p^ω.

> The restriction of the interpretation of nodes to continuous functions can be understood in
> concrete terms:
> a) Monotonicity means that receiving more input at a computing station can only provoke it to
> send more output. Indeed this a crucial property since it allows parallel operation: a machine
> need not have all of its input to start computing, since future input concerns only future
> output.
> b) Furthermore continuity prevents any station from deciding to send some output only after it
> has received an infinite amount of input.
> Any process written in the simple programming language of section 1. corresponds to a set of
> continuous functions.

## Section 3 "Fixpoint equations" (p. 473)

> Rather than studying the behaviour of a complex machine, we want to study the properties of the
> solution of a set of equations. To each parallel program (i.e. interpreted schema) we associate
> a set Σ_P of equations on sequence domains in such a way that a set of sequences is a possible
> solution of the system iff it is a possible set of histories for the communication's lines of
> the program.

> Clearly, the histories of the lines of the program P have to satisfy the system Σ_P. Σ_P is a
> set of fixpoint equations over c.p.o.'s, where the operators are continuous. It is a
> well-known mathematical result (see for example Milner [6]) that such a system admits a unique
> minimal solution. It is outside the scope of this paper to show that this minimal solution
> constitutes indeed the vector of histories of the communication's lines, given a suitable
> implementation. Such a proof can be found in Cadiou [5] in a similar set up.

## Section 6 "Discussion and conclusion" (p. 475)

> The kind of parallel programming we have studied in this paper is severely limited: it can
> produce only determinate programs. We argue however that:
> i) large parts of operating systems are written so as to be determinate. The method of
> monitors advocated by Hoare narrows down the possible locations of non-determinacy.
> ii) the primitives wait and send x on y that we studied are not too far from reality as
> exemplified by [1],[3],[4].
> iii) We do not think it is impossible to extend the theory to non-determinate parallel
> programs, although how to satisfactorily do so is far from obvious.
> iv) The programming language we have introduced can be extended by adding new primitive
> processes (i.e. that cannot be programmed as processes with wait and send). A typical such
> process is WARN (integer in X,Y ; logical out Z) that sends a true value on its output line
> each time some integer is received on either of its input lines. The only condition to be
> verified by the new primitive processes, and verified by WARN, is that the history of the
> output line be a continuous function of the histories of the input lines.

> Looking now at the merits of our approach, we see the essential one as the eradication of the
> notion of state of a complex system. More precisely, in Lauer [13] and Gilbert [14] for
> example, a system is thought of as having a huge "state vector" and making nondeterministic
> transitions from state to state. This view leads to proofs growing exponentially with the
> number of processes (we grow linearly) and is blind to the structure of the system, making the
> proofs counter-intuitive. Furthermore is cannot deal with an unbounded number of processes,
> something we get almost "for free". Our proofs can be checked mechanically in LCF [8], another
> non negligible advantage since they will often be tedious but without great mathematical depth.

> Our last conclusion is to recall a principle that has been so often fruitful in Computer
> Science and that is central to Scott's theory of computation: a good concept is one that is
> closed
> 1. under arbitrary composition
> 2. under recursion.
