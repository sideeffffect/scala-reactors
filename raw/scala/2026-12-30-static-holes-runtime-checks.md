# E2: holes in the static effect check and the run-time checks that cover them (probes)

> Source: first-hand probes on scala-reactors, branch `pr8-cleanup` (after the old reaction API was removed), compiler `3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY`; tests `modules/core/test/src/reactors/RuntimeCheckSuite.scala`, `RuntimeCheckPrograms.scala`
> Collected: 2026-12-30
> Published: 2026-12-30

## Question

Owner decision E2: remove a run-time "declared effects only" check where the compiler covers it.
Which checks in `Engine.scala` (`Ctx.apply`, `Ctx.write`, `Ctx.schedule`, `Ctx.setMode`,
`ownWatchdog`) and `MutationKernel.checkDeclared` does the typed builder cover completely?

## Probe 1: a mutation connects an own output given to `.connects`

```scala
import language.experimental.captureChecking
import language.experimental.safe

final class ConnectsOwnOutput extends Stateless:
  val out: Output[Int] = Output[Int]
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction[S].on(startup).connects(out).mutation { (s, _) =>
      (s, Mutation.create("w", Worker(1)).flatMap(w => Mutation.connect(w.out, out)))
    }
  )
```

Result: compiles (capture checking, safe mode). `ReactionBuilder.connects(p: PortSet[?]^)` takes
any port set, so an own output joins the body's capture set without being an effect. At run time
`MutationKernel.checkDeclared` rejects it: `ReactorError` "... is not among its effects".
Without `.connects(out)` the body does not compile (feature 012 scenario
`rule-failure.ConnectionAdded.1`, error `->{Undeclared.this.out}`).

## Probe 2: a reaction built from data

```scala
final class FromData extends Stateless:
  val out: Output[Int] = Output[Int]
  override def outputs = Vector(out)
  override def reactions = Vector(
    Reaction.of[S](Vector(startup), Vector.empty, Vector.empty, None, None,
      Body.Pure[S]((s, _) => (s, out := 1), "out := 1"))
  )
```

Result: compiles (a file without capture checking; `Reaction.of` is `private[reactors]`, the
test is in package `reactors`). At run time `Ctx.write` rejects the write: "... is not among its
effects". The LF `Elaborator` builds every reaction this way.

## Command

```sh
./mill core.test.testOnly reactors.RuntimeCheckSuite
# Test run reactors.RuntimeCheckSuite finished: 0 failed, 0 ignored, 2 total
```

## Other holes (earlier probes, recorded elsewhere)

- `b(i).p` and `c.reactor.p` through pure views: register S5-3.
- A port reached through a method call or field result (`test(0).in`): register S6-2.
- Chained `withX` in a `.state[F]` body writes outside the footprint (`withX` returns the whole
  `S`): `Rec.stray` in `Scheduler.runOne`, test `FootprintParallelSuite` "a write outside the
  footprint is an error, not a lost write".

## Mutation check (`MutationKernel.checkDeclared`)

Not covered statically: a mutation body returns `Mutation[Any]`, whose changes carry no capture
set of effects, and `.connects` admits own outputs (probe 1). The check stays.
