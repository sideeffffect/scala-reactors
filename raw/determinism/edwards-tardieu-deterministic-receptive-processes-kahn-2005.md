# Deterministic Receptive Processes are Kahn Processes (Edwards & Tardieu, MEMOCODE 2005)

> Source: https://www.cs.columbia.edu/~sedwards/papers/edwards2005deterministic.pdf
> Collected: 2026-12-02
> Published: 2005

_Proceedings of the International Conference on Formal Methods and Models for Codesign (MEMOCODE) 2005, pp. 37-44. Text extracted with `pdftotext`. Note: "deterministic" here means a functional input/output relation (Kahn's "determinate"); "determinate" does not occur._

## Abstract

Deterministic asynchronous concurrent formalisms are
valuable because determinism greatly simplifies the design
and validation of such systems and most concurrent formalisms are nondeterministic.

This paper connects two of the more successful deterministic asynchronous formalisms: Kahn's dataflow networks
and Josephs's deterministic receptive processes. The main
result: a divergence-free deterministic receptive process is
a Kahn process in that it can be modeled by a continuous
function from input to output sequences, thus verifying it is
compositionally deterministic.

This result provides a bridge between two communities,
enabling results from the asynchronous digital hardware
community to be used in the context of dataflow computation and vice versa.

## 1 Introduction (excerpts)

To help avoid more of this, this paper relates two successful models of concurrent processes that have the very
desirable property of determinism: Kahn's processes [10],
the model underlying most dataflow computation, and
Josephs's receptive processes [6], a popular model for asynchronous circuits that is closely related to Hoare's
Communicating Sequential Processes [4]. We specifically
consider Josephs's deterministic receptive processes [7],
whose behaviors are constrained to make them deterministic under composition. Kahn's processes also have this
property but the constraint is expressed more easily.

Why demand determinism? Certainly, nondeterministic
models provide both implementation flexibility and the
power to model nondeterministic systems. Simpler verification is the main argument: determinism leads to reproducible simulation behavior and simpler models for formal
methods. [...]

At some level, the two concurrency models discussed
here are similar: both observe a stream of input events from
the environment and produce output events in response.
Both are deterministic: a process is compelled to produce
the same outputs in response to the same inputs. When composed in parallel, groups of processes remain deterministic.

Details of the models differ greatly. Events travel through
unbounded buffers between Kahn processes. Each process
may be connected to many buffers, and each buffer has exactly one driver and one receiver. By contrast, a receptive
process sees a single, unbuffered stream of input events and
produces a single output stream. Since the input stream may
come from multiple processes, event order may vary, yet the
determinism constraints ensure that the process cannot respond differently under different input arrival orders.

The biggest difference is that receptive processes characterize the input patterns that are assumed never to be observed. Mainly to simplify the mathematics, Josephs models
these conditions as "divergences:" by allowing the process
to do anything (produce a sequence of outputs and allow
any inputs) past that point. This behavior is inherently nondeterministic and has no analog in Kahn's networks, whose
processes behave like politicians: unwanted inputs are simply ignored and remain in the input buffer.

## 4.1 Deterministic Receptive Processes (excerpt)

Receptive processes, as defined above, may be nondeterministic (Figure 4 shows an example). To address this,
Josephs [7] gives four additional constraints that render receptive processes deterministic: [formulas (8)-(11) omitted; garbled in extraction]

## 5 Kahn's Systems (excerpt)

Restricting reads to be blocking renders the behavior of
each process to be a (continuous) function from input sequences to output sequences. By defining the behavior of an
entire system as being the least fixed point of these continuous functions, it follows from a theorem usually attributed
to Knaster and Tarski [11] that the least fixed point is unique
and thus the system has exactly one behavior, i.e., is deterministic.

The functional nature of Kahn's processes is also very
different than Josephs's, whose failure sets are more like
relations, although we will show that the restriction of determinism implies they behave functionally.

[...]

Although Kahn expresses processes in an imperative language, Kahn's proof of determinism only requires that each
process behaves like a continuous function. In the proof presented here, we, too, only show that Josephs's deterministic receptive processes can be represented with continuous functions, and hence are deterministic using Kahn's
argument.
