# What Are Race Conditions? Some Issues and Formalizations (Netzer & Miller, LOPLAS 1992)

> Source: https://ftp.cs.wisc.edu/paradyn/papers/what-are-races.pdf
> Collected: 2026-12-02
> Published: 1992-03

Robert H. B. Netzer, Barton P. Miller, University of Wisconsin-Madison. ACM Letters on Programming
Languages and Systems 1(1), March 1992, pp. 74-88. DOI 10.1145/130616.130623. Also UW TR 1014
(1991). Text is verbatim from an OCR'd scan (pdftotext); OCR glitches kept, formulas garbled
("~", "%" stand for ordering / concurrency symbols in the original).

## Abstract

> In shared-memory parallel programs that use explicit synchronization, race conditions result when
> accesses to shared memory are not properly synchronized. Race conditions are often considered to
> be manifestations of bugs, since their presence can cause the program to behave unexpectedly,
> Unfortunately, there has been little agreement in the literature as to precisely what constitutes
> a race condition. Two different notions have been implicitly considered: one pertaining to
> programs intended to be deterministic (which we call general races) and the other to
> nondeterministic programs containing critical sections (which we call data races). However, the
> differences between general races and data races have not yet been recognized. This paper
> examines these differences by characterizing races using a formal model and exploring their
> properties. We show that two variations of each type of race exist: feasible general races and
> data races capture the intuitive notions desired for debugging and apparent races capture less
> accurate notions implicitly assumed by most dynamic race detection methods. We also show that
> locating feasible races is an NP-hard problem, implying that only the apparent races, which are
> approximations to feasible races, can be detected in practice. [...]

## 1. Introduction (results list, excerpt)

> (1) Two fundamentally different types of races, that capture different kinds of bugs in different
> classes of parallel programs, can occur. General races cause nondeterministic execution and are
> failures in programs intended to be deterministic. Data races cause nonatomic execution of
> critical sections and are failures in (nondeterministic) programs that access and update shared
> data in critical sections. [footnote 2]

Footnote 2:

> There is some controversy over terminology that is the most descriptive. In place of data race
> and general race, atomicity race and determinacy race have also been suggested.

> (5) Debugging race conditions in programs intended to be deterministic is inherently more
> difficult than in nondeterministic programs. Races that cause nonatomic execution of critical
> sections (data races) are "local" properties of the execution and can be detected directly from
> an execution trace. In contrast, races that cause nondeterministic execution (general races) are
> "global" properties of the program whose detection requires analyzing the entire execution to
> compute alternative event orderings possibly exhibited by the program.

> [...] We can be confident that execution was deterministic only if exhaustive race detection
> shows an absence of general races (and this is efficient only for programs using synchronization
> incapable of implementing mutual exclusion).

## 2. Examples

Data races:

> One purpose of adding explicit synchronization to shared-memory parallel programs is to implement
> critical sections, which are blocks of code intended to execute as if they were atomic. Atomic
> execution means that the final state of variables read and written in the section depends only
> upon their initial state at the start of the section and upon the operations performed by the
> code (and not operations performed by another process). Bernstein's conditions state that atomic
> execution is guaranteed if shared variables that are read and modified by the critical section
> are not modified by any other concurrently executing section of code [3]. A violation of these
> conditions has typically been called a data race [...] or access anomaly [...]. We prefer the term
> data race.

General races:

> Even though programs like the one in Figure 1 may contain critical sections, they are often
> intended to be nondeterministic (e.g., the order of deposits and withdrawals may occur
> unpredictably, depending on how fast the tellers type). However, other classes of programs are
> intended to be completely deterministic, and a different type of race condition pertains to such
> programs. In these programs, synchronization provides determinism by forcing all accesses to the
> same shared resource to always execute (on a given input) in a specific order. For a given input,
> all executions of such programs always produce the same result, regardless of any random timing
> variations among the processes in the program (e. g., due to unpredictable interrupts, or other
> programs that may be executing on the same processors). Nondeterminism is generally introduced
> when the order of two accesses to the same resource is not enforced by the program's
> synchronization. The existence of two such unordered accesses has been called a race condition
> [9, 10, 26], access anomaly [12], critical race [13], or harmful shared-memory access [24]. For a
> more consistent terminology, we propose the term general race, since such a race is more general
> than a data race.

> The notion of a data race is needed to discover critical sections that were not implemented
> properly (i.e., those whose atomicity may have failed). The notion of a general race is needed to
> discover potential nondeterminism anywhere in the program execution. Data races alone will not
> suffice for these purposes, since a program can exhibit no data races but still be
> nondeterministic. General races alone will not suffice, since general races that are not data
> races are not always failures. [...] For example, the no-data-race version of Figure 1 executes
> nondeterministically, depending on when commands are entered by the tellers. This version
> correctly exhibits no data races (its critical sections execute atomically), even though it is
> nondeterministic.

> General races and data races also pertain to different classes of parallel programs. General
> races are typically of interest for programs in which determinism is implemented by forcing all
> shared-memory accesses (to the same location) to occur in a specific order. Many scientific
> programs fall into this category (e.g., those constructed by many automatic parallelization
> techniques). In contrast, data races are typically of interest for asynchronous programs.
> Programs using shared work-pools fall into this category. They are not intended to be
> deterministic, but critical sections (that access shared data) are still expected to behave
> atomically.

Summary of Emrath & Padua (secondary account of [9]):

> Emrath and Padua have also characterized different types of race conditions but have only
> addressed programs intended to be deterministic [9]. They considered four levels of
> nondeterminism of a program (on a given input). Internally deterministic programs are those whose
> executions on the given input exhibit no general races. Externally deterministic programs exhibit
> general races, but they do not cause the final result of the program to change from run to run.
> Associatively nondeterministic programs exhibit general races only between associative arithmetic
> operations and are externally nondeterministic only because of roundoff errors (different runs
> can produce different roundoff errors). Finally, completely nondeterministic programs are those
> exhibiting general races that do not fall into one of the above categories. Our work complements
> these characterizations by also considering nondeterministic programs and data races, and by
> using a formal framework.

Note: Emrath & Padua themselves say "determinate"; Netzer & Miller restate it as "deterministic".

## 4.1 General Races and Data Races

> Intuitively, a general race potentially introduces nondeterminism and exists in a program
> execution P if two events a and b have data conflicts and their access order is not "guaranteed"
> by the execution's synchronization. A data race potentially causes the atomicity of critical
> sections to fail and exists if a and b either execute concurrently or have the potential of doing
> so.

> Definition 4.1. A general race (a, b) over F exists iff
> (1) a data conflict exists in P between a and b, and
> (2) there exists a program execution, P' = (E', ->, ->) in F, such that a, b in E' and
> (a) b -> a if a -> b, or (b) a -> b if b -> a, or (c) a || b.
> Condition (2) is true if a and b can occur in an order opposite as in P or concurrently; these
> cases capture the notion that the execution order among a and b is not "guaranteed."

> Definition 4.2. A data race (a, b) over F exists iff
> (1) a data conflict exists in P between a and b, and
> (2) there exists a program execution, P' = (E', ->, ->) in F, such that a, b in E' and a || b.

(Arrows and "||" are a reconstruction of garbled OCR symbols for "temporally ordered before" and
"concurrent".)

## 4.2 Feasible Races

> Definition 4.3. A feasible general race (a, b) exists iff a general race (a, b) over F_DIFF
> exists. A feasible data race (a, b) exists iff a data race (a, b) over F_DIFF exists.

> [...] We have proven that deciding these membership problems is NP-hard (no matter what type of
> synchronization the program uses) and that locating feasible races is also NP-hard [19, 21].
