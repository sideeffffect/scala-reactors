# Recheck of our workarounds on nightly 20261230, and unused Scala 3 features

> Source: first-hand probes on scala-reactors, PR 8 branch at `1cd650d`; compilers `3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY` and `3.11.0-RC1-bin-20261230-043d705-NIGHTLY`; `gh issue view` for each issue linked in the register
> Collected: 2026-12-30
> Published: 2026-12-30

## Method

One small file per register row, compiled with `dotty.tools.dotc.Main -Wall` by both nightlies.
`DynamicBank.scala` was compiled in one run with all sources of `core`.

## Upstream state

42 commits are between the two nightlies. Of the issues linked in the register, only #27737 (fixed by
#27883, the safe-mode race S9-1) changed. All other linked open issues are still open.

## Probes, old nightly against new nightly

| Row | Old | New |
|-----|-----|-----|
| S2-1, S2-4, S2-9, S6-3, S6-5, P4-F2, I10, P3-F12 | error | same error |
| P3-F16 (`p - 5L` on an exported opaque type) | error | same error |
| S2-8 (catch of `Throwable`) | warning | same warning |
| P3-F13 (`DynamicBank` in the compilation run of `Builder.scala`) | error | same error: "References {C, E} are not all included in the allowed capture set {}", 3 places |
| S2-3, S2-5, S9-5, P4-F1, Q6, P3-F14 | compiles | compiles: the small file does not reproduce the row, so it says nothing |

Not probed: P3-F11, S3-1, S6-6, F1, F5, F7, the unused-import row.

## Zinc and macros

Two modules, `b` calls a macro and an inline method of `a`. After an edit of only the macro body, or of
only a private member of an object that the macro calls, `./mill b.run` shows the new text. Both
nightlies do this. So the stale call sites of E51 do not reproduce in a small build; the nightly
did not change it.

## What safe mode accepts in a body (new nightly)

Accepted: `java.lang.Math.random()`, `scala.math.random()`, `java.time.Clock.systemUTC().millis()`,
`java.time.Instant.now()`, `java.time.LocalDate.now()`, `scala.util.Random.nextInt()`,
`scala.util.Random().nextInt()`, `scala.util.Random(1L).nextInt()`, `new Object().hashCode`.

Rejected: `ThreadLocalRandom`, `java.util.Date`, `UUID.randomUUID`, `Deadline.now`, `Source.fromFile`,
`sys.env`, `sys.props`, `System.identityHashCode`, `Thread.currentThread`.

A case class with a `var` in a capture-checked file is rejected: "Mutable variable n is defined in a
class that does not extend `Stateful` or `Mutable`".

## Flags

- `-language:strictEquality` was on since `5b3d9d8` (2026-12-07). A merge of `main` into the PR
  branch dropped the flag and all `CanEqual` instances. `core` then had 53 errors with the flag.
- `-Yexplicit-nulls`: 2 errors in `core` (`LevelPool.current`), 8 in `lf` (all groups of a
  `Regex.Match`, type `String | Null`), 0 in the other main modules.

## Safe mode and capture checking in the tool modules

- `lfsyntax`: compiles in safe mode without a change.
- `lfparser-zio` in safe mode: 3 errors (`ListBuffer`, `java.util.Arrays.binarySearch`).
- `lfparser-zio` with capture checking: "Capability `contextual$113` outlives its scope" for
  `opt(p: Fail ?=> A)` when `A` is a function type with `=>`: the builder function that a production
  returns could keep the `boundary.Label`. With `->` in the two type aliases (`K`, `AttrMemberK`) it
  compiles.
