# Toward a Formal Semantic Framework for Deterministic Parallel Programming (Lu & Scott, WoDet 2011)

> Source: https://www.cs.rochester.edu/u/scott/papers/2011_wodet.pdf
> Collected: 2026-12-02
> Published: 2011-03

Li Lu, Michael L. Scott, University of Rochester. 2nd Workshop on Determinism and Correctness in
Parallel Programming (WoDet), Newport Beach, CA, March 2011 (position paper; PDF footer dated
2011/2/28). A short version with the same title appeared at DISC 2011 (brief announcement):
https://cs.rochester.edu/u/scott/papers/2011_disc.pdf. The task brief called it "Toward a formal semantics
for determinism"; this is the paper meant.

## Abstract

> Deterministic parallelism has become an increasingly attractive concept: a deterministic parallel
> program may be easier to construct, debug, understand, and maintain. However, there exist many
> different definitions of "determinism" for parallel programming. Many existing definitions have
> not yet been fully formalized, and the relationships among these definitions are still unclear.
> We argue that formalism is needed, and that history-based operational semantics -- as used, for
> example, to define the Java and C++ memory models -- provides a useful lens through which to view
> the notion of determinism. As a first step, we suggest several history-based definitions of
> determinism. We discuss some of their comparative advantages, note containment relationships
> among them, and identify programming idioms that support them. We also propose directions for
> future work.

## 1. Introduction

> Determinism is touted as a way to simplify parallel programming -- to make it easier to
> understand what a parallel program does. At the very least, determinism suggests that a given
> parallel program -- like a sequential program under most semantic models -- should always produce
> the same output when run with the same input.

> We believe, however, that it needs to mean more than this -- that runs of a deterministic program
> on a given input should not only produce the same output: they should produce it in the same way.
> By analogy to automata theory, a deterministic Turing machine doesn't just compute a single-valued
> function: it takes a uniquely determined action at every step along the way.

> For real-world parallel programs, computing "in the same way" may be defined in many ways.
> Depending on context, we may expect that repeated runs of a deterministic program will consume
> (more or less) the same amount of time and space; that they will display the same observable
> intermediate states to a debugger; that the number of code paths requiring separate testing will
> be linear in the number of threads (rather than exponential); or that the programmer will be able
> to straightforwardly predict the impact of source code changes on output or on time and space
> consumption.

> An implementation maps source programs to sets of low-level target executions on some real or
> virtual machine. The implementation is correct only if, for every target execution, there exists
> a corresponding program execution that performs the same external actions, in the same order.

> In the strictest sense of the word, a deterministic parallel program would be one whose
> semantics, on any given input, consists of only a single program execution, to which any legal
> target execution would have to correspond. In practice, this definition may prove too
> restrictive. [... shared-allocator example ...] Since I presumably don't care what the order is, I
> may wish to allow arbitrary executions that differ only in the order realized, while still saying
> that my program is deterministic.

> In general, we suggest, it makes sense to say that a program is deterministic if all of its
> program executions on a given input are equivalent in some well-defined sense. A language may be
> said to be deterministic if all its programs are deterministic. Even for a nondeterministic
> language, an implementation may be deterministic if all the target executions of a given program
> on a given input correspond to program executions that are mutually equivalent. For all these
> purposes, the definition of determinism amounts to an equivalence relation on program executions.

> We contend that history-based semantics provides a valuable lens through which to view the notion
> of determinism. By specifying semantics in terms of thread histories, we capture the notion of
> "computing in the same way" -- not just computing the same result. We also accommodate programs
> (e.g., servers) that are not intended to terminate. By separating semantics
> (source-to-program-execution) from implementation (source-to-target-execution), we fix the level
> of abstraction at which determinism is expected, and, with an appropriate definition of
> "equivalence," we codify what determinism means at that level.

> From an implementation perspective, history-based semantics differentiates between things that
> are required to be deterministic and things that an implementation might choose to make
> deterministic. This perspective draws a sharp distinction between projects like DPJ [4], which
> can be seen as constraining the set of program executions, and projects like DMP [7], CoreDet
> [2], Kendo [11] and Grace [3], which can provide deterministic execution even for pthread-ed
> programs in C. (Additional projects, such as Rerun and DeLorean [9], are intended to provide
> deterministic replay of a program whose initial run is more arbitrary.)

## 2. Example Definitions of Equivalence

> For the purposes of this position paper, we define an execution to be a 3-tuple
> E : (OP, <p, <s), where OP is the set of operations, <p is the program order, and <s is the
> synchronization order. [...] Happens-before order, <hb, is the irreflexive transitive closure of
> <p and <s. [...] An execution is data-race free if all conflicting operations are ordered by <hb.
> Input and output operations are known as external events. [...] We use ext(E) to represent the
> sequence of external operations in E, without their thread ids.

