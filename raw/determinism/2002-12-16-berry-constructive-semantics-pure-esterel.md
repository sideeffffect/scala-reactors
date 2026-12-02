# The Constructive Semantics of Pure Esterel, Draft Version 3 (Gérard Berry): reactivity, determinism, strong determinism

> Source: https://www.college-de-france.fr/sites/default/files/documents/gerard-berry/UPL1145408506344059076_Berry_EsterelConstructiveBook.pdf
> Collected: 2026-12-02
> Published: 2002-12-16

_Draft book, Centre de Mathématiques Appliquées, Ecole des Mines de Paris and INRIA. Text extracted with `pdftotext`; transition arrows with sub/superscripts are flattened (written here as P --O/I--> P'). Key point for terminology: Berry's "deterministic" is input/output uniqueness; his "strongly deterministic" also forbids internal non-determinism (unique proof). This is the same split that others name "determinate" vs "deterministic"._

## 1 Introduction (excerpt)

Chapter 3 discusses logical correctness of programs, which is the conjunction of reactivity and determinism. Reactivity is the ability to react to
any input, while determinism is uniqueness of the reaction. Both properties
are essential for synchronous controller programming. Logical correctness
can be established by making all possible hypotheses about signal presence
or absence and checking that exactly one hypothesis is consistent with the
signal coherence law. Not all programs are logically correct: using instantaneous feedback, which is available in synchronous frameworks, one can
write non-reactive programs such as "present S else emit S", which internally deadlocks as does the liar paradox, or non-deterministic programs
such as "present S then emit S", which does not properly define its output, since both S present and S absent respect the signal coherence law.

Reactivity and determinism are not built into the signal coherence law and
the logical behavioral semantics; they must be added as additional conditions to be satisfied at each instant, which is not very satisfactory. [...]

A cheap way of rejecting non-reactive and non-deterministic programs is
to reject instantaneous feedback altogether. This is what is generally done
in synchronous circuits design and in synchronous data-flow languages, and
we did it in the Esterel v4 compiler. Technically, one requires acyclicity of
the static signal instantaneous dependency relation. [...]

## 3 Logical Correctness (excerpt)

We say that the program is logically reactive (resp. logically deterministic)
w.r.t. the input event if there is at least (resp. at most) one logically coherent
global status. We say that the program is logically correct w.r.t. the input
event if it is both logically reactive and deterministic. We say that a program
is logically correct if it is logically correct w.r.t. all possible input events.

## 6 The Logical Behavioral Semantics (excerpts)

Definition: The program P is logically reactive (resp. logically deterministic) w.r.t. I if there exists at least (resp. at most) one program transition
P --O/I--> P'. It is logically correct if it is logically reactive and logically deterministic.

### 6.5 Reactivity and Determinism

Here is the formal definition of reactivity and determinism:

Definition: A program P is reactive w.r.t. an input event I if there exists a
output event O and a program P' such that P --O/I--> P'. The program is deterministic w.r.t. I if there exits at most one such output event and program.
The program is logically correct w.r.t. I if it is reactive and deterministic
w.r.t. I. The program is logically correct if it is logically correct for all input
events and if its derivatives are logically correct.

Input-output determinism leaves some room for internal non-determinism.
For example, consider the program (s ? !s , 0)\s. This inputless and outputless program is deterministic: it has no output and can only be rewritten
into 0\s. However, it is internally non-deterministic since the local signal s
can be either emitted or not emitted. In constructive semantics, we shall
forbid internal non-determinism, in the same way one forbids type-check
errors even in dead code in classical languages. For this, we define strong
determinism as follows:

Definition: A program P is strongly deterministic for an input event I if it
is reactive and deterministic for this event and if, furthermore, there exists
a unique proof of the unique transition P --O/I--> P'.
