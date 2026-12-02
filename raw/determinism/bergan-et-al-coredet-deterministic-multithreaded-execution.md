# CoreDet: A Compiler and Runtime System for Deterministic Multithreaded Execution (Bergan et al., ASPLOS 2010)

> Source: https://homes.cs.washington.edu/~luisceze/publications/asplos103-bergan2.pdf
> Collected: 2026-12-02
> Published: 2010-03

Tom Bergan, Owen Anderson, Joseph Devietti, Luis Ceze, Dan Grossman. University of Washington.
ASPLOS '10, March 13-17, 2010, Pittsburgh.

## Abstract (excerpt)

> The behavior of a multithreaded program does not depend only on its inputs. Scheduling, memory
> reordering, timing, and low-level hardware effects all introduce nondeterminism in the execution
> of multithreaded programs. This severely complicates many tasks, including debugging, testing,
> and automatic replication. In this work, we avoid these complications by eliminating their root
> cause: we develop a compiler and runtime system that runs arbitrary multithreaded C/C++ POSIX
> Threads programs deterministically.

> A trivial non-performant approach to providing determinism is simply deterministically serializing
> execution. Instead, we present a compiler and runtime infrastructure that ensures determinism but
> resorts to serialization rarely, for handling interthread communication and synchronization.

## 1.1 Motivation (excerpt)

> Parallel applications are intended to be deterministic: parallelism is for performance and should
> not affect outputs. By contrast, concurrent applications, such as servers, can accept some
> nondeterminism (e.g., the order requests are dispatched), but determinism would still simplify
> testing and replication. Rarely is the nondeterminism introduced by a parallel platform actually
> desirable.

Footnote 1:

> Randomized algorithms desire nondeterminism, but in a specific way controlled by the application
> via some input source.

> What we want, then, is a programming environment with the scalability and performance of
> multithreaded programming but the determinism of sequential programming. In most sequential
> languages, the outputs depend only on the inputs. While some parallel languages such as Data
> Parallel Haskell [10], Jade [29], NESL [6], and StreamIt [32] have a deterministic sequential
> semantics, much parallel code is written in conventional imperative languages such as C, C++,
> Java, etc. Even when languages are given a thread-aware semantics [8, 9, 21], implementations are
> allowed to be wildly nondeterministic -- and typically are.

## 1.2 Our Approach to Determinism (excerpts)

> Unlike record-and-replay systems [20, 24, 26, 34], we do not need to save any information about
> fine-grained memory interleavings in order to replay a program's execution precisely -- CoreDet
> completely eliminates this source of nondeterminism. Clearly, though, the timing of asynchronous
> I/O remains a source of nondeterminism because it is controlled by the external world.

> One key aspect of our system is that we do not specify to programmers which deterministic
> behavior we will produce, only that any given program will always produce the same outputs given
> the same inputs; this flexibility enables an efficient implementation but comes at a price, which
> is that a small change to a program can affect which deterministic program is produced.

> If we ignore performance momentarily, a naive approach could simply run one thread at a time in a
> fixed order and switch threads at deterministic points (e.g., after n instructions are executed).
> CoreDet optimizes this naive approach by recovering parallelism when threads do not communicate
> with each other and by serializing threads when they do communicate. Determinism follows from all
> interthread communication happening in a unique deterministic order.

## Section 2 (excerpt) Quantum rounds

> Because the two modes are isolated by global barriers, execution is deterministic when each mode
> is deterministic in isolation -- the barriers provide deterministic transitions between each
> mode. Parallel mode is deterministic if it ends at a deterministic point and if there is no
> communication; the absence of communication eliminates the possibility of nondeterministic data
> races. Similarly, serial mode is deterministic if it ends at a deterministic point.
