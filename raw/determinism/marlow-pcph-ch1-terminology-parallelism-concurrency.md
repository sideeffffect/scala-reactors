# Parallel and Concurrent Programming in Haskell, Ch. 1 "Terminology: Parallelism and Concurrency" (Marlow, O'Reilly 2013)

> Source: https://web.archive.org/web/2016id_/http://chimera.labs.oreilly.com/books/1230000000929/ch01.html
> Collected: 2026-12-02
> Published: 2013

Simon Marlow, *Parallel and Concurrent Programming in Haskell*, O'Reilly, 2013. Text from the
book's former free online edition (chimera.labs.oreilly.com, via the Internet Archive). The
current O'Reilly page https://www.oreilly.com/library/view/parallel-and-concurrent/9781449335939/ch01.html
returned "Access Denied" to automated fetches.

## Chapter 1, section "Terminology: Parallelism and Concurrency" (complete)

> In many fields, the words parallel and concurrent are synonyms; not so in programming, where they
> are used to describe fundamentally different concepts.

> A parallel program is one that uses a multiplicity of computational hardware (e.g., several
> processor cores) to perform a computation more quickly. The aim is to arrive at the answer
> earlier, by delegating different parts of the computation to different processors that execute
> at the same time.

> By contrast, concurrency is a program-structuring technique in which there are multiple threads
> of control. Conceptually, the threads of control execute "at the same time"; that is, the user
> sees their effects interleaved. Whether they actually execute at the same time or not is an
> implementation detail; a concurrent program can execute on a single processor through interleaved
> execution or on multiple physical processors.

> While parallel programming is concerned only with efficiency, concurrent programming is concerned
> with structuring a program that needs to interact with multiple independent external agents (for
> example, the user, a database server, and some external clients). Concurrency allows such
> programs to be modular; the thread that interacts with the user is distinct from the thread that
> talks to the database. In the absence of concurrency, such programs have to be written with event
> loops and callbacks, which are typically more cumbersome and lack the modularity that threads
> offer.

> The notion of "threads of control" does not make sense in a purely functional program, because
> there are no effects to observe, and the evaluation order is irrelevant. So concurrency is a
> structuring technique for effectful code; in Haskell, that means code in the IO monad.

> A related distinction is between deterministic and nondeterministic programming models. A
> deterministic programming model is one in which each program can give only one result, whereas a
> nondeterministic programming model admits programs that may have different results, depending on
> some aspect of the execution. Concurrent programming models are necessarily nondeterministic
> because they must interact with external agents that cause events at unpredictable times.
> Nondeterminism has some notable drawbacks, however: Programs become significantly harder to test
> and reason about.

> For parallel programming, we would like to use deterministic programming models if at all
> possible. Since the goal is just to arrive at the answer more quickly, we would rather not make
> our program harder to debug in the process. Deterministic parallel programming is the best of both
> worlds: Testing, debugging, and reasoning can be performed on the sequential program, but the
> program runs faster with the addition of more processors. Indeed, most computer processors
> themselves implement deterministic parallelism in the form of pipelining and multiple execution
> units.

> While it is possible to do parallel programming using concurrency, that is often a poor choice
> because concurrency sacrifices determinism. In Haskell, most parallel programming models are
> deterministic. However, it is important to note that deterministic programming models are not
> sufficient to express all kinds of parallel algorithms; there are algorithms that depend on
> internal nondeterminism, particularly problems that involve searching a solution space. Moreover,
> we sometimes want to parallelize programs that really do have side effects, and then there is no
> alternative but to use nondeterministic parallel or concurrent programming.

> Finally, it is entirely reasonable to want to mix parallelism and concurrency in the same program.
> Most interactive programs need to use concurrency to maintain a responsive user interface while
> compute-intensive tasks are being performed in the background.
