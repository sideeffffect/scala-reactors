# Deterministic Parallel Programming

> Sources: Emrath & Padua, 1988-05; Netzer & Miller, 1992-03; Feng & Leiserson, 1997-06; Bocchino, Adve, Adve, Snir (HotPar), 2009-03; Bocchino et al. (DPJ, OOPSLA), 2009-10; Olszewski et al. (Kendo), 2009-03; Devietti et al. (DMP), 2009-03; Berger et al. (Grace), 2009-10; Bergan et al. (CoreDet), 2010-03; Vechev, Yahav, Raman, Sarkar, 2010-09; Lu & Scott, 2011-03; Liu, Curtsinger, Berger (dthreads), 2011-10; Marlow, Newton, Peyton Jones, 2011-09-22; Blelloch et al., 2012-02; Marlow (PCPH), 2013; Kuper & Newton, 2013-09; Kuper et al., 2014-01; Jin et al., 2023-07; Wikipedia, nondeterministic algorithm, 2025-11-08
> Raw: [Emrath & Padua](../../raw/determinism/emrath-padua-automatic-detection-of-nondeterminacy.md); [Netzer & Miller](../../raw/determinism/netzer-miller-what-are-race-conditions.md); [Feng & Leiserson](../../raw/determinism/feng-leiserson-determinacy-races-cilk-nondeterminator.md); [Bocchino HotPar](../../raw/determinism/bocchino-adve-snir-parallel-programming-deterministic-by-default.md); [DPJ](../../raw/determinism/bocchino-et-al-type-and-effect-system-deterministic-parallel-java.md); [Kendo](../../raw/determinism/olszewski-ansel-amarasinghe-kendo-weak-strong-determinism.md); [DMP](../../raw/determinism/devietti-et-al-dmp-deterministic-shared-memory-multiprocessing.md); [Grace](../../raw/determinism/berger-et-al-grace-safe-multithreaded-programming.md); [CoreDet](../../raw/determinism/bergan-et-al-coredet-deterministic-multithreaded-execution.md); [Vechev et al.](../../raw/determinism/vechev-yahav-raman-sarkar-verification-of-determinism-sas10.md); [Lu & Scott](../../raw/determinism/lu-scott-formal-semantic-framework-deterministic-parallel.md); [dthreads](../../raw/determinism/liu-curtsinger-berger-dthreads-deterministic-multithreading.md); [monad-par](../../raw/determinism/2011-09-22-marlow-newton-peyton-jones-monad-deterministic-parallelism.md); [Blelloch et al.](../../raw/determinism/blelloch-et-al-internally-deterministic-parallel-algorithms.md); [Marlow PCPH ch. 1](../../raw/determinism/marlow-pcph-ch1-terminology-parallelism-concurrency.md); [LVars](../../raw/determinism/kuper-newton-lvars-lattice-based-deterministic-parallelism.md); [LVish](../../raw/determinism/kuper-et-al-freeze-after-writing-quasi-determinism-lvish.md); [Jin et al.](../../raw/determinism/jin-et-al-determinacy-race-detection-promises-tp3.md); [Wikipedia: nondeterministic algorithm](../../raw/determinism/2025-11-08-wikipedia-nondeterministic-algorithm.md)

## Overview

Parallel-programming research uses two families of notions. **Output-based** (determinacy,
external determinism): same input, same output. **Execution-based** (internal determinism):
same steps, trace or synchronization order. Emrath & Padua (1988) named them "externally" and
"internally determinate". Netzer & Miller (1992) moved to "deterministic". Since about 2009 most
papers say "deterministic" for the output-based notion. Approaches split into two camps:
**deterministic languages** (DPJ, LVars, monad-par, Cilk without races) restrict programs so
that every schedule gives the same result, and **deterministic execution** systems (Kendo, DMP,
CoreDet, dthreads, Grace) fix one schedule for any program. The second camp gives repeatability
but not a meaningful, stable semantics. See [Determinate vs Deterministic](../determinism/determinate-vs-deterministic.md).

## Definitions by paper

