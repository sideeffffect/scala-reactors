# Reactor Runtimes Overview

> Sources: lf-lang/reactor-c (2026-11-13); lf-lang/reactor-cpp (2026-01-23); lf-lang/reactor-rs (2025-06-10); lf-lang/reactor-ts (2026-10-15); lf-lang/reactor-uc (2026-11-30); xronos-inc/xronos (2026-12-01); Lohstroh, 2020-12-21; Menard et al., 2023-10-26
> Raw: [reactor-c](../../raw/runtimes/reactor-c-source-excerpts.md); [reactor-cpp](../../raw/runtimes/reactor-cpp-source-excerpts.md); [reactor-rs](../../raw/runtimes/reactor-rs-source-excerpts.md); [reactor-ts](../../raw/runtimes/reactor-ts-source-excerpts.md); [reactor-uc](../../raw/runtimes/reactor-uc-source-excerpts.md); [Xronos SDK](../../raw/runtimes/xronos-sdk-source-excerpts.md); [Lohstroh thesis excerpts](../../raw/runtimes/2020-12-21-lohstroh-thesis-runtime-excerpts.md); [Menard et al. TACO](../../raw/runtimes/2023-10-26-menard-taco-high-performance-deterministic-concurrency.md)

## Overview

Each Lingua Franca target has its own runtime library. All implement the same semantics
(tags, event queue, precedence-ordered reactions, barrier per tag), but they differ in
threading, data structures and in how much the code generator precomputes. This page compares
them. Details are in one article per runtime. For the scheduling algorithms see
[LF Schedulers](lf-schedulers.md); for numbers see [LF Performance](lf-performance.md).

## Shared architecture

Every runtime has the same parts:

- An event queue ordered by tag `(time, microstep)`. Events come from timers, logical actions
  (scheduled by reactions), physical actions (scheduled by other threads or interrupts), and
  delayed connections (implemented as hidden actions).
- A reaction queue for the current tag, ordered by precedence (level or total order).
- A tag loop: pick the smallest tag; wait until physical time reaches it (unless `fast`);
  advance logical time; pop all events of that tag; run triggered reactions in precedence order;
  setting a port triggers downstream reactions at the same tag; at the end, reset all present
  flags (barrier).
- Waiting for physical time is an interruptible timed wait: a condition variable with timeout
  (reactor-c, reactor-cpp), a channel receive with timeout (reactor-rs), a JS timer (reactor-ts),
  or a platform sleep that interrupts return from (reactor-uc). A new physical event interrupts
  the wait and the loop re-reads the queue head.
- Reaction de-duplication: a reaction triggered by several ports at one tag runs once
  (status CAS in reactor-c, sort+unique in reactor-cpp, set semantics elsewhere).
- Deadline check before each reaction: `physical_now > tag.time + deadline` runs the handler.

## Comparison

| Runtime | Target | Threading | Event queue | Reaction ordering | Levels computed by | Standalone use | Mutations |
|---------|--------|-----------|-------------|-------------------|--------------------|----------------|-----------|
| [reactor-c](reactor-c-runtime.md) | C, Python | worker pool (pthreads) or single thread | binary heap by tag | packed deadline+level index; NP, GEDF_NP, adaptive | `lfc` | no (generated structs) | no (modes only) |
| [reactor-cpp](reactor-cpp-runtime.md) | C++ | worker pool, no scheduler thread | `std::map<Tag, actions>` | level buckets | runtime at assembly | yes (library) | branches only |
| [reactor-rs](reactor-rs-runtime.md) | Rust | single thread; optional rayon per level | sorted `VecDeque` | levels, precomputed plans per trigger | runtime at assembly | possible, discouraged | no |
| [reactor-ts](reactor-ts-runtime.md) | TypeScript | Node.js event loop (1 thread) | linked-list priority set | total order (`k*100`) | runtime at start | yes (library) | yes |
| [reactor-uc](reactor-uc-runtime.md) | C (micro-LF) | single thread | fixed-array heap | per-level lists + bitmap | runtime at start | yes (C macros) | no |
| Xronos SDK | C++, Python | worker pool (reactor-cpp fork) | not studied | levels (assumed, fork of reactor-cpp) | runtime | yes (product SDK) | not public |

## Python target

The Python target is reactor-c plus a generated C extension module. Reactions are Python
functions called through the C API with the GIL held, so Python reaction bodies never run in
parallel. See [reactor-c Runtime](reactor-c-runtime.md#python-target).

## Status (December 2026)

- reactor-c: active; new in 2026: `lf_async` / `lf_await` (suspendable reactions) and
  `lf_add_worker_thread`.
- reactor-cpp: README says not actively maintained; development moved to the Xronos SDK fork.
- reactor-rs: last commit 2025-06; README says unstable.
- reactor-ts: active; standalone documentation still "in future releases".
- reactor-uc: active (micro-LF, generator `ulfg`, native compiler `ulfc`).
- Xronos SDK: active product (Python and C++), positioned for robotics and automotive.

## Design takeaways for a Scala 3 runtime (own conclusions)

1. A level-based barrier scheduler with per-worker buffers is the proven baseline
   (reactor-cpp: ~75 ns per reaction, beats Akka on Savina).
2. Compute the precedence graph and levels at assembly time in the library; no code generator
   is required (reactor-cpp, reactor-ts, reactor-uc, Xronos all do this).
3. Make declared effects the only way to write: typed handles (Xronos, reactor-ts) or borrowed
   ports (reactor-rs).
4. Waiting for physical time = timed wait interruptible by physical events. On cats-effect,
   `IO.sleep` raced against a `Queue.take` of physical events is the natural equivalent.
   (Conjecture.)
5. Mutations exist only in reactor-ts and are partial (no re-sort). They are an open area.

## See Also

- [LF Schedulers](lf-schedulers.md)
- [LF Performance](lf-performance.md)
- [Embedded Reactor APIs](embedded-reactor-apis.md)
- [Reactor Model](../reactors/reactor-model.md)
- [Action Collision Semantics](../reactors/action-collision-semantics.md) (same-tag action events per runtime)
- [Lingua Franca](../reactors/lingua-franca.md)
- [Federated Execution](federated-execution.md)
- [Scala Design Options](../project/scala-design-options.md)
