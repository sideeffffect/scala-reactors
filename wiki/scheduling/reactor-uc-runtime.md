# reactor-uc Runtime (micro-LF)

> Sources: lf-lang/reactor-uc repository (HEAD 2026-11-30)
> Raw: [reactor-uc source excerpts](../../raw/runtimes/reactor-uc-source-excerpts.md)

## Overview

reactor-uc is the runtime of "micro-LF" (`.ulf` files, generator `ulfg`, native compiler `ulfc`). It targets
microcontrollers and RTOSes (Zephyr, RIOT, FreeRTOS, Raspberry Pi Pico, ESP-IDF, FlexPRET,
Patmos, POSIX). The dynamic scheduler is single-threaded (on POSIX, a TCP network channel
uses a helper thread for I/O). All memory is pre-allocated: no heap allocation at
runtime. It supports federated execution over network channels. It has a dynamic scheduler and
an experimental static (PretVM-style) scheduler.

## Data structures

- `Reaction`: `parent`, `body`, deadline and STP handlers, `deadline`, `level` (computed at
  startup, `-1` until then), `_next_in_level` (intrusive list link), `index`, `effects[]`.
- Level computation at runtime (not by the compiler): `Reaction_calculate_level` =
  max(level of the previous reaction in the same reactor + 1, levels derived from every
  trigger of the parent and of its children). It is memoized in `level`.
- `ReactionQueue`: one intrusive linked list per level (`level_tail[]`) plus a bitmap
  `level_occupied[]` (machine words). `pop` finds the lowest occupied level with
  count-trailing-zeros (`__builtin_ctz`). Insert and pop are O(1) per level word.
- `EventQueue`: binary heap over a fixed array of `ArbitraryEvent` (a union of `Event` and
  `SystemEvent`), with a mutex for inserts from interrupts or other threads. Payloads live in
  fixed-size `EventPayloadPool`s per trigger.
- `SystemEvent`s (on a separate queue) carry runtime work such as clock synchronization and
  federated startup and shutdown.

## Main loop (`Scheduler_run`, dynamic scheduler)

1. Poll network channels (if federated).
2. `next_tag` = head of the event queue; compare with the system event queue; cap at
   `stop_tag`.
3. `env->wait_until(next_tag.time)`: platform sleep. An interrupt (`LF_SLEEP_INTERRUPTED`)
   restarts the loop (a physical action arrived).
4. System event → handle it and continue. Federated → `acquire_tag` (may also be
   interrupted).
5. `prepare_timestep`, `pop_events_and_prepare` (load triggered reactions into the reaction
   queue), `run_timestep` (pop by level; STP check; deadline check; run body),
   `clean_up_timestep` (reset registered triggers).
6. Shutdown tag at the end.

## Programming without a code generator

The runtime exposes C macros (`macros_api.h`) that a human can write directly. An example
from `examples/common/timer_source.h`:

```c
LF_DEFINE_TIMER_STRUCT(TimerSource, t, 1, 0);
typedef struct { Reactor super; LF_TIMER_INSTANCE(TimerSource, t);
                 LF_REACTION_INSTANCE(TimerSource, r); ... } TimerSource;
LF_DEFINE_REACTION_BODY(TimerSource, r) { LF_SCOPE_SELF(TimerSource); ... }
LF_REACTOR_CTOR_SIGNATURE(TimerSource) {
  LF_INITIALIZE_TIMER(TimerSource, t, MSEC(0), MSEC(500));
  LF_INITIALIZE_REACTION(TimerSource, r, NEVER);
  LF_TIMER_REGISTER_EFFECT(self->t, self->r);
}
LF_ENTRY_POINT(TimerSource, 32, 32, SEC(1), false, false);
```

Static sizes (number of triggers, effects, queue capacities) are macro arguments, so the
memory layout is fixed at compile time.

## Static scheduler (experimental)

`src/schedulers/static/` ports the PretVM instruction interpreter (author: Shaokai Lin): each
worker runs its own program of `inst_t` (`func`, `opcode`, three operands). Opcodes: `ADD`,
`ADDI`, `ADV`, `ADVI`, `BEQ`, `BGE`, `BLT`, `BNE`, `DU` (delay until; spins if the wait is
below `SPIN_WAIT_THRESHOLD`), `EXE` (call a reaction function), `JAL`, `JALR`, `STP`, `WLT`,
`WU` (spin until a register reaches a value; used for cross-worker synchronization).
The scheduler file is a thin stub; the integration looks incomplete in this snapshot. See
[LF Schedulers](lf-schedulers.md#static-scheduling-pretvm).

## See Also

- [Reactor Runtimes Overview](reactor-runtimes.md)
- [LF Schedulers](lf-schedulers.md)
- [Federated Execution](federated-execution.md)
- [Embedded Reactor APIs](embedded-reactor-apis.md)
- [Lingua Franca](../reactors/lingua-franca.md)
