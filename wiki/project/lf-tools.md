# LF Tools

> Sources: First-hand implementation and tests, 2026-12-02; Lingua Franca repository test corpus, commit f98cfbe, 2026-12-02
> Raw: none (first-hand experience; corpus files vendored in `lfsyntax/test/resources/corpus/`)

## Overview

Tools for working with [Lingua Franca](../reactors/lingua-franca.md) from Scala: a parser and
formatter for the full LF grammar (module `lfsyntax`), and a validator, elaborator, LF→Scala
generator, Scala→LF exporter and diagram export on top of the runtime (module `lf`). The CLI
`lfs` (module `cli`) exposes them. LF files with `target Scala` run on the
[Scala runtime](runtime-implementation.md). The parser and formatter accept all 1304 `.lf`
files in the LF test corpus (all targets), with round trip and idempotence.

## Parser and formatter (`lfsyntax/src/reactors/lf/`)

- `Parser.parse(text): Either[ParseError, Model]`, written with cats-parse
  ([cats-parse gotchas](../scala/cats-parse-gotchas.md)). `ParseError` has line, column, message
  and the line text.
- AST (`Ast.scala`): positions are in a **second parameter list** (`Foo(...)(pos)`), so equality
  ignores positions. Target code `{= ... =}` is `Code`, compared by normalized text. Comments are
  kept (`Comment(text, trailing)`) so the formatter does not lose them.
- `Formatter.format(model)`: canonical layout; `format(parse(format(x))) == format(x)`.
- Tests: `ParserSuite` (42), `FormatterSuite` (15), `CorpusSuite` (20 vendored files; set
  `LF_CORPUS=<lingua-franca>/test` to run the full corpus), plus `ParserPropertySuite` (random AST
  round trip) and `ParserFuzzSuite` (mutated corpus) — see
  [Property-Based Testing](../skills/property-based-testing.md). These found two formatter bugs
  (empty parameter list on a long header; `@attr` before an iterated connection), now fixed.

## Validator and elaborator (`lf/src/reactors/tools/`)

- `LfProgram.load(path)` parses a file and its `import`s (`LfProgram.resolve`).
- `Elaborator` evaluates parameters, instantiates classes into dynamic `Reactor` objects
  (`DynReactor`), and assembles them with the runtime's `Assembly`. So levels, causality loops
  and widths come from the **same code** that runs programs. Reaction bodies are not executed.
- `Validator.validate(prog)`: target, main reactor, duplicate names, unknown references,
  directions, time units, policies, modes (one initial mode); then elaboration and assembly of
  every class. Messages: `Diagnostic(severity, message, file, pos)`.

## LF → Scala (`ScalaGenerator.generate`)

Conventions of the Scala target (see `examples/lf/*.lf` and `examples/src/examples/gen/`):

- `target Scala`; other targets are **rejected** (owner decision).
- Types and target code are Scala. Parameters become `val` constructor parameters.
  `time` maps to `Duration`; time literals map to `100.ms`, `1.sec`.
- Reaction bodies are imperative Scala with helpers `tag`, `startTime`, `elapsed`,
  `requestStop()`, `setMode(m)`; ports use `x.get`, `y.set(v)`; state uses `n.get`, `n.set(v)`.
- `@pure` on a reaction makes the body a pure function `View => Effects`.
- Declarations use named builders (`outputNamed[Int]("y", "Int")`) that keep the LF name and
  type text, and `lfSource(...)` records LF expressions (parameter references, widths, delays),
  so the exporter can reproduce the LF.
- A `<Main>Main` object holds `config` (from target properties: `fast`, `timeout`, `keepalive`,
  `workers`) and `program()`.
- Golden files in `examples/src/examples/gen/`; `ExamplesSuite` compares them and runs them.

## Scala → LF (`LfExporter.toLf`)

- Input: an assembled program. Classes are keyed by Scala class name (first instance wins);
  the main class comes last. Reaction bodies come from the macro-captured source text.
- Expressions: recorded `lfSource` text first; else the value (`Duration` → LF time). A plain
  identifier becomes a parameter reference (`period`), not `{= period =}`.
- Instance arguments equal to the parameter default are left out.
- Limits: one class per Scala class (instances that differ in structure are not separate
  classes); a reference to one bank member is an error.
- `ExamplesSuite` checks the round trip LF → Scala → LF on 5 programs after normalization
  (times in ns, member order ignored except reactions, default arguments dropped, comments
  ignored).

## Diagrams and CLI

- `Diagram.dot(asm)` (Graphviz) and `Diagram.mermaid(asm)`: reactors as clusters, ports,
  reactions with levels; `--precedence` adds precedence edges.
- `lfs` commands: `parse`, `fmt [--check|--write]`, `check`, `levels`, `diagram [--mermaid]
  [--precedence]`, `gen-scala [--package p] [--out dir]`, `gen-lf <class>` (a no-arg
  `Reactor` class or a generated `...Main` object on the classpath). Usage in `README.md`.
  Tests: `cli/test/src/reactors/cli/CliSuite.scala`.

## Open questions

- `lfc` compatibility: the Scala target is not upstream; LF tools from lf-lang reject it.
- Federation, mutations and enclaves parse and format, but the runtime does not execute them.
- The validator does not type-check target code; errors in reaction bodies show up only when
  the generated Scala compiles.

## See Also

- [Property-Based Testing](../skills/property-based-testing.md)
- [Runtime Implementation](runtime-implementation.md)
- [LF Advanced Features](../reactors/lf-advanced-features.md)
- [Precedence Graph](../reactors/precedence-graph.md)
- [Scala 3 Reactor Runtime: Design Options](scala-design-options.md)
