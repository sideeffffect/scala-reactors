# Skill: Property-Based Testing

> Sources: First-hand implementation and test runs, 2026-12-02 (extended the same day: multi-reaction
> networks, actions, banks, modes, shrinking, scheduler seeds)
> Raw: none (first-hand work; code is the source)

## Overview

The example tests check hand-picked programs. Property tests check laws over **random** reactor
networks and random LF syntax trees. Three strategies give the most value: **model-based** tests
(runtime vs. an independent reference simulator), **metamorphic** tests (same program, different
execution settings, same trace) and **differential** tests (two pipelines that must agree). On the
first run they found three real bugs (self-loop causality, two formatter bugs). Every other
failure was a wrong assumption in a test model (pile-up, `update`/`replace`, start tag); each is
listed below, because the next agent will make the same assumption.

## Libraries (Mill, `build.mill` `CommonTests` and `features`)

| Library | Version | Use |
|---------|---------|-----|
| `org.scalameta::munit-scalacheck` | 1.3.1 | ScalaCheck `Gen`, `Prop.forAll`, `Shrink` |
| `com.chilipiper::allium-scalacheck` | 0.1.0 | `PropertyCheck.run` inside a Gherkin step |
| `org.typelevel::cats-effect-testkit` | 3.7.1 | `TestControl` virtual clock (`features-typelevel`) |

Since 2026-12-06 the properties are "for any" scenarios; `scalacheck-effect-munit` is removed.
Effectful properties run the program synchronously (`Family.runSync`, `Family.runVirtual`).

## Test inventory

| Suite | Strategy | What it checks |
|-------|----------|----------------|
| `features/001-logical-time` (was `TimePropertySuite`) | algebraic laws | `Tag` order = lexicographic `(time, microstep)`, total, transitive; `delay` strictly increasing and monotone in tag and duration; `delay(0)` = next microstep; `Duration.show` ↔ `Duration.of` round trip, largest unit; literals; unit aliases; `Forever` absorbs `+` |
| `features/004-precedence-and-levels` (was `NetworkPropertySuite`) | model-based | runtime output of a random network = `RandomNetworks.simulate` (reference simulator written from LF semantics) |
| same, `features/008-startup-shutdown-stop`, `features/009-deadlines` | metamorphic | `workers = 1` vs `2/4/8` give equal traces (004); real-time mode under a virtual clock (`Family.runVirtual`) with a random scheduler seed and 1/2/4 workers = fast mode (008); with a deadline on every reaction and a virtual clock, no handler runs and the trace equals the plain one (009) |
| same | graph oracle | causality loop iff the reaction graph has a cycle; levels = longest path; precedence = declaration order inside a reactor + every reaction of the source before every reaction of the target of an undelayed edge |
| same | shrinker | `Shrink[NetSpec]` keeps every generator invariant (`RandomNetworks.valid`) |
| `features/010-modes`, `features/011-banks-and-multiports` (Gherkin "for any" scenarios, both families; were in `NetworkPropertySuite` until 2026-12-06) | metamorphic | each member of a bank of 1–3 copies = the network alone; modes: a copy in the initial mode stops at the switch, a copy in the reset target starts fresh at `(switch, 1)`; after a `history` return the old copy continues, shifted by the time away |
| `features/006-logical-actions`, `features/007-physical-actions` ("for any" scenarios, both families; was `ActionPropertySuite`) | model-based | physical action fed from outside under a virtual clock (`Family.runVirtual`): tag = physical call time + min delay, same instant piles up; logical and physical action `min_spacing` with all four policies = a model of the `lf_schedule_trigger` rules (physical: cases where `replace`/`update` race with an event due at the call instant are skipped; logical: `min_spacing` 0 included); fixed same-tag collision cases from the cross-target experiment ([Action Collision Semantics](../reactors/action-collision-semantics.md)) |
| `features/021-lf-formatter` (`LfFormatterSteps`; was `ParserPropertySuite`) | round trip | random ASTs (`AstGen.scala`, almost the whole grammar, with a `Shrink[Model]`): `parse(format(m)) == m`, `format` idempotent, each member alone round-trips |
| `features/020-lf-parser` (`LfParserSteps`; was `ParserFuzzSuite`) | mutation fuzzing | corpus files with 1–4 edits (delete, insert LF token, duplicate, swap, delete line), token soup, random ASCII: parser never throws (incl. `StackOverflowError`), error positions point at real lines, accepted input round-trips |
| `features/022-lf-validator`, `features/024-lf-exporter` (steps `LfValidatorSteps`, `LfExporterSteps`; was `DifferentialPropertySuite`) | differential | same network as Scala DSL (`Assembly.of`) and as LF text (`RandomNetworks.toLf` → parser → `Validator` / `Elaborator`): same loops, levels, precedence, edges; `LfExporter` output validates and elaborates to the same levels |

`modules/core/test/src/reactors/RandomNetworks.scala` holds the generator, the reactors (`RNode`, `RNet`),
the reference simulator, the graph oracle and the LF printer. `lf.test` depends on `core.test`
(`moduleDeps`) to reuse it.

## The random network

- Nodes `0 until n` (n ≤ 8), each with an optional timer, an optional logical action (min delay 0
  or 1–8 ms), inputs `in0..ink` (one per incoming edge), one output, a counter state, and 1–3
  reactions. Each reaction has its own triggers (a subset of inputs, timer, action), reads every
  input (`uses` for the rest), writes the output, and is imperative or pure at random.
  Output = hash of node, reaction, fire count, timer presence, action value and every input.
