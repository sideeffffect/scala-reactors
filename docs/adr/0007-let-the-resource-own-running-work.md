# 0007. Let the resource own running work, and expose only its end

- Status: accepted
- Decided: 2027-01-02, project owner

## Decision

Work that runs in the background (a program, a federate, an RTI) has one owner: the `Resource` that
started it. The handle that the user gets can wait for the end, but it cannot cancel.

- The release cancels the work and returns when nothing of it runs any more.
- The end is a value of the family: `IO[A]` on Typelevel, `Async[A]` on ZIO. Errors use the error
  channel. `A` says how the work ended when there is more than one normal end (`RtiEnd`).
- A release before the end always completes the handle (`RunCancelled`, `RtiEnd.Closed`).
- On ZIO, a method that runs something to its end blocks and returns a plain result. `Async` is only
  for the start or the end of something that already runs.

## Context

The ZIO driver used zio-blocks `Async` for everything, as if it were `IO`. But `Async` is a value
that comes later, close to a `Future`. Its removal went too far: the RTI handle became a hand-made
type with one `join()` method.

The handles were also incomplete. A wait for an RTI that closed early never ended. `Runtime.rti` hid
which federates had failed. A program on ZIO had two owners: its `Resource` and `Running.cancel()`.

## Alternatives

- **Return a fiber** (`Fiber`, `Async.Running`). It adds a second way to cancel. Cats Effect makes
  the same choice in `background`: the resource cancels, the user gets only the join. Also, no single
  fiber runs an RTI: it reacts to transport callbacks.
- **Return a general `Outcome` type.** `IO` and `Async` already carry errors. Only the RTI has more
  than one normal end.
- **Blocking `join()` on ZIO, without `Async`.** Simple, but a caller cannot combine handles or
  convert them without a blocked thread.
- **A release that does not wait.** Faster, but reactions could still run after the resource closed.

## Consequences

- Both families have the same shape: `Resource[IO, IO[RtiEnd]]` and `Resource[Async[RtiEnd]]`.
- A reaction body that never returns also blocks the release.
- On ZIO, a forgotten `.block` means that the program does not wait.
- `runtime-zio` depends on zio-blocks `async` again, which brings `dotty-cps-async`.

## Links

- Features: [007](../../features/007-physical-actions/007-physical-actions.md),
  [016](../../features/016-federation-decentralized/016-federation-decentralized.md),
  [018](../../features/018-transports/018-transports.md)
- Wiki: [Runtime Implementation](../../wiki/project/runtime-implementation.md),
  [ZIO Blocks](../../wiki/scala/zio-blocks.md)
- Pull request: <https://github.com/sideeffffect/scala-reactors/pull/15>
