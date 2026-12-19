# Causality: a zero-delay cycle that has no valid reaction order

A cycle of connections between two reactors can be a causality loop. Assembly rejects it before the program runs. An `after` delay or a different reaction order removes the loop.

## Source

- LF handbook, "Causality Loops": <https://www.lf-lang.org/docs/writing-reactors/causality-loops>.
  The three programs here are its three programs: the cycle, the cycle with `after 0`, and the cycle with reordered reactions.
- Local copy: [raw/lingua-franca/lf-handbook-causality-loops.md](../../../../../raw/lingua-franca/lf-handbook-causality-loops.md)
- Related: LF playground, "Zero-delay cycles" (`failing/CausalityLoop.lf` fails for the same reason):
  <https://github.com/lf-lang/playground-lingua-franca/tree/6823f3a/examples/C/src/zero-delay-cycles>.
  Local copy: [raw/lingua-franca/2026-12-19-playground-zero-delay-cycles.md](../../../../../raw/lingua-franca/2026-12-19-playground-zero-delay-cycles.md)
- Code: [Causality.scala](Causality.scala), test: [CausalitySuite.scala](../../../test/src/literature/causality/CausalitySuite.scala)

## What it teaches

- A connection without `after` takes zero logical time. A cycle of such connections is a zero-delay cycle.
- A zero-delay cycle is legal only if the reactions in it have an order.
- Two reactions of one reactor at one tag run in declaration order. This adds a precedence edge between them.
- In `B`, the input reaction is declared first and the startup reaction second.
  So the chain is: `a.reaction_1` before `b.reaction_1` before `b.reaction_2` before `a.reaction_1`.
  This is a cycle. No order satisfies it. That is a causality loop.
- Assembly finds the loop and throws `AssemblyError`. The message lists the reaction cycle.
- Fix 1: `after 0` on `a.y -> b.x`. The value goes to the next microstep, so the cycle has a delay.
- Fix 2: declare the startup reaction of `B` first. The precedence edge points the other way. The cycle is gone and no delay is necessary.

## Structure

The dashed edge is the declaration-order precedence inside `B` (`loop` and `delayed`).

```mermaid
flowchart LR
  startup(("startup")) --> bS
  subgraph Cycle
    subgraph A
      aR["reaction_1: x to y, adds 1"]
    end
    subgraph B
      bX["reaction_1: x to log"]
      bS["reaction_2: startup, y = 1"]
    end
    aR -- "a.y to b.x (after 0 in delayed)" --> bX
    bS -- "b.y to a.x" --> aR
    bX -. "declaration order" .-> bS
  end
  bX --> logOut(["b.log"])
```

In `reordered`, `B` declares the startup reaction first. Then `bS` is `reaction_1`, `bX` is `reaction_2`, and the dashed edge goes from `bS` to `bX`.

## Execution of the two fixes

```mermaid
sequenceDiagram
  participant A
  participant B
  Note over A,B: delayed (after 0)
  B->>A: tag (0, 0): startup sets b.y = 1
  Note over A: tag (0, 0): a.y = 2
  A->>B: delivered at tag (0, 1)
  Note over B: tag (0, 1): log 2
  Note over A,B: reordered (startup reaction first)
  B->>A: tag (0, 0): startup sets b.y = 1
  A->>B: tag (0, 0): a.y = 2
  Note over B: tag (0, 0): log 2
```

## Expected behaviour

| Program | Result |
| --- | --- |
| `loop` | `AssemblyError` with `causality loop: main.a.reaction_1 -> main.b.reaction_1 -> main.b.reaction_2 -> main.a.reaction_1` |
| `delayed` | `main.b.log` = `Tag(0, 1) -> 2` |
| `reordered` | `main.b.log` = `Tag(0, 0) -> 2` |

## Why it is implemented this way

- One class `Cycle` builds all three programs. The parameters `startupFirst` and `delay` are the only differences. So each fix is one change, as in the handbook.
- `B` declares its reactions through two private methods. The `if` calls them in one order or the other. Declaration order is the priority, so this is the whole fix.
- `loop` uses `Assembly.of` only. The error comes at assembly time, before any run. LF also rejects this program at compile time.
- `B` writes the received value to a `log` output port. The test reads it with `RunResult.valuesOf("main.b.log")` and checks the exact tag.
- Fast mode (`Run.fast`). There are no timers and no deadlines, so physical time does not matter.

## Deviations from the source

- The handbook reaction bodies are empty (`// ... something here ...`).
  Here `B` sends 1 at startup, `A` adds 1, and `B` logs what it gets. The values make the tags visible.
- The handbook shows the loop as a diagram. Here the loop is an exception message.

## How to run

```sh
./mill literature-zio.runMain literature.causality.causalityMain
./mill literature-zio.test.testOnly literature.causality.CausalitySuite
```