- A reaction that does not trigger on the action may schedule it (value = its output) when the
  count is a multiple of 3. A reaction triggered by the action never schedules it, so `after 0`
  action chains stay finite.
- Forward edges (`i < j`) may be undelayed, `after 0` or `after d`. Backward edges and self loops
  always have a **positive** delay: a cycle of `after 0` edges is Zeno and never reaches the
  timeout. With `genNet(loops = true)` backward edges may be undelayed (causality loops).
- Nodes without inputs always get a timer, else the reaction has no trigger.
- Since 2026-12-06 nodes may sit in up to two composites (`groups`, `groupParent`; the second may
  sit inside the first). An edge between composites passes through pass-through ports `x<edge>`
  (`RScope`, `NetSpec.route`); its delay is on the connection in the lowest common container.
  The oracles stay flat because pass-through connections do not change the semantics. Random
  composites make reactor-level loops that are no reaction-level loops (false loops), and
  `toLf` prints the same composites, so the 022 differential test covers hierarchy too. Fixture
  paths: `fired` reads node `j` at `spec.path(j)` (`g0.g1.n3`). `genNet(nested = false)` gives
  flat networks. Mutation check: dropping the connections declared inside composites in
  `Assembly.contribution` makes 2 properties of 004 fail; before, no generated network had a
  composite, so the bug was invisible.
- Timeout 40 ms; times are whole milliseconds, so tags collide often (good for tie-breaking bugs).

## Findings

1. **Bug, fixed**: `Assembly` skipped every precedence self edge (`r != p.order`), so a reaction
   whose output reaches its own trigger through a parent connection was accepted. Now only a
   direct read of the written port is exempt. Regression scenario in `features/004-precedence-and-levels`. Mutation check:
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
   Regression scenarios for 3 and 4 are in `features/021-lf-formatter/lf-formatter.feature`.
5. **Test model wrong, runtime right**: a physical action called at the start instant (time 0,
   min delay 0) gets `(0, 1)`, not `(0, 0)`: the start tag has already run, and an event tag must
   be after the current tag (rule 5 in [Actions and Timers](../reactors/actions-and-timers.md)).
6. **Test model wrong, runtime right**: `replace` overwrites the payload of the pending event and
   `update` removes it, so both can lose the first value; `update` does not keep call order or
   spacing against older events. Ad-hoc invariants failed three times in a row; a direct model of
   the seven `lf_schedule_trigger` rules passed at once. Lesson: for a rule list, model the rules.
7. **Mode entry, confirmed**: after a reset transition at `(S, 0)`, the new mode's contents behave
   like a fresh run started at `(S, 1)`: a relative tag `(0, m)` maps to `(S, 1 + m)`, `(t, m)`
   with t > 0 maps to `(S + t, m)`.
8. **History entry, confirmed**: reset to another mode at `(S1, 0)`, history back at `(S2, 0)`.
   Nothing of the old mode runs in between; an event that the plain run has at `(t, m)` with
   t > S1 happens at `(t + S2 − S1, m)`. Events at the switch instants are not compared.
9. **Deadlines**: under `TestControl` virtual time does not advance while reactions run, so lag
   is 0 and no deadline (even 0) is missed: the check is strict, `lag > d`.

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
- Print the spec (`NetSpec.toString`) as the assertion clue. `Shrink[NetSpec]` (a `given` in
  `RandomNetworks`; import `RandomNetworks.given`) removes nodes, edges, reactions, timers and
  actions, then normalizes (renumbers channels, drops trigger-less reactions).
- Any other generated argument that must stay in range: wrap it in a case class without a
  `Shrink` (`Fixed[A]`, `Sched`, `Feed`, `Calls`). A shrunk `workers = 0` or seed `""` gives a
  confusing second failure that hides the first.
- `TestControl.executeEmbed(io, seed = Some(s))`: `s` is **Base64 of the decimal text of a
  `Long`** (`TestContext.apply(String)` decodes, then `toLong`). Random bytes give
  `NumberFormatException`. The seed permutes tasks that are ready at the same virtual time.
- A property that passes on the first run may be vacuous: check it by mutation (break the code,
  see it fail), and prefer an **independent** oracle over comparing a component with itself (the
  LF validator uses `Assembly`, so validator-vs-assembly alone cannot find assembly bugs).

## How to run

```sh
./mill features-typelevel.test + features-zio.test   # every "for any" scenario, both families
./mill features-typelevel.test.testOnly reactors.features.typelevel.TypelevelFeaturesSuite -- '*004*'
```

Every property is a "for any" scenario that runs on both families (`PropertyCheck.run` in a
step, allium-scalacheck); the munit property suites are deleted (2026-12-06).

A failure returns `PropertyFailed` with the shrunk counterexample; the step fails with it.
`PropertyCheck.run(name, prop, minSuccessfulTests)` (allium-scalacheck 0.1.0) takes no seed, so to
replay a failure, copy the counterexample into a fixed-input scenario (a regression scenario).

## See Also

- [Runtime Implementation](../project/runtime-implementation.md)
- [LF Tools](../project/lf-tools.md)
- [Cats Effect TestControl](../scala/cats-effect-testcontrol.md)
- [Deterministic Simulation Testing](../concurrency/deterministic-simulation-testing.md)
- [Precedence Graph](../reactors/precedence-graph.md)
- [Deflake Real-Time Scenarios](deflake-real-time-scenarios.md): real-time scenarios that fail under load
