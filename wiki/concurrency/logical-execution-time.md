# Logical Execution Time (LET) and Giotto

> Sources: Henzinger, Horowitz, Kirsch, 2003-01; Lee, Lohstroh, 2023; LF handbook, 2026; Paladino, Li, Lee, 2026-01-29
> Raw: [Giotto](../../raw/concurrency/henzinger-horowitz-kirsch-giotto-2003.md); [Generalizing LET](../../raw/concurrency/lee-lohstroh-generalizing-let.md); [LF handbook: distributed execution](../../raw/distributed/lf-handbook-distributed-execution.md); [Maxwait paper](../../raw/distributed/2026-01-29-paladino-maxwait.md)

## Overview

**LET**: a task reads its inputs atomically at the start of its period and writes its outputs
atomically after a fixed *logical* execution time, regardless of when it actually runs inside that
window. Interaction between tasks is then deterministic and the timing of I/O is precise. Giotto
(Henzinger, Horowitz, Kirsch; EMSOFT 2001, Proc. IEEE 2003) is the time-triggered coordination
language that introduced it. Lee and Lohstroh show that LF can express LET with `after` delays and
generalize it: LF separates *interaction between software components* (needs determinism, not
timing) from *interaction with the physical world* (needs timing).

## Giotto

- Periodic tasks plus mode-switching logic. Sensor reads, task invocations, actuator updates and
  mode switches are all **time-triggered** (by real time).
- Example: one task every 2 ms reads a sensor; another every 3 ms writes an actuator; a mode switch
  is checked every 6 ms.
- Platform annotations (task-to-host mapping, schedules) do not change functionality or timing.
  The same program runs on one CPU (time sharing) or two CPUs (parallel), with preemptive priority
  scheduling or other schemes.
- Business logic is in a conventional language (for example C). Giotto is a coordination
  language, like LF.

## LET in Lingua Franca

- A connection with `after D` gives the receiver the data at tag t + D. If the work finishes within
  D of physical time, the output appears exactly at logical time t + D. This is LET with execution
  time D.
- Runtime optimization (Generalizing LET paper): with LET > 0, the worker thread that executes the
  reaction does not need to join the barrier synchronization until the tag advances to t + LET.
- In federations, an `after` larger than clock error + network latency + sender lag lets
  `@maxwait(0)` work without tardy messages. The handbook calls this "a design style similar to
  LET".
- Generalization: LF can combine LET with the zero-execution-time semantics of synchronous
  languages; a task can be interrupted by an asynchronous event (for example a control-law change)
  without losing determinism. Lee and Lohstroh call this "a strict generalization over LET".

## Cost

LET adds a fixed latency (the logical execution time) to every interaction, even when the work
finishes early. LF lets the designer use LET only where timing matters.

## See Also

- [Logical time, tags and superdense time](../determinism/logical-time.md)
- [Synchronous languages](synchronous-languages.md)
- [Models of computation](models-of-computation.md)
- [Maxwait coordination patterns](../scheduling/maxwait-patterns.md)
- [Federated execution](../scheduling/federated-execution.md)
- [LF advanced features](../reactors/lf-advanced-features.md)
