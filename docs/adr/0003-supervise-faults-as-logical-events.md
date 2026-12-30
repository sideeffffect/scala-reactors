# 0003. Supervise faults as logical events

- Status: accepted
- Decided: 2026-12-06 (recorded 2026-12-30)

## Decision

We extend the Reactor model with supervision. A fault is a logical event. Its supervisor gets it
one microstep after the tag of the fault. Every directive (resume, restart, stop, escalate,
switch mode) applies at a defined tag.

## Context

Lingua Franca and its runtimes have no supervision: an exception in a reaction ends the program.
Erlang/OTP and Pekko let a program survive faults, but they use physical time and
nondeterministic message order. We want fault tolerance and still one trace per input, for any
worker count and on both runtimes.

## Alternatives

- **No supervision, as in LF.** A crash ends the program.
- **A new trigger kind for supervisors.** More engine code for the same behaviour. A fault is a
  logical action of the supervisor instead.
- **Keep the effects of a failed reaction.** The result would depend on where the exception was
  thrown.
- **Restart at once.** A restart at fault tag + delay is a defined tag and also gives a backoff.
- **`Throwable` in faults.** Strings are equal across runs and runtimes, and can be serialized.
- **A decider function, as in Pekko.** Rules as data can be written as LF attributes.

## Consequences

- Supervised programs stay deterministic. Only whether a physical fault occurs depends on
  physical time, as in LF.
- State writes of all reactions are buffered, so that a failed reaction commits nothing.
- The restart intensity counts logical time. OTP counts wall-clock time.
- Supervised children cannot be or contain enclaves.
- The LF form (`@supervise`) is an own extension that upstream LF does not have.

## Links

- Feature: [013 Supervision](../../features/013-supervision/013-supervision.md)
- Wiki: [Deterministic Supervision](../../wiki/project/deterministic-supervision.md),
  [Feature Interplay](../../wiki/project/feature-interplay.md)
- Code: `modules/core/src/reactors/Supervision.scala`
