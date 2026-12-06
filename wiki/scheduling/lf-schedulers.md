# LF Schedulers

> Sources: Lohstroh, 2020-12-21; Menard et al., 2023-10-26; Lin et al., 2024-06-10; lf-lang/reactor-c (2026-11-13); lf-lang/reactor-cpp (2026-01-23); lf-lang/reactor-uc (2026-11-30); lf-lang/reactor-c commit cce628a and LF tests, 2026-12-05
> Raw: [Lohstroh thesis runtime excerpts](../../raw/runtimes/2020-12-21-lohstroh-thesis-runtime-excerpts.md); [Menard et al. TACO](../../raw/runtimes/2023-10-26-menard-taco-high-performance-deterministic-concurrency.md); [PretVM](../../raw/runtimes/2024-06-10-lin-pretvm.md); [reactor-c source](../../raw/runtimes/reactor-c-source-excerpts.md); [reactor-cpp source](../../raw/runtimes/reactor-cpp-source-excerpts.md); [reactor-uc source](../../raw/runtimes/reactor-uc-source-excerpts.md); [reactor-c deadline priority](../../raw/runtimes/2026-12-06-reactor-c-deadline-priority.md)

## Overview

A reactor scheduler must (1) process tags in order, (2) inside a tag run each triggered
reaction after all triggered reactions it depends on, (3) align logical time with physical
time. Point (2) leaves a choice: which ready reaction to run next and on which worker. The
reference algorithm in the thesis leaves this choice open (`Select(readyForExec)`). Real
runtimes avoid graph searches at runtime. They precompute a priority per reaction (a level,
optionally combined with a deadline) and process the reaction queue level by level with a
barrier. The alternatives are chain IDs (finer dependency test), quasi-static schedules
(PretVM), and adaptive worker counts.

## Reference algorithm (thesis, Algorithms 11, 12, 15)

- State: event queue `QE` (by tag), reaction queue `QR`, `execSet`, `doneSet`.
- `next`: lock; if `QE` is empty and no keepalive, stop at `g + (0,1)`; wait until physical
  time `T >= time(head(QE))` with a timed wait that wakes when `QE` changes; set `g`; pop all
  events with tag `g`; clear all port and action values; load event values into actions;
  enqueue triggered reactions; `doStep`.
- `doStep`: while `QR ∪ execSet` is not empty: a reaction `n` is ready if no reaction in
  `QR ∪ execSet` precedes it in the reaction graph. Pick one, run it on a free thread, or run
  its deadline handler if `T > time(g) + deadline`. Wait when no thread is free or nothing is
  ready.
- The step is a barrier: the next tag starts only after `QR` and `execSet` are empty.

## Levels

