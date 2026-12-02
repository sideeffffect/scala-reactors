# Antithesis: How Antithesis works (summary with quotes)

> Source: https://antithesis.com/docs/introduction/how_antithesis_works/
> Collected: 2026-12-02
> Published: Unknown

NOTE: This is not the original page text. The page was read with a summarizing web fetch tool.
Below are the facts and verbatim quotes that the tool returned. The page links to a separate blog post
about the "deterministic hypervisor" for the mechanism; that post was not read.

- "The Antithesis environment is fully deterministic."
- "This makes every bug we find perfectly reproducible."
- Determinism enables "detailed artifacts and powerful, one-of-a-kind debugging tools."
- Everything runs inside the environment: the software under test, its dependencies, the client
  (workload) and the checkers: "everything is running in our fault-filled environment."
- Random inputs are applied "as though we're fuzzing", while the environment injects faults such as
  network partitions and node kills.
- A guidance component (described as reinforcement-learning based) steers exploration to new states.
- "Each event potentially starts a new timeline." "the fault injection and input randomization create
  an immense tree of branching timelines" within one run; the page calls this the run's "multiverse".
- Bugs are found by checking whether any timeline violates the stated properties.