| Paper | Term | Definition (verbatim or close) | Kind |
|---|---|---|---|
| Emrath & Padua 1988 | internally / externally determinate | Internal: each thread's instruction sequence and operand values are determinate, "No races exist". External: "its output is determinate, but the program is not internally determinate" | Both |
| Netzer & Miller 1992 | general race vs data race | General races concern "programs intended to be deterministic"; data races concern "nondeterministic programs containing critical sections" | Race taxonomy |
| Feng & Leiserson 1997 | determinacy race | "We prefer the more descriptive term 'determinacy race.'" The Nondeterminator checks if a Cilk program is "internally deterministic" for one input | Detection |
| Bocchino et al. 2009 | deterministic; deterministic by default | "A parallel program is deterministic if, for a given input, every execution of the program produces identical externally visible output." Nondeterminism only by explicit constructs; "locally nondeterministic" internals allowed | Output |
| Kendo 2009 | strong / weak determinism | "Strong determinism ensures a deterministic order of all memory accesses to shared data"; "Weak determinism ensures a deterministic order of all lock acquisitions" | Execution |
| DMP 2009, CoreDet 2010 | deterministic execution | CoreDet: "we do not specify to programmers which deterministic behavior we will produce, only that any given program will always produce the same outputs given the same inputs"; "a small change to a program can affect which deterministic program is produced" | Execution fixed, arbitrary |
| Grace 2009 | sequential equivalence | Fork-join programs "become behaviorally equivalent to their sequential counterparts" | Output = sequential output |
| Vechev et al. 2010 | determinism vs race freedom | Not comparable: a program "can be race-free but not deterministic or deterministic" with races | Verification |
| Lu & Scott 2011 | equivalence hierarchy | Singleton is contained in Dataflow, SyncOrder and ExternalEvents; all of Singleton, Dataflow, SyncOrder, FinalState are contained in ExternalEvents; Dataflow and SyncOrder are incomparable (Theorems 1–5) | Formal |
| dthreads 2011 | robust determinism | Schedule fixed at synchronization boundaries, so it is stable when code or input changes and the sync sequence stays the same | Execution, stable |
| monad-par 2011 | deterministic parallelism | Result of `runPar` is deterministic despite "non-determinism in the reduction order" | Output |
| Blelloch et al. 2012 | internal determinism | "internally deterministic if for any fixed input I, all possible executions with input I result in equivalent traces"; "does not imply a fixed schedule" | Execution, schedule-free |
| Kuper & Newton 2013; Kuper et al. 2014 | determinism; quasi-determinism | LVars: confluence theorem on a nondeterministic reduction relation. With freeze: "all executions that produce a final value produce the same final value" (others raise an error) | Output |
| Marlow 2013 | parallelism vs concurrency | "A deterministic programming model is one in which each program can give only one result"; concurrency "sacrifices determinism" | Output |
| Jin et al. 2023 | functional / structural determinacy | "functional determinacy (same output for same input) and structural determinacy (same computation graph for same input)"; data-race freedom implies both for task programs with promises | Both |

## Key insights

- **Race freedom is not determinism.** Data-race-free programs with locks can still be
  nondeterministic (lock order). Programs with benign races can be determinate (Vechev et al.;
  Lu & Scott "Dataflow"). For restricted task models (Cilk, async-finish, promises), race freedom
  does imply determinacy (Feng & Leiserson; Jin et al.).
- **"Internal" has two meanings.** Emrath & Padua: internal = the execution trace. dthreads and
  dOS: internal = nondeterminism sources inside the process (vs external I/O). Do not mix them.
- **Monotonic / lattice data gives determinacy.** LVars generalize Kahn's monotone histories to
  any join-semilattice; IVars and Kahn channels are special cases. Freeze adds a controlled
  escape that weakens determinism to quasi-determinism.
- **Fixing a schedule is fragile.** DMT gives the same run for the same binary and input, but
  the chosen behavior is arbitrary and can change with an unrelated code edit. It is a testing
  and replay tool, not a programming model.

## Relation to reactors and to this project

My analysis. Confidence 0.75.

- Reactors belong to the **deterministic-language** camp, with time as a first-class input.
  The LF reaction graph is like a Cilk/async-finish DAG per tag: reactions in a level are
  independent, so the schedule is free and the result is unique.
- An LVar is a good analogy for an LF port within one tag: at most one value per tag, readers
  wait until the value is known (present or absent).
- Testing tools in [Deterministic Simulation Testing](deterministic-simulation-testing.md) and
  [Cats Effect TestControl](../scala/cats-effect-testcontrol.md) are the **deterministic
  execution** camp. Use them to shake the runtime's scheduler (many seeds), and check that the
  observable tagged traces stay equal. That tests determinacy.

## See Also

- [Determinate vs Deterministic](../determinism/determinate-vs-deterministic.md)
- [Classic Determinacy Theory](../determinism/classic-determinacy-theory.md)
- [Deterministic Simulation Testing](deterministic-simulation-testing.md)
- [Models of Computation Compared with Reactors](models-of-computation.md)
- [LF Schedulers](../scheduling/lf-schedulers.md)
- [Kahn Process Networks](kahn-process-networks.md)
