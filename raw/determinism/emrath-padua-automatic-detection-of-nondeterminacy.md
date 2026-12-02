# Automatic Detection of Nondeterminacy in Parallel Programs (Emrath & Padua, PADD 1988)

> Source: https://dl.acm.org/doi/10.1145/68210.69224
> Collected: 2026-12-02
> Published: 1988-05

Perry A. Emrath, David A. Padua. Center for Supercomputing Research and Development, University of
Illinois at Urbana-Champaign. Proceedings of the 1988 ACM SIGPLAN and SIGOPS Workshop on Parallel
and Distributed Debugging (PADD '88), pp. 89-99. Also SIGPLAN Notices 24(1), Jan 1989.
Text below is verbatim from the ACM DL PDF (OCR'd scan, pdftotext). OCR glitches are kept
("determinaey" = determinacy, "czternally" = externally). Code examples are partly garbled by OCR.

## 1. Introduction (excerpt)

> A programmer may overlook the need for synchronization instructions, or may (by mistake) write
> them in the wrong order. A program with such errors in synchronization will most likely be
> non-determinate, that is, different runs (with the same input data) may compute different
> results. Most likely, such a program would be incorrect, but the problem of debugging this kind
> of error is extremely difficult, and few tools, if any, are available for attacking such errors.

> Our goal is to develop methods and tools for detecting non-determinacy in parallel programs at
> the source level. [...] If a programmer decides at the outset that his parallel program should be
> determinate by design, then tools to automatically detect non-determinacy can be used first in
> order to debug timing and synchronization errors. This phase would leave the programmer with a
> program that is ensured to be determinate, although not necessarily correct. The second phase
> might be to utilize an interactive break-point debugger fo find, for example, arithmetic or
> logical errors. This can be done with assurance that timing differences will not affect results
> and that debugging sessions are repeatable.

> In some cases, non-determinacy may be intentional, for example, when the program implements an
> asynchronous algorithm [Kung76]. It is also clearly an integral aspect of operating systems,
> real-time systems, and process control. However, we believe many application programs, including
> parallel ones, are designed to be determinate.

## 2. Non-Determinacy

> In the field of computer science, the term determinaey usually refers to the property of
> repeatability. Likewise, a non-de terminate system is one that exhibits non-repeatability,
> generating different results when started with exactly the same inputs. For our purposes, we are
> concerned with this notion of determinacy as applied to explicitly parallel programs. However,
> there is more to the problem of creating a correct parallel program than making it determinate.
> A determinate program may not be correct, and in some cases, a non-determinate program may be
> correct, being designated as such by the designer, implementor, tester, or user of the program.

> When discussing the determinacy of a program, we may need to know something about the input
> data. A program may be determinate for some input data set, but non-determinate for a different
> input.

> As programmers considering the task of developing parallel programs, we feel that it is useful to
> refine the notion of determinacy beyond that of a Boolean property. From a theoretical viewpoint,
> it is clear that a program, treated as a black box, is either determinate or nondeterminate,
> possibly depending on the input data. Either the program always leads to the same results, or it
> can be demonstrated or proven that different results are possible. But from a practical point of
> view, we wish to further divide these cases. We consider a determinate program to be in one of
> two distinct classes, which we call internally and czternally determinate. Non-determinate
> programs are divided into classes we call associatively and completely non-determinate.

### Races as the cause

> The cause of non-determinacy in a parallel program is the existence of races. A race exists when
> two statements in concurrent threads access the same variable in a conflicting way and there is
> no way to guarantee execution ordering. Accesses conflict if they are not both reads, that is,
> one statement is reading the variable and the other is writing it, or both are writing it. If a
> race occurs irrespective of the input data, it is called a conclusiue [conclusive] race and
> causes a conclusive nondeterminacy. If a race may occur for certain values of input but not for
> others, it is called an input-dependent race and leads to an inputdependent non-determinacy.

### Internally determinate

> We call a program internally determinate if (and only if) the sequence of instructions each
> thread executes, along with the values of operands (variables) used by each instruction, is
> determinate. No races exist in such a program. This does not imply that the overall state of the
> program variable space is determinate.

Example (2): a `doall I=1,2` loop where iteration I sets `K(I) = I*I`.

> is internally determinate, because the I-th thread of the loop will always change K(I) from 0 to
> I squared, but on some runs the array K may go through the sequence {(0,0), (1,0), (1,4)}, while
> on other runs K may go through the sequence {(0,0), (0,4), (1,4)}. The condition of determinate
> operands must hold even for variables that are shared with other threads. It follows that the
> sequence of values each (shared) elemental variable takes is determinate, and hence also the
> output of the program.

> It should be clear that a program in which no two concurrent threads ever access the same
> variable is internally determinate. [...] When actual sharing of variables does occur between
> threads, internal determinacy can still be achieved through the correct placement of appropriate
> synchronization instructions.

### Externally determinate

> We call a program externally determinate if its output is determinate, but the program is not
> internally determinate. Races may exist, but the program will always produce the same output.
> Externally determinate programs generally arise when commutative and associative operations are
> performed on shared variables.

Example (3): `doall I=1,N; P(a); M=M+I; V(a); enddo; print M`.

> This program will always output the sum of the first N integers, but there are N! possible
> sequences of values taken on by M. There are races between the read of M in one iteration and
> the write of M in another, and also between the writes of M by different iterations. But the P
> and V synchronizations guarantee that iterations do not interfere with each other, By the
> associativity and commutativity of integer addition, the final result is determinate.
> Programs that are externally determinate, as opposed to internally determinate ones, will be more
> difficult to debug using traditional (e.g. breakpoint) debugging techniques. However, many useful
> programs may be externally determinate, and tools to verify that a program is so rather than
> being non-determinate should prove very helpful.

### Associatively non-determinate

> We call a program associatively non-determinate if the output is non-determinate because of only
> this effect. That is, the program would be externally determinate if floating point operations
> could be done with infinite precision, but in reality the output is non-determinate because of
> the nonassociativity of the hardware floating point operations.

> Some parallel numerical programs will be associatively non-determinate, and yet will be
> considered correct programs. Generally, such programs should give very close to the same output
> on different runs, there being a bound on the amount of variance possible.

### Completely non-determinate

> Programs that don't satisfy any of the above mentioned conditions are called completely
> nondeterminate. They have non-determinate output, and the range of the output values is not
> bounded by the nature of the operations performed, but by the timing of different operations on
> shared variables.

> As shown in the introduction, the determinacy class a program belongs to may depend on the input
> data. For example, the completely nondeterminate program above is only so for input values
> greater than one. For values less than or equal to one, it is internally determinate.

### Message passing aside

> [...] we will not address the message passing paradigm, except to note that a receiving buffer in
> a thread behaves much like a shared variable that is to be written by many other threads. While
> the time at which a receiving buffer is filled may be controlled, the ordering of messages may
> not be determinate, just as when writing into a shared variable.