> Singleton. Executions E1 : (OP1, <p1, <s1) and E2 : (OP2, <p2, <s2) are said to be equivalent if
> and only if OP1 = OP2, <p1 = <p2, and <s1 = <s2.
> Singleton uses the strictest possible definition of determinism: there must be only one possible
> execution for a given program and input.

> Dataflow. Executions E1 and E2 are said to be equivalent if and only if there is a one-one mapping
> (bijection) between OP1 and OP2 that preserves (1) the content other than thread id in every
> operation and (2) the reads-see-writes relationship induced by <p and <s.
> As its name suggests, Dataflow defines E1 and E2 to be equivalent if and only if they see the same
> flow of values among their operations. [...] Note that we do not require either <p1 = <p2 or
> <s1 = <s2, nor do we require that the executions be data-race free.

> SyncOrder. Executions E1 and E2 are said to be equivalent if and only if OP1|s = OP2|s and
> <s1 = <s2.
> SyncOrder requires only that there be a fixed pattern of synchronization among threads [...]
> if executions are data-race free (something that SyncOrder does not require), then they are also
> sequentially consistent [1], so E1 =SyncOrder E2 and E1, E2 in DRF --> E1 =Dataflow E2.

> ExternalEvents. Executions E1 and E2 are said to be equivalent if and only if ext(E1) = ext(E2).
> ExternalEvents is the most widely accepted language-level definition of determinism. It
> guarantees that program executions look "the same" from the outside world on multiple executions
> with the same input.

> FinalState. Executions E1 and E2 are said to be equivalent if and only if (1) they have the same
> sets of variables, (2) they both terminate, and (3) for every variable (including the output
> vector), each final write (each write for which there is no later write to the same variable
> under <hb) assigns the same value.
> Like ExternalEvents, FinalState says nothing about how E1 and E2 compute. It requires only that
> final values be the same.

## 3.1 Comparative Advantages (excerpts)

> Singleton [...] On the down side, Singleton requires target executions of a given program on a
> given input to be identical in every program-execution-level detail. [...] Singleton also has the
> disadvantage of ruling out "benign" differences of any kind among program executions.

> ExternalEvents can be seen as a looser version of both Dataflow and SyncOrder. It requires
> agreement only on external actions; the set of operations, their distribution among threads, and
> their order can all vary among equivalent executions. [...] Because its internal computation is
> entirely unconstrained, however, it seems much less appropriate for repetitive debugging. [...]
> In the fully general case, of course, the output-equivalence of programs is undecidable.

> The appeal of ExternalEvents lies in its generality. If output is all one cares about, it affords
> the language designer and implementor maximum flexibility. [...] For users with a strong interest
> in predictable performance and resource usage, debugability, and maintainability, however,
> ExternalEvents may not be enough.

> FinalState is essentially a variant of ExternalEvents restricted to programs that terminate.

## 3.2 Containment Properties

> If region S is contained in region L, then every set of executions that are equivalent under
> definition S are equivalent under definition L as well; that is, S is a stricter and L a looser
> definition.

> Theorem 1. Singleton is contained in Dataflow, SyncOrder, and ExternalEvents.
> Theorem 2. Singleton, Dataflow, SyncOrder, and FinalState are all contained in ExternalEvents.
> Theorem 3. There are sets of executions that are equivalent under Dataflow but not under
> SyncOrder. [...] It corresponds to programs containing benign synchronization races.
> Theorem 4. There are sets of executions that are equivalent under SyncOrder but not under
> Dataflow. [...] It corresponds to programs containing benign data races.
> Theorem 5. Singleton, Dataflow, and SyncOrder all have nontrivial intersections with FinalState.

## 3.3 Programming Languages and Idioms

> Independent Split-Merge (Region "A" -- Singleton in Figure 2.) [...] concurrent tasks access
> disjoint sets of variables. [...] the execution of a given program on a given input will be
> uniquely determined.

> Bag of Independent Tasks (Region "B" -- Dataflow \ SyncOrder in Figure 2.) [...] The resulting
> executions will have isomorphic data flow [...] but their synchronization orders will vary with
> the order in which they access the bag of tasks.

> Parallel Iterator with Reduction (Region "C" -- ExternalEvents \ (Dataflow u SyncOrder) in Figure
> 2.) Consider a language with explicit support for reduction by commutative functions. The order
> of updates is not fixed, leading to executions with different synchronization orders and data
> flow, but only a single result. It seems plausible that we might wish to call programs in such a
> language "deterministic."

## 4. Conclusions and Future Work (excerpt)

> For the most part, we have concerned ourselves in this position paper with deterministic
> semantics, which map a source program and its input to a set of program executions that are
> mutually equivalent. We also need to consider deterministic implementations, which map a source
> program and its input to a set of target executions whose corresponding program executions are
> mutually equivalent -- even when the semantics includes other, non-equivalent program executions.
