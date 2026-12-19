# Effect Capabilities

A reaction body may draw **random numbers** and do **external I/O** only if its builder declares
them, as it declares checked exceptions with `throws[X]`:

- `reaction(t).uses[Rng]` gives the body deterministic random numbers (`Rng.nextInt`, ...). They
  depend only on the program seed, the tag and the reaction's name, so the same seed gives the
  same run.
- `reaction(t).uses[Io]` gives the body the console, files and the network (`Io.println`,
  `Io.readFile`, `Io.httpGet`, ...). Direct I/O (`println`, `java.nio`, ...) is a compile error in
  every body.

The engine records per reaction whether it is **pure** (no `Io`, no physical time). A debug run
option, `verifyDeterminism`, runs each pure reaction twice on the same snapshot and fails the run
if the two runs differ. `Io` reactions never run twice.

| Artefact | Path |
|---|---|
| Spec | [`specs/035-effect-capabilities.allium`](../../specs/035-effect-capabilities.allium) |
| Scenarios | [`features/035-effect-capabilities/`](../../features/035-effect-capabilities/) |
| Code | `modules/core/src/reactors/cap/Contexts.scala` (`Uses`, `Io`, `Rng`), `cap/Builders.scala` (`ReactionBuilder.uses`, `MutationBuilder.uses`), `Capabilities.scala` (`Capability.Kind`), `IoDriver.scala` (`IoDriver`, `SplitMix`), `Replay.scala` (`Replay`), `Model.scala` (`Reaction.isPure`), `Engine.scala` (`RunConfig.seed`/`verifyDeterminism`/`io`, `Scheduler.runOne`), `BodyCheck.scala` (`externalIo`), `LfOptions.scala` (`--seed`, `--verify-determinism`); `modules/lf/src/reactors/tools/ScalaGenerator.scala` (`capabilitiesOf`, target property `seed`) |
| Wiki | [Safe Scala for scala-reactors](../../wiki/project/safe-scala-for-reactors.md), [Safe Mode and Capture Checking](../../wiki/scala/safe-mode-and-capture-checking.md) |

## Example

```scala
import language.experimental.safe
import reactors.cap.*

class Dice extends Reactor:
  val t: Timer^ = timer(Duration.Zero, 1.ms)
  val out: Output[Int]^ = output[Int]
  // Pure: the engine may run it again (replay, later rollback).
  reaction(t).uses[Rng].effects(out) { out.set(Rng.between(1, 7)) }

class Logger extends Reactor:
  val in: Input[Int]^ = input[Int]
  // Impure: never run twice.
  reaction(in).uses[Io] { Io.println(s"rolled ${in.get}") }
```

```scala
// Same seed, same numbers; verify that every pure reaction is deterministic.
family.runSync(Top(), RunConfig(fast = true, seed = 7, verifyDeterminism = true))
```

## What is checked, and by what

| Misuse | Caught by | When | Message |
|---|---|---|---|
| `Io.println` without `uses[Io]` | missing `Uses[Io]` (`@implicitNotFound`) | compile | `I/O needs `uses[Io]` on the reaction builder (then call Io.println, Io.readFile, ...)` |
| `Rng.nextInt` without `uses[Rng]` | missing `Uses[Rng]` | compile | `random numbers need `uses[Rng]` on the reaction builder (then call Rng.nextInt, ...)` |
| `println`, `Console`, `java.io`, `java.nio`, `java.net`, `scala.io`, processes in a body | `BodyCheck` (every source, not only safe mode) | compile | `external I/O in a reaction body: scala.Predef.println does I/O; declare uses[Io] on the builder and call Io (Io.println, Io.readFile, ...)` |
| `Io`/`Rng` reached through a cast, in safe mode | safe mode (`CapabilityCastRejected`) | compile | `Cannot use asInstanceOf in safe mode` |
| `Io`/`Rng` reached through a cast (no safe mode) | engine | run | `reaction main.reaction_1 uses Rng, which it does not declare (uses[Rng])`, `... does I/O, which it does not declare (uses[Io])` |
| a "pure" reaction that reads hidden state | engine with `verifyDeterminism` | run | `reaction main.reaction_1 is not deterministic at (0, 0): a second run on the same inputs differs: writes: first ..., then ...` |

```mermaid
flowchart LR
  B["reaction(t)"] -->|"uses[Rng]"| R["Uses[Rng]"]
  B -->|"uses[Io]"| I["Uses[Io]"]
  R --> RN["Rng.nextInt(...) needs Uses[Rng]"]
  I --> IO["Io.println(...) needs Uses[Io]"]
  B -->|"no uses"| C["Uses[Any]"]
  C -.->|"compile error"| RN
  C -.->|"compile error"| IO
```

## How it works

A body gets a second context parameter, `Uses[U]` (`(Ctx, Uses[U]) ?->{C} Unit`). It starts as
`Uses[Any]`; `uses[Io]` makes it `Uses[U & Io]`. `Uses` is covariant, so `Uses[Io & Rng]` is a
`Uses[Io]` and a `Uses[Rng]`, which the operations of `object Io` and `object Rng` take as a
`using` parameter. The missing given names the fix (`@implicitNotFound`). It is a separate
parameter, not an intersection with `Ctx`: the capture set of `A & B` is the meet of both, so a
closure over it would pass as pure (raw/scala/2026-12-19-phase3-port.md). The builder also records
the capability (`Reaction.capabilities`); the engine checks it at run time for dynamic reactions,
which the compiler does not check.