- Level `l(n)` = length of the longest path from a root of the reaction graph to `n`
  (Kahn's algorithm, thesis Algorithm 17). Reactions on the same level have no dependency.
- Reactions of one reactor are chained by priority edges, so they always have distinct
  levels. Consequence: no locking of reactor state is needed. (reactor-rs states this as an
  invariant.)
- Level scheduling is conservative: `l(a) < l(b)` does not imply that `b` depends on `a`.
  Example from Menard et al.: a two-reaction path next to a one-reaction path forces the second
  reaction to wait for the whole first level.
- Who computes levels: `lfc` for reactor-c (passed as `index`); `Environment::calculate_indexes`
  at assembly for reactor-cpp; `DepGraph::number_reactions_by_level` for reactor-rs; lazily at
  startup for reactor-uc. reactor-ts uses a total order instead (single thread).

## Deadlines and EDF

- A reaction with a deadline `D` must start before physical time `time(tag) + D`; otherwise
  its violation handler runs instead of the body. This check is the same in all schedulers.
- Inherited deadlines (thesis Algorithm 18): every upstream reaction inherits the minimum
  deadline of its downstream reactions; reactions with no deadline get infinity.
- reactor-c packs priority as `(deadline << 16) | level` in a `uint64` (48 bits deadline in
  ns, 16 bits level; `lf_combine_deadline_and_level` saturates a larger deadline). No deadline
  is `TimeValue.MAX_VALUE` in lfc, so it sorts last.
- Who uses it: the **single-threaded** runtime (`_lf_do_step` pops `env->reaction_q`, a binary
  heap with `in_reverse_order`, so the smallest index first) and **GEDF_NP**. NP and adaptive
  ignore it. reactor-cpp, reactor-rs, reactor-ts and reactor-uc have no deadline priority; only
  the C (and Python, on reactor-c) test suites check it: `DeadlinePriority.lf`,
  `DeadlineInherited.lf`, `DeadlineWithAfterDelay.lf`, `DeadlineWithBanks.lf` (single-threaded,
  order seen through a C global counter).
- The deadline dominates the level, so the order goes **across levels**: a reaction with a
  deadline at level 1 runs before an independent one without at level 0. It stays correct
  because inference gives every upstream reaction a deadline no longer than its downstream ones,
  and a lower level: an upstream reaction always has the smaller index.
- This project (feature 009, 2026-12-06) implements it: `Engine.scala` `Scheduler.Priority`
  sorts the triggered reactions by (inferred deadline, rid); a batch is the run of that order with
  the level of its head (so `workers > 1` stay safe, as GEDF_NP runs only heads of the current
  level); commit follows the batch order. With mutations only inside a level. Federates: links
  are flushed below the lowest triggered level, and resolved up to the head's level.

## reactor-c NP scheduler (default)

"Non-preemptive": a started reaction runs to completion.

- `triggered_reactions[level][]`: an array per level, sized by `num_reactions_per_level`
  from `lfc`. `indexes[level]`: atomic insert counter. One mutex per level, taken only when a
  reaction is inserted into the level that is currently executing.
- `worker_counts`: packed 64-bit word (workers, idle workers), updated atomically.
- Trigger: CAS `status inactive -> queued` (de-duplication), then append to its level.
- Get work: atomically decrement `indexes[current_level]`; a non-negative result is the slot
  to take. Otherwise the worker becomes idle. The last worker to become idle advances: it
  scans the next levels for a non-empty one; if all levels are done, it calls
  `_lf_next_locked` (advance tag, may sleep for physical time). Then it wakes
  `min(idle, reactions_at_level) - 1` workers through a counting semaphore and runs work
  itself.
- No priority among reactions of one level. Deadlines only matter through the deadline check.

## reactor-c GEDF_NP scheduler

"Global Earliest Deadline First, non-preemptive."

- One `pqueue` (binary heap) ordered by `index` = `(inherited deadline << 16) | level`,
  protected by the environment mutex, plus a condition variable `reaction_q_changed`.
- A worker takes the head only if `LF_LEVEL(head) == current_level`. If not, and all other
  workers are idle, the level advances. Because the deadline dominates the sort, a reaction with
  an early deadline at a high level can sit at the head while lower levels still have work;
  the level then wraps around from the maximum to 0 ("cycling back to level 0 due to deadlines
  having been given precedence over levels").
- It does not use execution times and does not prioritize across tags.
- Cost: every queue operation takes the global mutex, so it scales worse than NP for many tiny
  reactions. (Inference from the code.)

## reactor-c adaptive scheduler

Author: Peter Donovan. "Non-priority-driven."

- Reactions of a level are spread over workers by hashing the reaction pointer (splitmix64)
  modulo `num_workers_by_level[level]`. Each worker has its own array per level, so inserts
  need only an atomic counter.
- Workers are grouped; group `k` waits on condition variable `k` (`cond_of(worker)` =
  bit length of the worker number), so the scheduler can wake 1, 2, 4, ... workers cheaply.
- Online tuning: per level it measures execution time for different worker counts (powers of
  two), keeps an exponential moving average, and chooses the argmin. A random "jitter" step
  explores neighbouring worker counts; short levels (< 16384 ns) with one worker stay at one.
  Experiments run in alternating tags; after `SLOW_EXPERIMENTS` they become rarer (period 130).
- Goal: avoid waking many workers for levels with little work. Not compatible with
  `lf_async`.

## reactor-cpp scheduler

Level buckets, a lock-free ready queue (fixed buffer + atomic counter + semaphore), per-worker
lists of set ports and triggered reactions, and "the last worker to finish a level schedules the
next one". No dedicated scheduler thread. Details in [reactor-cpp Runtime](reactor-cpp-runtime.md).
Menard et al. list the optimizations: worker-as-scheduler, counting semaphore for active
workers, lock-free ready queue sized by the maximum level width, and sparse multiport
iteration. Together they gave a 2.18x geometric-mean speedup at 20 threads over an older
profiled-but-unoptimized runtime.

## Immediate (inline) reactions

If a reaction triggers exactly one downstream reaction and is its last enabling reaction, the
same worker runs it at once (reactor-c `schedule_output_reactions`). This skips the queue and
its locks. With deadlines, the thesis warns that this can violate EDF order.

## Chain IDs (thesis Section 4.3)

- Goal: expose more parallelism than levels without a graph walk at runtime.
- Each reaction gets a bit mask `i(n)` (64 bits in the thesis). `n'` truly depends on `n`
  only if `l(n) < l(n') ∧ (i(n) & i(n')) ≠ 0`. The test is one compare and one AND.
- Assignment (Algorithm 19): depth-first from the leaves (reactions nobody depends on); each
  leaf and each extra branch allocates a fresh bit `1 << (c mod w)`; masks of upstream
  reactions are the bitwise OR of the masks of the paths through them. Worst case O(|V|²).
  With more than `w` chains, bits are reused, which only reduces parallelism (still safe).
- Status: the current reactor-c HEAD has no chain IDs; the code only uses levels. Whether a
  released reactor-c version used them was not checked (open question).

## Static scheduling: PretVM

- Lin et al. 2024 ("PretVM") compile a subset of LF (no actions, no physical connections, no
  nested reactors or multiports in the prototype; reactions annotated with `@wcet`) into
  quasi-static schedules.
- Pipeline: State Space Explorer simulates the program into State Space Diagrams (nodes =
  tag + invoked reactions + pending events), joined by guarded transitions (init, periodic,
  shutdown phases) → DAGs with timing edges (virtual path for offsets and implicit deadlines),
  trigger edges and same-reactor sequencing edges → partitioning by a scheduler
  (LOAD BALANCED, inside lfc; or EDGE GENERATION, external, adds edges until the DAG is
  "trivially schedulable": length ≤ period and width ≤ cores) → bytecode per worker.
- Virtual instruction set (RISC-V-like): `ADD`, `ADDI`, `ADV`, `ADVI` (advance a reactor's
  logical time), `BEQ`, `BGE`, `BLT`, `BNE`, `DU` (delay until physical time), `EXE`
  (call a reaction), `JAL`, `JALR`, `STP`, `WLT`, `WU` (wait on a register: cross-worker sync).
  "Quasi-static": branches decide at runtime whether a statically placed reaction actually
  runs.
- Key property: each reactor keeps its own logical time, so there is no global barrier per
  tag. In the LongShort benchmark (one long, infrequent reaction plus short frequent ones)
  this removes the lag caused by the barrier.
- Evaluation: Raspberry Pi 4, 8 benchmarks, metric = lag (physical start time minus tag time).
  All schedulers were set to busy-wait for fairness. LOAD BALANCED had lower average and
  maximum lag than the dynamic scheduler on all benchmarks.
- Analogy: PretVM is to LF what the E Machine is to Giotto/LET
  ([Logical Execution Time](../concurrency/logical-execution-time.md)).
- reactor-uc contains an interpreter for the same instruction set (see
  [reactor-uc Runtime](reactor-uc-runtime.md)).

## Relaxing the barrier (open problem)

The thesis lists further ideas: react ahead of physical time when no physical action can
produce an earlier event (minimum spacing gives a safe window); let timer-driven reactions
precompute outputs past the barrier; use decentralized coordination inside one process.
PretVM's per-reactor time is one realization for the static subset.

## Implications for a Scala runtime (own notes)

- Start with levels + barrier (simple, proven fast in reactor-cpp).
- Per-worker effect buffers merged at the barrier fit a pure design (see reactor-rs fork/merge
  in [reactor-rs Runtime](reactor-rs-runtime.md)).
- Deadlines: store them per reaction; an EDF variant can order within a level only (safe) or
  across levels like GEDF_NP. Ordering within a level only is not enough for
  `DeadlineInherited.lf` and `DeadlineWithAfterDelay.lf`: the deadline reaction is at a higher
  level than the reaction it must beat. This project orders across levels (see above).
- The barrier per tag is the main structural cost; chain IDs or per-reactor time are later
  optimizations.

## See Also

- [Reactor Runtimes Overview](reactor-runtimes.md)
- [reactor-c Runtime](reactor-c-runtime.md)
- [LF Performance](lf-performance.md)
- [Precedence Graph](../reactors/precedence-graph.md)
- [Federated Execution](federated-execution.md)
- [Reactors as a Deterministic Coordination Layer](../reactors/deterministic-coordination-layer.md)
- [reactor-cpp Runtime](reactor-cpp-runtime.md)
- [reactor-rs Runtime](reactor-rs-runtime.md)
- [reactor-uc Runtime](reactor-uc-runtime.md)
