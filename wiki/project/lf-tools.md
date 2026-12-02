# LF Tools

> Sources: First-hand implementation and tests, 2026-12-02; Lingua Franca repository test corpus, commit f98cfbe, 2026-12-02
> Raw: none (first-hand experience; corpus files vendored in `modules/lfsyntax/test/resources/corpus/`)

## Overview

Tools for working with [Lingua Franca](../reactors/lingua-franca.md) from Scala: a parser and
formatter for the full LF grammar (module `lfsyntax`), and a validator, elaborator, LF→Scala
generator, Scala→LF exporter and diagram export on top of the runtime (module `lf`). The CLI
`lfs` (module `cli`) exposes them. LF files with `target Scala` run on the
[Scala runtime](runtime-implementation.md). The parser and formatter accept all 1304 `.lf`
files in the LF test corpus (all targets), with round trip and idempotence.

## Parser and formatter (`modules/lfsyntax/src/reactors/lf/`)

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

## Validator and elaborator (`modules/lf/src/reactors/tools/`)

- `LfProgram.load(path)` parses a file and its `import`s (`LfProgram.resolve`).
- `Elaborator` evaluates parameters, instantiates classes into dynamic `Reactor` objects
  (`DynReactor`), and assembles them with the runtime's `Assembly`. So levels, causality loops
  and widths come from the **same code** that runs programs. Reaction bodies are not executed.
- `Validator.validate(prog)`: target, main reactor, duplicate names, unknown references,
  directions, time units, policies, modes (one initial mode); then elaboration and assembly of
  every class. Messages: `Diagnostic(severity, message, file, pos)`.

## LF → Scala (`ScalaGenerator.generate`)

Conventions of the Scala target (see `modules/examples/lf/*.lf` and `modules/examples/src/examples/gen/`):

- `target Scala`; other targets are **rejected** (owner decision).
- Types and target code are Scala. Parameters become `val` constructor parameters.
  `time` maps to `Duration`; time literals map to `100.ms`, `1.sec`.
- Reaction bodies are imperative Scala with helpers `tag`, `startTime`, `elapsed`,
  `requestStop()`, `setMode(m)`; ports use `x.get`, `y.set(v)`; state uses `n.get`, `n.set(v)`.
- `@pure` on a reaction makes the body a pure function `View => Effects`.
- Declarations use named builders (`outputNamed[Int]("y", "Int")`) that keep the LF name and
  type text, and `lfSource(...)` records LF expressions (parameter references, widths, delays),
  so the exporter can reproduce the LF.
- **Classes as traits** (2026-12-02): each LF class `X` becomes `class X(all params) extends
  Reactor, X.Body` plus `object X { trait Body extends Reactor, <bases>.Body }`. The trait holds
  the members; own parameters are abstract `val`s in the trait. So LF inheritance, including
  multiple inheritance and diamonds, maps to Scala trait linearization: a shared base initializes
  once, bases before subclasses (D, B, C, A for `A extends B, C`). The class constructor lists the
  parameters of all bases; a redeclared parameter takes the subclass default (`ParameterOverride`).
- **Generics:** `reactor R<T>` → `class R[T]`; a type parameter in target code
  (`<{= T: Numeric =}>`) is copied as Scala text and its name is the first identifier. A generic
  base must be extended by a class with the same type parameter names. Type arguments on a
  non-generic class are dropped with a warning (C accepts `new Count<int>()`).
- **Banks:** the member lambda's parameter is `bank_index` (the member index, as in C target
  code); an LF parameter reference `bank_index` in an argument means the **parent's** parameter
  and is generated as `this.bank_index`. The lambda parameter is `_` when unused (`-Werror`).
- `watchdog w(t) -> a {= h =}` → `val w = watchdogNamed("w", t, a) { h }`, emitted after
  actions; reaction bodies use `w.start()`, `w.stop()`.
- `@enclave c = new R()` → `enclaveNamed("c", R())`; on a bank, `enclaveBankNamed`. The
  elaborator (`addChild`/`addBank` with `enclave`) and the exporter (`Attribute("enclave")` when
  `isEnclave`) handle it too.
- An LF parameter must not be named like a `Reactor` member (`name`, `parent`, ...): error.
- `Options.packageOf` maps an LF file to its Scala package; imports then refer to that package.
  The conformance suite uses one package per LF file, so test files can reuse class names.
- A `<Main>Main` object holds `config` (from target properties: `fast`, `timeout`, `keepalive`,
  `workers`) and `program()`.
- Golden files in `modules/examples/src/examples/gen/`; `ExamplesSuite` compares them and runs them.
- **Conformance suite** (`modules/examples/test/src/examples/ConformanceSuite.scala`): LF tests of the C
  target ported to `target Scala` in `modules/examples/lf/conformance/` (multiports and banks,
  inheritance, generics, watchdogs, enclaves). Each program checks itself (`throw AssertionError`); the suite
  regenerates and compares the Scala in `modules/examples/src/examples/conformance/` and runs every
  program in fast mode. Status 2026-12-02: 86 programs pass: 68 from multiports, banks,
  inheritance and generics (all 57 C `multiport/` tests except `BankInitialization`, which tests
  the C helper `initialize_from_file`), 5 watchdog ports and 13 enclave ports (`Enclave*.lf`,
  `lib/SimpleEnclave.lf`). Not ported from C `enclave/`: `EnclaveRequestStop` (real time; core
  `EnclaveSuite` has it), `NonCommunicating`, `EnclaveBlockingReaction` (real-time stall checks),
  physical-connection, token, tracing and worker-count tests, and the `failing/` directory. A deliberately wrong expected
  value makes the suite fail, so the checks are live. Bug found: `Code.dedent`
  (`modules/core/src/reactors/Meta.scala`) flattened nested lines of a body that starts on its own line.
  No C test uses inferred widths `[]`; they are still unsupported.

## Scala → LF (`LfExporter.toLf`)

- Input: an assembled program. Classes are keyed by Scala class name (first instance wins);
  the main class comes last. Reaction bodies come from the macro-captured source text.
- Expressions: recorded `lfSource` text first; else the value (`Duration` → LF time). A plain
  identifier becomes a parameter reference (`period`), not `{= period =}`.
- Instance arguments equal to the parameter default are left out.
- Limits: inheritance is flattened (a subclass exports all inherited members, no `extends`);
  one class per Scala class (instances that differ in structure are not separate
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
  Tests: `modules/cli/test/src/reactors/cli/CliSuite.scala`.

## Open questions

- `lfc` compatibility: the Scala target is not upstream; LF tools from lf-lang reject it.
- Federation and mutations parse and format, but the runtime does not execute them.
- The validator does not type-check target code; errors in reaction bodies show up only when
  the generated Scala compiles.

## See Also

- [Property-Based Testing](../skills/property-based-testing.md)
- [Runtime Implementation](runtime-implementation.md)
- [LF Advanced Features](../reactors/lf-advanced-features.md)
- [Precedence Graph](../reactors/precedence-graph.md)
- [Scala 3 Reactor Runtime: Design Options](scala-design-options.md)
