# DMP: Deterministic Shared Memory Multiprocessing (Devietti, Lucia, Ceze, Oskin, ASPLOS 2009)

> Source: https://homes.cs.washington.edu/~luisceze/publications/asplos004-devietti.pdf
> Collected: 2026-12-02
> Published: 2009-03

Joseph Devietti, Brandon Lucia, Luis Ceze, Mark Oskin. University of Washington. ASPLOS '09,
March 7-11, 2009, Washington, DC. (Two-column abstract re-ordered from pdftotext output; words
unchanged.)

## Abstract

> Current shared memory multicore and multiprocessor systems are nondeterministic. Each time these
> systems execute a multithreaded application, even if supplied with the same input, they can
> produce a different output. This frustrates debugging and limits the ability to properly test
> multithreaded code, becoming a major stumbling block to the much-needed widespread adoption of
> parallel programming.
> In this paper we make the case for fully deterministic shared memory multiprocessing (DMP). The
> behavior of an arbitrary multithreaded program on a DMP system is only a function of its inputs.
> The core idea is to make inter-thread communication fully deterministic. Previous approaches to
> coping with nondeterminism in multithreaded programs have focused on replay, a technique useful
> only for debugging. In contrast, while DMP systems are directly useful for debugging by offering
> repeatability by default, we argue that parallel programs should execute deterministically in the
> field as well. [...]

## 1. Introduction (excerpt)

> One of the major challenges is that current multicores execute multithreaded code
> nondeterministically [12]: given the same input, threads can interleave their memory and I/O
> operations differently in each execution.

> We begin by providing a precise definition of what it means to execute deterministically (Section
> 2). A key insight of this definition is that multithreaded execution is deterministic if the
> communication between threads is deterministic.

## 2.1 A Definition of Deterministic Parallel Execution

> We define a deterministic shared memory multiprocessor system as a computer system that: (1)
> executes multiple threads that communicate via shared memory, and (2) will produce the same
> program output if given the same program input. This definition implies that a parallel program
> running on a DMP system is as deterministic as a single-threaded program.

> The most direct way to guarantee deterministic behavior is to preserve the same global
> interleaving of instructions in every execution of a parallel program. However, several aspects
> of this interleaving are irrelevant for ensuring deterministic behavior. It is not important which
> global interleaving is chosen, as long as it is always the same. Also, if two instructions do not
> communicate, their order can be swapped with no observable effect on program behavior. What turns
> out to be the key to deterministic execution is that all communication between threads must be
> precisely the same for every execution. This guarantees that the program always behaves the same
> way if given the same input.

> Guaranteeing deterministic inter-thread communication requires that each dynamic instance of an
> instruction (consumer) read data produced from the same dynamic instance of another instruction
> (producer). Producer and consumer need not be in the same thread, so this communication happens
> via shared memory. Interestingly, there are multiple global interleavings that lead to the same
> communication between instructions, they are called communication-equivalent interleavings
> (Figure 1). In summary, any communication-equivalent interleaving will yield the same program
> behavior. To guarantee deterministic behavior, then, we need to carefully control only the
> behavior of load and store operations that cause communication between threads.

## 3 (excerpt) Deterministic serialization

> The easiest way to accomplish this is to allow only one processor at a time to access memory in a
> deterministic order. This process can be thought of as a memory access token being
> deterministically passed among processors. We call this deterministic serialization of a parallel
> execution (Figure 4(b)). Deterministic serialization guarantees that inter-thread communication is
> deterministic by preserving all pairs of communicating memory instructions.

## Section 5/6 note

> Note that even if execution behavior is deterministic, performance may not be deterministic.

## Collector note

Definition is output-based ("same program output if given the same program input"), but the
mechanism fixes internal communication (= Lu & Scott "Dataflow" equivalence; Emrath & Padua
"internally determinate" for any program, races included).
