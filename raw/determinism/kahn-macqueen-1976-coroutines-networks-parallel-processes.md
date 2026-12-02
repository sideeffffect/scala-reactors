# Coroutines and Networks of Parallel Processes (Kahn & MacQueen, IRIA RR-202)

> Source: https://inria.hal.science/hal-04716357v1 (PDF: https://inria.hal.science/hal-04716357/file/INRIA1976_212_pdf_impression.pdf)
> Collected: 2026-12-02
> Published: 1976-11

Note: Gilles Kahn and David MacQueen, IRIA-LABORIA Rapport de Recherche No. 202, November 1976.
This is the report version of the IFIP Congress 77 paper (Information Processing 77,
pp. 993-998). Licence CC BY 4.0 (HAL). Text from the scanned PDF's OCR layer; French-OCR
accents on English words (e.g. "exécution", "résult") are normalised. Wording is unchanged.

## Abstract

> The concept of coroutine or process is useful in a large class of applications, usually
> involving incremental generation or transformation of data. We present a language based on a
> clear semantics of process interaction, which facilitates well-structured programming of
> dynamically evolving networks of processes. These networks exhibit the same input/output
> behavior whether they are executed sequentially or in parallel. Sample program proofs are used
> to illustrate the benefits of the language's simple denotational semantics. The language
> serves also to clarify the relationships between coroutines, call-by-need, dynamic data
> structures, and parallel computation.

## 1. Introduction

> Many algorithms are naturally organized as systems of independent processes which coexist and
> interact with one another. In this paper, we present a structured approach to the programming
> of such systems. This approach is embodied in a programming language which subordinates control
> to structure, relieving the programmer of the burden of control management and permitting
> process systems to be executed either sequentially or concurrently with the same result. The
> language was designed to reflect the clear semantic conception of process interaction which is
> presented in [1], with the result that programs are relatively easy to verify.

([1] is Kahn, "The semantics of a simple language for parallel programming", IFIP 74.)

## 2.3 Transmission primitives

> A process is connected to its neighbours via one-way communication channels. The function GET
> is used to obtain data: if I is an input port, the evaluation of the expression GET(I) yields
> the next item arriving via port I. If no value ever arrives, this evaluation does not
> terminate. Consecutive evaluations of GET(I) yield consecutive items, as if I was a sequential
> input file. The procedure call PUT(<expression>,O) sends the result of the evaluation of the
> first argument along the channel bound to output port O.
> Availability of an item at an input port cannot be tested. This is not an oversight but a
> deliberate decision to exclude time-dependent input/output behaviour. Certain sections of an
> operating system demand a primitive of this kind, but the absence of time-dependencies gives
> its distinct flavour to pipelining as opposed to other kinds of parallel processing and
> permits the simulation of a pipeline by a set of coroutines. Note also that including such a
> primitive changes drastically the mathematical semantics of the language [27].

## 2.4 Reconfiguration (end of section): definition of "determinate"

> Call a process a producer (resp. consumer) for Q if it is bound to channel Q via an output port
> (resp. input port). The sequence of items that will be sent on Q during execution of the
> program is the history of Q. If the history of every communication variable is determined by
> the value of the program's parameters, a parallel program is called determinate. A simple rule
> guarantees determinacy of process programs: at any given time during execution, a channel must
> be bound to a single producer, and to a single output port of that producer. Note that several
> consumers may share the same input line: the system ensures that the activity of one consumer
> cannot modify the sequence of items received by the others.

## 3.1 Execution: Outline

> A single constraint regulates the activity of processes: if a process requests input data from
> an empty channel, it must stop and wait until that data is provided by the channel's producer,
> which must be activated if possible. Given this constraint, a range of scheduling strategies
> are possible, from pure coroutine execution where a single process is active at any time to
> full parallelism where all processes run except when they are waiting for input. These
> scheduling strategies all yield the same input/output behavior, because the exclusive use of
> channels for interprocess communication and the careful choice of data transmission primitives
> serve to insulate processes from scheduling-dependent information.

## 3.3 Parallel mode of execution (end)

> Note that the coroutine mode of execution results when A(C) = 0 for all channels C. The
> anticipation coefficient can only be accessed by the primitives GET and PUT. It is set by a
> special primitive ANT(n,C). Normally, the anticipation coefficient should be set as the channel
> is passed as an input parameter to a new process. In any case, the specifications for
> anticipation will not affect the semantics of the program, nor will they require alterations
> to its basic design.