### Random numbers

Each run of a body gets a fresh SplitMix64 generator. Its seed is a hash of the program seed
(`RunConfig.seed`, LF target property `seed`, command line `--seed n`; default 0), the tag
relative to the start (time and microstep) and the reaction's full name. Hence:

- the same seed gives the same numbers on both library families, with any worker count, in fast
  and in real time (the tag is logical);
- a second run of the same reaction at the same tag (replay) draws the same numbers, so `Rng`
  keeps a reaction pure;
- two reactions, or two tags, get independent streams.

### Purity and replay

```mermaid
sequenceDiagram
  participant S as Scheduler.runOne
  participant B1 as Buffer (first run)
  participant B2 as Buffer (second run)
  participant P as Program state
  S->>B1: run body (ports, actions, state of this tag)
  alt verifyDeterminism and pure and own body
    S->>B2: run body again (same snapshot, same Rng seed)
    S->>S: Replay.diff(outcome(B1), outcome(B2))
    alt differs
      S-->>S: ReactorError "is not deterministic"
    end
  end
  S->>P: commit B1 (state, then ports, schedules at commit)
```

The engine already runs a body into a buffer and commits the buffer later. Replay runs the body a
second time into a fresh buffer, before the first one commits, so both runs see the same port and
action values, the same state and the same `Rng` seed. It compares the outcomes: port writes,
action schedules (value and delay), state writes, mode change, stop request, watchdog starts and
stops, and the count of side effects outside the tag. A difference fails the run with a
`ReactorError`; it is not a fault for a supervisor (it is a bug of the program, not of one run).

Replayed: reactions that are pure (`Reaction.isPure`: no `uses[Io]`, no physical time) and not
mutations, when their own body runs. Not replayed: `Io` reactions (their effects are outside the
program), reactions with physical time (`withPhysicalTime`, physical reactions), deadline and tardy
handlers (physical time chose them), mutations (each run creates new reactor objects), watchdog
handlers.

**Reuse.** The two parts are separate on purpose: `Replay.replayable` (may this reaction run
again?) and `Replay.Outcome` (what one run did, comparable). Rollback (Time Warp style
optimistic execution) and speculative execution need the same: run a pure reaction into a
buffer, keep or drop the buffer, and run it again later on a restored snapshot. `Io` reactions
are the boundary: they must wait until their inputs are final.

What replay cannot see: mutation of a mutable state value in place (safe mode forbids mutable
objects in generated code) and differences that happen to be equal in both runs.

### I/O

`IoDriver` is the engine side of `Io`: `RunConfig.io` chooses it. `IoDriver.Default` is the
process console, file system and network; `IoDriver.Recording` keeps output in memory (tests).

## LF

LF has no effect annotation. The Scala generator declares `uses[Io]` for a reaction whose body
names `Io.` and `uses[Rng]` for one that names `Rng.` (`ScalaGenerator.capabilitiesOf`, a token
match that ignores `MyIo.` and `a.Rng`). A `@pure` reaction gets neither (it has no context). The
target property `seed` sets `RunConfig.seed`; the generated `main` also takes `--seed n` and
`--verify-determinism`. `seed` is a reserved parameter name of a main reactor.

```lf
target Scala { seed: 42 }
reactor Dice {
  output out: Int
  timer t
  reaction(t) -> out {=
    val n = Rng.nextInt(6)
    Io.println(s"rolled $n")
    out.set(n)
  =}
}
```

generates `reaction(t).effects(out).uses[Io].uses[Rng] { ... }` and `RunConfig(seed = 42L)`.

## Deviations from upstream

1. **I/O and random numbers need a declaration.** Upstream bodies call `printf`, `fopen` or
   `rand()` freely. Argument: determinism is the point of reactors (Lee 2021; Lohstroh et al.
   2019), and a reaction that does I/O cannot be run again. Making the effect visible in the type
   lets the engine know which reactions are pure, which replay, rollback and speculative execution
   need. Upstream reactor-c cannot know it.
2. **The generator infers the declaration from the body text.** Upstream LF has no annotation to
   copy. Options were: emit `uses[Io]` for every body (simple, but then no reaction is pure and
   replay checks nothing), add a new LF attribute (`@io`; changes the LF language), or infer from
   the body. Inference keeps LF sources unchanged and keeps reactions pure by default. It is
   fail-safe: a body that reaches `Io` only through a helper does not compile (the missing given
   asks for `uses[Io]`), so a wrong inference is never a silently impure reaction.
3. **Random numbers per run, from the seed, the tag and the name.** Upstream `rand()` has one
   global state, so the numbers depend on the execution order of reactions (nondeterministic with
   several workers). A per-run generator gives the same numbers with any order and lets a replay
   draw the same numbers.
4. **The declaration is checked at compile time.** A safe-mode source cannot reach `Io` or `Rng`
   without the declaration: the only way is a cast, and safe mode rejects every cast
   (`CapabilityCastRejected`). The run-time check stays for sources without safe mode. Argument:
   every generated LF file is compiled in safe mode, so for LF programs the declaration is a proof,
   not a test.
