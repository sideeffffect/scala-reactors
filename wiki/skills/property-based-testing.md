# Skill: Property-Based Testing

> Sources: First-hand implementation and test runs, 2026-12-02
> Raw: none (first-hand work; code is the source)

## Overview

The example tests check hand-picked programs. Property tests check laws over **random** reactor
networks and random LF syntax trees. Three strategies give the most value: **model-based** tests
(runtime vs. an independent reference simulator), **metamorphic** tests (same program, different
execution settings, same trace) and **differential** tests (two pipelines that must agree). On the
first run they found three real bugs (self-loop causality, two formatter bugs) and one wrong
assumption in the reference model (same-tag pile-up).

## Libraries (Mill, all test modules, `build.mill` `CommonTests`)

| Library | Version | Use |
|---------|---------|-----|
| `org.scalameta::munit-scalacheck` | 1.3.1 | `ScalaCheckSuite`, `property(...)`, `Prop.forAll` |
| `org.typelevel::scalacheck-effect-munit` | 2.1.0 | `ScalaCheckEffectSuite`, `PropF.forAllF` for `IO` properties |
| `org.typelevel::cats-effect-testkit` | 3.7.1 | `TestControl` virtual clock |

Mix: `class S extends CatsEffectSuite with ScalaCheckEffectSuite`, then
`test("..."): PropF.forAllF(gen)(x => io.map(assert...))`.

## Test inventory

| Suite | Strategy | What it checks |
|-------|----------|----------------|
| `core/test/src/reactors/TimePropertySuite.scala` | algebraic laws | `Tag` order = lexicographic `(time, microstep)`, total, transitive; `delay` strictly increasing and monotone in tag and duration; `delay(0)` = next microstep; `Duration.show` ↔ `Duration.of` round trip, largest unit; literals; unit aliases; `Forever` absorbs `+` |
| `core/test/src/reactors/NetworkPropertySuite.scala` | model-based | runtime output of a random network = `RandomNetworks.simulate` (reference simulator written from LF semantics) |
| same | metamorphic | `workers = 1` vs `2/4/8` give equal traces; real-time mode under `TestControl` = fast mode |
| same | graph oracle | causality loop iff the undelayed edge graph has a cycle; levels = longest undelayed path; precedence = undelayed edges |
| `lfsyntax/test/src/reactors/lf/ParserPropertySuite.scala` | round trip | random ASTs (`AstGen.scala`, almost the whole grammar, with a `Shrink[Model]`): `parse(format(m)) == m`, `format` idempotent, each member alone round-trips |
| `lfsyntax/test/src/reactors/lf/ParserFuzzSuite.scala` | mutation fuzzing | corpus files with 1–4 edits (delete, insert LF token, duplicate, swap, delete line), token soup, random ASCII: parser never throws (incl. `StackOverflowError`), error positions point at real lines, accepted input round-trips |
| `lf/test/src/reactors/tools/DifferentialPropertySuite.scala` | differential | same network as Scala DSL (`Assembly.of`) and as LF text (`RandomNetworks.toLf` → parser → `Validator` / `Elaborator`): same loops, levels, precedence, edges; `LfExporter` output validates and elaborates to the same levels |

`core/test/src/reactors/RandomNetworks.scala` holds the generator, the reactors (`RNode`, `RNet`),
the reference simulator, the graph oracle and the LF printer. `lf.test` depends on `core.test`
(`moduleDeps`) to reuse it.

## The random network

- Nodes `0 until n` (n ≤ 8), each with an optional timer, inputs `in0..ink` (one per incoming
  edge), one output, a counter state, and one reaction (imperative or pure, chosen at random).
  Output = hash of node index, fire count, timer presence and every input (absent inputs count).
- Forward edges (`i < j`) may be undelayed, `after 0` or `after d`. Backward edges and self loops
  always have a **positive** delay: a cycle of `after 0` edges is Zeno and never reaches the
  timeout. With `genNet(loops = true)` backward edges may be undelayed (causality loops).
- Nodes without inputs always get a timer, else the reaction has no trigger.
- Timeout 40 ms; times are whole milliseconds, so tags collide often (good for tie-breaking bugs).

## Findings

1. **Bug, fixed**: `Assembly` skipped every precedence self edge (`r != p.order`), so a reaction
   whose output reaches its own trigger through a parent connection was accepted. Now only a
   direct read of the written port is exempt. Regression test in `RuntimeSuite`. Mutation check:
   reverting the fix makes 2 properties fail.
2. **Reference model was wrong, runtime right**: two `after 10 ms` events from `(14 ms, 0)` and
   `(14 ms, 1)` both map to `(24 ms, 0)` (positive delay resets the microstep). The runtime moves
   the second to `(24 ms, 1)` (pile-up, handbook rule; see
   [Actions and Timers](../reactors/actions-and-timers.md)). The model overwrote. Fixed the model.

3. **Formatter bug, fixed**: a reactor with no parameters but a header over 100 characters (or a
   multi-line code type parameter) was written as `(\n\n)`, which does not parse. Now an empty
   parameter list always gives the one-line header (`Formatter.scala`, reactor header).
4. **Formatter bug, fixed**: `@icon` before an iterated connection `(a, b)+ -> c` is re-read with
   `(a, b)` as the attribute's arguments. Now the formatter writes `@icon()` in that case.
   Regression tests for 3 and 4 are at the end of `FormatterSuite.scala`.

## AST generator constraints (what LF source cannot express)

Identifiers are never keywords; comment text has no outer blanks (the parser trims); a trailing
comment comes last; no `AttrParam(None, None)`; timer period needs an offset, action min spacing
needs min delay, policy needs min spacing; mode members only of kinds the grammar allows; config
paths start with a letter; `=}` inside code only within strings, chars or block comments. Each
constraint has a comment in `AstGen.scala`. Never add one without such a reason.

## Gotchas

- `Gen.choose(1, 6)` shrinks **outside** its range (to 0). Use `Prop.forAllNoShrink` or a guard.
- munit truncates large `Map` diffs to `...`. Compare per node as multi-line strings to get a
  readable line diff.
- Print the spec (`NetSpec.toString`) as the assertion clue; there is no `Shrink` for it, so the
  failing case is the raw generated one.
- A property that passes on the first run may be vacuous: check it by mutation (break the code,
  see it fail), and prefer an **independent** oracle over comparing a component with itself (the
  LF validator uses `Assembly`, so validator-vs-assembly alone cannot find assembly bugs).

## How to run

```sh
./mill core.test.testOnly reactors.NetworkPropertySuite
./mill lf.test.testOnly reactors.tools.DifferentialPropertySuite
./mill lfsyntax.test.testOnly reactors.lf.ParserPropertySuite reactors.lf.ParserFuzzSuite
```

A failure prints `Failing seed: ...`. To replay it, temporarily add
`override def scalaCheckInitialSeed = "<seed>"` to the suite.

## See Also

- [Runtime Implementation](../project/runtime-implementation.md)
- [LF Tools](../project/lf-tools.md)
- [Cats Effect TestControl](../scala/cats-effect-testcontrol.md)
- [Deterministic Simulation Testing](../concurrency/deterministic-simulation-testing.md)
- [Precedence Graph](../reactors/precedence-graph.md)
