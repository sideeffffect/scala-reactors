# LF Tools

> Sources: First-hand implementation and tests, 2026-12-03 (`@on_unhandled_fault`: 2026-12-06); Lingua Franca repository test corpus, commit f98cfbe, 2026-12-02; features 030–032 (inheritance, parameters, imports), 2026-12-06; warning kinds and severities, fail on warning and `@allow`, 2026-12-19
> Raw: [LFValidator.java checks](../../raw/lingua-franca/2026-12-06-lfvalidator-java-checks.md) and [part 2](../../raw/lingua-franca/2026-12-06-lfvalidator-java-checks-part-2.md) (upstream validator excerpts); [Parameters, imports, inheritance upstream](../../raw/lingua-franca/2026-12-06-parameters-imports-inheritance-upstream.md); otherwise first-hand experience; corpus files vendored in `modules/lfsyntax/test/resources/corpus/`

## Overview

Decision record: ADR [0002 One engine, two library families](../../docs/adr/0002-one-engine-two-library-families.md).

Tools for working with [Lingua Franca](../reactors/lingua-franca.md) from Scala: a parser and
formatter for the full LF grammar (module `lfsyntax`), and a validator, elaborator, LF→Scala
generator, Scala→LF exporter and diagram export on top of the runtime (module `lf`). The CLIs
`lfs-typelevel` and `lfs-zio` (modules `lfs-common` + one per library family) expose them. LF files with `target Scala` run on the
[Scala runtime](runtime-implementation.md). The parser and formatter accept all 1304 `.lf`
files in the LF test corpus (all targets), with round trip and idempotence.

## Parsers and formatter (`modules/lfsyntax/`, `modules/lfparser-*/`)

- Two parsers behind one trait `LfParser` (`parse(text): Either[ParseError, Model]`; in
  `lfsyntax`, with `LfParser.keywords`). Decision (2026-12-02, owner): two parsers, one per library family.
  `ParseError` has line, column, message and the line text. Tools take a `using LfParser`
  (`LfProgram.load/parse/fromString`); `lfs-typelevel` uses the cats-parse one, `lfs-zio` the
  hand-written one.
  - `lfparser-typelevel`: `reactors.lf.typelevel.Parser`, cats-parse
    ([cats-parse gotchas](../scala/cats-parse-gotchas.md)). The reference.
  - `lfparser-zio`: `reactors.lf.zio.Parser`, hand-written recursive descent without
    dependencies (zio-blocks has no parser library): `Cursor.scala` (scanners, errors,
    choice/commit), `Grammar.scala` (one method per cats-parse rule), ~840 lines. Failure via
    `scala.util.boundary`; each helper that can fail takes its own `(using Fail)`, or it captures
    the label of the enclosing method and a soft failure jumps to the wrong place.
    It is capture-checked: the builder functions of the productions are pure (`->`), so no
    failure label (`boundary.Label`) escapes its production. `lfsyntax` is in safe mode.
  - Equality (since 2026-12-06, feature 020-lf-parser): each family's parser must give the
    **reference results** `features/020-lf-parser/reference-results.tsv`: hash of the text →
    one column per family (`typelevel`, `zio`), each `reject` or `accept:` + hash of AST, every
    `Pos` and exact `Code.raw` text. Each family writes its own column
    (`LF_REFERENCE_UPDATE=1 ./mill features-typelevel.test` and `features-zio.test`) and is
    checked against the **other** column, so cats-parse is never checked against itself (it was
    before 2026-12-06, a review finding). The `LF_CORPUS` scenario has the tag `@lf-corpus`:
    without the corpus `FeatureRunner.tags` skips it with a printed notice; the step fails
    without the corpus. Texts: the vendored
    corpus, the 1304-file LF corpus (1304/1304 agree), 300 formatted `AstGen` models and 500
    edited corpus files, both with fixed seeds 0..n-1 (`Gen.pureApply(params, Seed(i))`), so both
    families see the same texts. A module holds one family only, so a golden table replaces the
    old in-process differential suite (`crosscheck.ParserDifferentialSuite`; a one-off run of
    30,000 random edits found no disagreement on accept/reject or AST). Feature 028 (was `crosscheck.CrossParserSuite`): each parser gives the reference AST and
    generated-Scala digest of every example LF file (`features/028-cross-family-conformance/golden/parsers.tsv`).
    A check never writes a reference: a missing reference fails (`MissingReferenceFails`).
    Regenerate on purpose with `CONFORMANCE_REFERENCE_UPDATE=1 ./mill features-typelevel.test`
    (only the Typelevel family writes), then review the diff.
  - Upstream strictness (2026-12-06): a file needs at least one reactor (`Model:
    (reactors+=Reactor)+`) and `widthof(` is one terminal (`widthof (x)` is an error). Both
    parsers follow it; `AstGen.model` makes at least one reactor. The reference table only
    merges on update (`Reference.add`), so rows of old generated texts stay as harmless stale rows.
  - Intended differences: the hand-written parser returns a parse error where cats-parse throws
    (`NumberFormatException` on a time beyond `Long` or a width beyond `Int`;
    `StackOverflowError` at ~1000–1500 nesting levels); it stops at 256 levels
    (`Cursor.MaxDepth`; scenarios "rule LimitExceeded" state the outcome per family). Error positions: it reports the furthest failing token,
    cats-parse the commit point (98.1% equal on 15,759 failing edited files; otherwise later).
  - To accept exactly the same language, the hand-written parser copies cats-parse commit rules:
    a failure is soft only if no input was consumed. Inputs both reject because of this:
    `reactor R() {}` (a parameter list needs a parameter), `a = Foo()` (`=` commits to `new`),
    `at host` without `;`, a config key `a-:`, `1.5e` (and `5e3` is time `5` with unit `e3`).
    `#` starts a line comment inside `{= =}`, so `{= #x =} =}` has no end.
- Own grammar extension (2026-12-19, for `@allow`, [Fail on Warning](fail-on-warning.md)):
  attributes before `target` and before each `import` (`TargetDecl.attributes`,
  `Import.attributes`, last fields with default `Nil`). The attributes are a soft prefix: if no
  `target`/`import` keyword follows, they belong to the next reactor (cats-parse
  `(attributes.soft.with1 ~ kw("import")).map(_._1)`, hand-written
  `soft(attributes())(kw("import"))`). Adding a field changes `toString`, so the AST hashes of
  `reference-results.tsv` (020) and `golden/parsers.tsv` (028) were regenerated
  (`LF_REFERENCE_UPDATE=1` on both families, `CONFORMANCE_REFERENCE_UPDATE=1` on Typelevel).
- AST (`Ast.scala`): positions are in a **second parameter list** (`Foo(...)(pos)`), so equality
  ignores positions. Target code `{= ... =}` is `Code`, compared by normalized text. Comments are
  kept (`Comment(text, trailing)`) so the formatter does not lose them.
- `Formatter.format(model)`: canonical layout; `format(parse(format(x))) == format(x)`.
- Tests (since 2026-12-06): Gherkin features `features/020-lf-parser` (spec
  `features/020-lf-parser/020-lf-parser.allium`, document `features/020-lf-parser/020-lf-parser.md`) and
  `features/021-lf-formatter`, steps `LfParserSteps` / `LfFormatterSteps` in
  `modules/features/test/src/reactors/features/steps/`; they run on both families
  (`family.parser`). They replace the munit suites `ParserSuite` (42), `FormatterSuite` (17),
  `CorpusSuite`, `ParserPropertySuite`, `ParserFuzzSuite`, `LimitsSuite` and
  `ParserDifferentialSuite`. The LF test corpus (`LF_CORPUS`, else
  `~/Projects/lingua-franca/test`) runs in untagged scenarios that print a notice when it is
  absent — see [Property-Based Testing](../skills/property-based-testing.md). These found two formatter bugs
  (empty parameter list on a long header; `@attr` before an iterated connection), now fixed.

## Validator and elaborator (`modules/lf/src/reactors/tools/`)

- `LfProgram.load(path)` parses a file and its `import`s (`LfProgram.resolve`).
- `Elaborator` evaluates parameters, instantiates classes into dynamic `Reactor` objects
  (`DynReactor`), and assembles them with the runtime's `Assembly`. So levels, causality loops
  and widths come from the **same code** that runs programs. Reaction bodies are not executed.
- `Validator.validate(prog)` follows upstream `LFValidator.java` and uses its messages
  (feature 022 lists every rule). Order: file (target required and known, one main reactor,
  unique and named classes), imports (unused class / unused import warnings, imported cycles),
  instantiation cycles (a reachability graph over all classes and base classes; a cycle skips
  elaboration, which would not end), then per class: main has no ports, parameter defaults,
  names (one scope for all declarations, mode members included; upstream mode messages; Scala
  reserved names from `ScalaGenerator.reservedNames`), instances, times (`checkTime`: unit,
  parameter of type `time`, no string or float), actions, reactions (no trigger = warning,
  upstream kind messages, source already a trigger, unspecified transition warning only when
  reset and history differ), connections (widths with instance arguments; one writer per port
  per mode, via a mode-aware overlap), modes (initial mode count, state not reset on mode entry
  = **error** as upstream, also through contained classes). Then elaboration and assembly of
  every class. Messages: `Diagnostic(severity, message, file, pos, kind)`; severities `Error`,
  `Warning` (with a `reactors.Warning` kind, shown `warning[id]: ...`) and `Info` (2026-12-19,
  [Fail on Warning](fail-on-warning.md)). A warning fails every tool unless `@allow("id")` on its statement allows
  it (`Allows`, `modules/lf/src/reactors/tools/Allows.scala`); `lfs check` exits 1 on one.
- Gotchas found while porting: `startup` is a keyword, not an identifier; the grammar has no
  port among mode members, so "ports in a mode" is a parse error, not a validator check; the
  old examples broke the new rules (`HelloWorld.lf` had an output on the main reactor,
  `Modes.lf` had timer `t` in two modes), fixed by a `Greeter` child and timers `t1`, `t2`.

## LF → Scala (`ScalaGenerator.generate`)

Conventions of the Scala target (see `modules/examples-common/lf/*.lf`; the generated Scala is in
`out/examples-*/generatedSources.dest/` after a build):

- `target Scala`; other targets are **rejected** (owner decision).
- Types and target code are Scala. Parameters become `val` constructor parameters.
  `time` maps to `Duration`; time literals map to `100.ms`, `1.sec`.
- Reaction bodies are **pure lambdas** `(s, v) => (newState, effects)` (functional DSL,
  2026-12-29): `s` is the state record (`s.n`, `s.withN(x)`), `v` the `View` (`v.get(in)`,
  `v(in)`, `v.present(p)`, `v.elapsed`); effects are values (`out := x`, `a.scheduled(x, d)`,
  `w.started()`, `M.reset.effect`, `Effects.stop`, `Effects.when(c)(e)`, `e1 ++ e2`). An unused
  parameter is `_` (`-Wunused:all`). A child port is `c.p` (bank: `b(i).p`; was `c.reactor.p`
  before 2026-12-30). A mutation
  body returns `(newState, Mutation[...])`. A body cannot read its own writes. `@pure` is no
  longer needed (every body is pure) and the generator ignores it. An empty body `{= =}`
  (reaction, deadline or tardy handler) generates the identity `(s, _) => (s,
  reactors.Effects.none)`; an empty mutation body `(s, _) => (s, reactors.Mutation.unit)` (feature
  023 `EmptyBodyIsIdentity`, example `generator/EmptyBody.lf`, 2026-12-29). Before, `{ }` was
  emitted and did not type-check. An empty watchdog handler still generates no handler.
- **Capability-typed output** (2026-12-30, design step 5,
  [functional-capability-layer](functional-capability-layer.md); feature 023
  `GeneratedCodeIsCaptureChecked`, `FootprintIsInferred`, `UndeclaredEffectDoesNotCompile`):
  - Two files per LF file with a main reactor: `X.scala` (classes; `import
    language.experimental.captureChecking`, `import language.experimental.safe`) and
    `X.main.scala` (the `XMain` object, not safe: `LfMain` and `println` are not safe code).
    `ScalaGenerator.generateFiles` returns `Generated(source, main)`; `lfs` writes both (026).
  - Reaction: `reactors.Reaction[S].on(..).uses(..).effects(..)` (LF order, groups of 4), then
    `.named`, `.inMode`, `.state[F]`, deadline (`.deadlineWithCode(d, lfText) { h }` /
    `.deadlineHint(d)` / `.deadlineFault(d)`), `.tardyWithCode(lfText) { h }`, for a mutation
    `.connects(c.p, ..)` (ports of static children it rewires: capture set only, 012), then
    `.withCode(lfText) { body }` / `.mutationWithCode(lfText) { body }` / `.declared` (no body).
    `withCode` takes the LF text as a string: the inline builder would capture the generated text.
  - Footprint (E4): `.state[[S] =>> reactors.Rec { val x: T; def withX(v: T): S }]` when every use of
    the state parameter is `s.x`, `s.withX(..)` of a state variable, or the unchanged state in the
    result (`ScalaGenerator.footprint`, syntactic, over-approximates). Otherwise no `.state`.
    95 of the 122 example programs (204 reactions) get one.
  - A bank port `b.p` in a signature is `.on(b)(_.p)`, `.uses(b)(_.p)` or `.effects(b)(_.p)`
    (`declared`); `Mutation.delete(c)` of a static child adds `.deletes(c)`; a reactor class in a
    state type is `C^{}` (`handles`).
  - Element fields have types (`Output[T]`, `reactors.Timer`, `reactors.Action[T]`,
    `reactors.Mode[S]`, `reactors.Watchdog`, `reactors.Supervisor`, `reactors.Federate[C]`,
    `reactors.Bank[C]`). Mixed `Vector`s get an explicit element type (else "Capability any
    outlives its scope"). A single child is two fields: `val c: C = C(..)` and
    `val c_child: reactors.Child.One[C] = reactors.Child.named("c", c, ..)`, so `c.p` is a tracked
    path (`c.reactor.p` is not, see the compiler-issues register).
  - LF methods and preambles go to the companion `object X`; subclasses import the base helpers in
    `trait Body`. A method is a function of its arguments.
  - Multi connections: `reactors.Connection.of(l..)(r..)`. Bank and federate selectors
    `b.ports(_.p)`, `f.out(_.o)` are extensions with a dependent selector `(r: R^) -> PortSet[T]^{r}`.
- Generated code: per LF class `X`, `object X { type Shape[S] = Rec { val n: Int; def withN(v:
  Int): S }; trait Body { type S <: X.Shape[S] ... } }`; elements are `val`s built with
  `reactors.Input.named`, `reactors.Timer.named`, ... and listed in overridden members
  (`override def reactions = super.reactions ++ Vector(...)`); `initial` is
  `reactors.Rec.of[S](n = (0: Int), ...)` over the whole inheritance chain. Reactions are the
  typed builder (see "Capability-typed output" below). Export metadata (LF expressions of parameters,
  widths, delays, state declarations) is `lfSources` maps and `lfExtras`
  (`LfExtra.Param/State/Source/Method/Preamble`), so the exporter can reproduce the LF.
- `LfExporter.body` keeps the code text as written: a lambda head may follow `{=` on the first
  line, so moving the text to a new line (the old trick) breaks `Code.normalize` equality.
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
- `watchdog w(t) -> a {= h =}` → `val w: reactors.Watchdog = reactors.Watchdog.named("w",
  t).handler[S].effects(a).withCode(lfText) { h }` when `h` or `a` is there; emitted after actions
  and listed in `override def watchdogs`. Reaction bodies return the effects `w.started()` and
  `w.stopped`.
- `@enclave c = new R()` → `val c = reactors.Child.named("c", R(), enclave = true)`; on a bank
  `reactors.Bank.named("c", n, enclave = true)(_ => R())`. The elaborator and the
  exporter (`Attribute("enclave")` for a child with `enclave = true`) handle it too.
- Own extensions for supervision (2026-12-06, `SupervisionLf`): `@supervise(...)` on a
  `logical action sup: Vector<Fault>` → `val sup_supervisor = reactors.Supervisor.named("sup",
  children, reactors.Strategy(...))` and `val sup = sup_supervisor.faults`, listed in
  `override def supervisors`; `@deadline_fault` on a reaction → `.deadlineFault(d)`; `@maxwait(d)`
  with `@enclave` → `reactors.Child.named(..., enclave = true, maxwait = Some(Duration.nanos(..)))`. Elaborator, validator and exporter handle all three. Multi-line
  code is exported with a leading newline (`LfExporter.body`), or `Code.normalize` flattens it.
  See [Deterministic Supervision](deterministic-supervision.md).
- `@wcet(5 ms)` / `@wcet(param)` on a reaction (2026-12-29, feature 023): execution time as a
  platform cost (pure bodies cannot sleep). `.withLfSource("wcet", src)` on the reaction and
  `cost(main)` in the main object; the generated `main` runs with `BodyTime.Virtual(cost(p))`.
  The elaborator and the exporter ignore it (open: export `@wcet` from `lfSources`). See
  [Migration Guide](functional-dsl-migration.md), "`sleep` replacement".
- An LF parameter must not be named like a `Reactor` member (`name`, `parent`, ...): error.
- `Options.packageOf` maps an LF file to its Scala package; imports then refer to that package.
  The conformance suite uses one package per LF file, so test files can reuse class names.
- A `<Main>Main` object holds `config` (from target properties: `fast`, `timeout`, `keepalive`,
  `workers`) and `program()`. A physical action (also imported, also in a mode) and no
  `keepalive` property give `keepalive = true` and a notice (an info since 2026-12-19; lfc: a warning)
  (`ScalaGenerator.generateWithWarnings`; feature 023). `lfs gen-scala` prints infos on standard error;
  a warning (its own or the validator's) that no `@allow` allows fails it (exit 1, since
  2026-12-19, [Fail on Warning](fail-on-warning.md)).
- `Options.runtime` is the package of the `LfMain` that the generated `main` calls
  (`reactors.typelevel` or `reactors.zio`; set by the `lfs-*` tool).
- Decision (2026-12-03, owner): generated Scala is not committed (no golden files). Each
  `examples-*` module generates the LF programs of `modules/examples-common/lf/` at build time:
  its `generatedSources` task runs its `lfs-*` tool (`runner().run(...)`) with
  `gen-scala --tree <dir> --package examples --out <Task.dest>`. `--tree` gives one package per
  file: `Pipeline.lf` -> `examples.pipeline`, `conformance/lib/Count.lf` ->
  `examples.conformance.lib.count`. Code that calls `reactors.zio.LfMain` needs `-experimental`
  (zio-blocks-next), so `examples-zio` has it.
- **Conformance suite** (feature 027, `features/027-examples/`; was `ExamplesContract`, deleted
  2026-12-06; run by `features-typelevel` and `features-zio` on their runtime): LF tests of the C
  target ported to `target Scala` in `modules/examples-common/lf/conformance/` (multiports and banks,
  inheritance, generics, watchdogs, enclaves). Each program checks itself (`throw
  IllegalStateException`; `AssertionError` until 2026-12-30, which safe mode rejects); the suite
  runs every program (generated at build time) in fast mode, on each runtime. Status 2026-12-02: 86 programs pass: 68 from multiports, banks,
  inheritance and generics (all 57 C `multiport/` tests except `BankInitialization`, which tests
  the C helper `initialize_from_file`), 5 watchdog ports and 13 enclave ports (`Enclave*.lf`,
  `lib/SimpleEnclave.lf`). Not ported from C `enclave/`: `EnclaveRequestStop` (real time; scenario
  "rule StopAllEnclaves" in `features/015-enclaves` has it), `NonCommunicating`, `EnclaveBlockingReaction` (real-time stall checks),
  physical-connection, token, tracing and worker-count tests, and the `failing/` directory. A deliberately wrong expected
  value makes the suite fail, so the checks are live. Bug found: `Code.dedent`
  (`modules/core/src/reactors/Meta.scala`) flattened nested lines of a body that starts on its own line.
  No C test uses inferred widths `[]`; they are still unsupported.

### Federations (2026-12-06)

- `federated reactor X at host { ... }` → `class X extends Federation(Coordination.Y, Host(..)),
  X.Body` and `trait Body extends Federation` (its members are `reactors.Federate.named(...)`
  values and `reactors.Federation.link(...)` connections).
  `Y` from the target property `coordination` (default centralized, as LF, since 2026-12-07;
  decentralized before).
- `@maxwait(d) a = new A() at user@addr:port;` → `reactors.Federate.named("a", A(),
  Host("addr", port), Some(d))`; `@maxwait(forever)` or none → `None`. The user part of a host is ignored; IPv6 in
  brackets. LF grammar: `at host` needs `;` (`('at' host ';') | ';'?`), both parsers follow it.
- `@absent_after(d) a.out -> b.in after t` → `reactors.Federation.link(a.out(_.out), b.in(_.in),
  Some(t), absentAfter = d)`; `a.out ~> b.in after t` → `reactors.Federation.linkPhysical(...,
  Some(t))` (the receiver tags
  the value with its physical time + t). `@absent_after` on `~>` is an error (no effect). Values
  need a given `Codec` (compile error otherwise): it is upstream `serializer "native"` (and
  `custom`); `proto`/`ros2` are errors.
- `reaction(..) {= b =} tardy {= h =}` → `.tardyWithCode(lfText) { h }` before
  the body (and after a deadline); `h` is a pure lambda `(s, v) => ...` like every body (D3).
  `STP(v) {= h =}` and `STAA(v) {= h =}` (upstream backward compatibility): `h` → the tardy handler;
  `v` is the `absentAfter` of a link into a port the reaction reads, when the link has no
  `@absent_after` (or `@absent_after(0)`) and coordination is decentralized: the max over the
  reactions of the federate and of the children the port feeds (upstream
  `FedASTUtils.findMaxSTAA`).
- Generated programs that run in the feature scenarios: `modules/examples-common/lf/generator/`
  (`PhysicalLinkAfter.lf`, `StpFallback.lf`), built like the examples. `Examples.example` takes a
  path such as `generator/StpFallback`.
- Errors: a bank of federates, multiports or banks on a link, reactions/ports/state in a federated
  reactor.
- Generated `main`: `LfMain.runFederation`: no flag = all in one process (in memory);
  `--rti` or `--federate <i|name>` = one node over TCP at the `at` addresses (start delay 1 s).
- Export: a `Federation` exports as `federated reactor` with `at`, `@maxwait`, `@absent_after`,
  `tardy` and `coordination: centralized`; it generates back.
- `@on_unhandled_fault("fail_federate" | "stop_federation")` on a federate (own extension,
  2026-12-06; no upstream equivalent): the per-federate `OnUnhandledFault` of feature 019.
  `Elaborator.onUnhandledFaultOf(i, federate)` parses it (shared by validator, elaborator and
  generator); outside a federated reactor it is an error, an unknown value or a non-string is
  "unknown policy". The generator adds `onUnhandledFault = OnUnhandledFault.FailFederate` to
  `reactors.Federate.named`; the exporter writes the attribute only for `FailFederate` (the default is
  left out, as default arguments are). Before, the exporter dropped the policy silently. Name
  and value style follow `@supervise` (snake case: `scope = "one_for_all"`).
- PR #4 alignment (done after the merge): `Elaborator.maxwaitOf(i, federate)` reads `@maxwait`
  as the federate form inside a federated reactor and as the enclave form elsewhere (a federate
  elaborates as a plain child). Same time syntax (`10 ms`, `0`).
- Examples: `modules/examples-common/lf/FederatedPipeline.lf` and
  `ResilientFederation.lf` (federated + `mutation` + `@supervise` + `@maxwait` + watchdog +
  modes; see [Feature Interplay](feature-interplay.md)), run by both `examples-*` suites and
  across runtimes in the `@cross` scenarios of feature 028.

## Scala → LF (`LfExporter.toLf`)

- Input: an assembled program. Classes are keyed by Scala class name (first instance wins);
  the main class comes last. Reaction bodies come from the macro-captured source text.
- Expressions: recorded `lfSource` text first; else the value (`Duration` → LF time). A plain
  identifier becomes a parameter reference (`period`), not `{= period =}`.
- Instance arguments equal to the parameter default are left out.
- Limits: inheritance is flattened (a subclass exports all inherited members, no `extends`);
  one class per Scala class (instances that differ in structure are not separate
  classes); a reference to one bank member is an error.
- `coordination` is always written for a federation (`centralized` too). Until 2026-12-07 this
  generator defaulted to decentralized and upstream LF to centralized, so an omitted key changed
  the meaning for `lfc` (bug found 2026-12-06 by the federated round trip). Since 2026-12-07
  both default to centralized (owner decision); the key stays explicit.
- Feature 027 (was `ExamplesContract`) checks the round trip LF → Scala → LF on the named and the federated
  examples after normalization (times in ns, member order ignored except reactions, default
  arguments dropped, comments ignored). "formatter round trip" checks `Formatter.format` →
  parse gives the same classes and target for the same files.

## Diagrams and CLI

- `Diagram.dot(asm)` (Graphviz) and `Diagram.mermaid(asm)`: reactors as clusters, ports,
  reactions with levels; `--precedence` adds precedence edges.
- `lfs-*` commands: `parse`, `fmt [--check|--write]`, `check`, `levels`, `diagram [--mermaid]
  [--precedence]`, `gen-scala [--package p] [--out dir]`, `gen-lf <class>` (a no-arg `Reactor`
  class or a generated `...Main` object on the classpath). Usage in `README.md`.
- Decision (2026-12-03, owner): modules are separated by library family (Typelevel vs ZIO); no
  module depends on both, except the test module `crosscheck`. So there is no `--parser` or
  `--runtime` flag: `reactors.cli.Lfs(name, parser, runtime)` in `modules/lfs-common/src/reactors/cli/Lfs.scala`
  holds the commands, and `lfs-typelevel` / `lfs-zio` each have a `Main` with their parser and
  runtime package (the generated `main` calls `<runtime>.LfMain`; `ScalaGenerator.Options.runtime`).
- `gen-scala` does not run the validator: a file with an unknown trigger generates Scala that
  does not compile (run `check` first). Bugs fixed 2026-12-06 while specifying feature 026:
  `parse`/`fmt` threw `NoSuchFileException` on a missing file and `gen-scala --tree` on a missing
  directory (now code 1, `file not found` / `directory not found`); `fmt --check` printed an
  empty line on stderr even on success; `gen-lf` of a generated `Reactor` class took its
  companion object for a `...Main` object (now: only an object with `program()`); `gen-lf` of a
  non-`Reactor` class threw `ClassCastException` (now code 1).
- Tests: the `lfs` commands are feature 026 (`features/026-lfs-cli/`, was `CliContract`). The validator, elaborator, generator, exporter and diagram tests are Gherkin
  features since 2026-12-06 (see [Allium Features](allium-features.md)):
  `features/022-lf-validator` … `features/025-lf-diagrams`, steps
  `modules/features/test/src/reactors/features/steps/Lf*Steps.scala` (shared state in
  `LfToolsWorld`); the old `ToolsSuite` and `DifferentialPropertySuite` are ported and deleted.
  The three differential properties are scenarios (`LoopVerdictAgreesWithDsl`,
  `ElaborationAgreesWithDsl`, `ExportKeepsLevels`, 300 cases per family).
  `LoopVerdictAgreesWithDsl` used `Assembly` on both sides; it now also compares with
  `RandomNetworks.expectedLevels` (a precedence-graph cycle, no `Assembly`).
  `LevelsFollowDataPath` (022) and `EveryInstanceIsDrawn` (025) are properties over random
  networks. Gotcha: `ReactionInfo.readPorts` also holds the reaction's own effect ports, so a
  data dependency is "reads q and does not write q".
  Feature 028 checks that each tool accepts and rejects like the reference.
  Round trips compare whole models in normal form (`examples.Canon`): 024 `ExportRoundTrips`
  reads every exported fixture back and compares it with the exporter's own model (then
  validates and generates); 027 `ExampleExportRoundTrip` compares the exported example with
  exactly the classes its source uses, the target and the preambles. A re-export through the
  elaborator is not possible: a `DynReactor` is never a `Federation`, and the elaborator keeps no
  deadline or tardy handlers.
- Upstream reference for the validator: `LFValidator.java` and `FedValidator.java` at f98cfbe
  ([raw](../../raw/lingua-franca/2026-12-06-lfvalidator-java-checks.md)). Differences: a watchdog
  handler may only schedule actions (upstream grammar: outputs and modes too); upstream rejects
  enclaves in federated C programs, this validator does not; upstream allows banks of federates
  and top-level reactions that touch one federate (`FedValidator`), the Scala generator rejects
  both.
- Gotcha: `LfProgram.fromString` names the file `<input>.lf`, so an unnamed main reactor becomes
  class `<input>` in generated Scala (not valid Scala). Name the main reactor in tests.

## Inheritance, parameters, imports (features 030–032, 2026-12-06)

Upstream sources: `LFValidator` (`checkReactor`, `checkParameter`, `checkImport`), `ASTUtils.superClasses`,
`CMainFunctionGenerator`, reactor-c `process_user_args`
([raw](../../raw/lingua-franca/2026-12-06-parameters-imports-inheritance-upstream.md)).

- **Inheritance.** `reactor D extends B, C` generates `trait D.Body extends B.Body, C.Body`.
  Scala's trait linearisation gives the chain D, B, C, A (base reactions first), the same order as
  upstream `superClasses`; a diamond base is initialised once. A redeclared parameter overrides
  the base's (deviation: the upstream validator accepts it and the C generator emits two struct
  fields of one name). Errors: cyclic and unknown bases; a member of a base declared again is
  `Cannot extend A due to the following conflicts: x.` (upstream message; this project checks all
  members, upstream only ports, actions and timers).
  Programs: `lf/inheritance/`.
- **Command-line parameters.** A main reactor with parameters of a settable type (time, Int,
  Long, Double, Float, Boolean, String) gets `params`, `program(o: LfOptions.Overrides)` and a
  `main` that reads `--name value [unit]` before the runtime flags (`LfOptions.takeParams`, both
  `LfMain.run` overloads). A parameter that sets a width (also through children, like upstream
  `findWidthParams`) is rejected on the command line, as upstream. Without settable parameters
  the generated `Main` is unchanged. Validator (upstream messages): every parameter needs a
  default, also when all instantiations give an argument (decision 2026-12-06: follow upstream,
  lingua-franca#623 keeps the rule; a generic parameter takes `= {= ??? =}`); `= otherParam`
  defaults and reserved main names (`fast`, `timeout`, `keepalive`, `workers`, `id`, `rti`, `help`,
  `trace`, `federate`) are errors. Programs: `lf/parameters/`.
- **Imports.** Paths resolve against the importing file. `LfProgram.load` reports `file not
  found` and `no reactor class X in p` at the import. `importedClasses` has a cycle guard (files
  may import each other); a class defined in a file wins over one it re-exports. The validator
  rejects an imported name that is a local class or another import, and warns on `<pkg>`
  imports. In `--tree` mode the generator imports the top-level names of imported files'
  preambles that the file uses (`ScalaGenerator.preambleNames`; a wildcard would be an unused
  import under `-Werror`). Package segments that are Scala keywords are quoted
  (`Lfs.segment`: `lf/imports/Import.lf` → ``examples.imports.`import` ``). Programs:
  `lf/imports/`.

## Open questions

- `lfc` compatibility: the Scala target is not upstream; LF tools from lf-lang reject it.
- Mutations work since
  2026-12-06. Since 2026-12-29 `mutation(...) {= (s, v) => ... =}` generates
  `Body.Mutate[S]`, whose body returns `(S, Mutation[?])`. The exporter writes `mutation` back, the elaborator gives the validator a
  mutation (so L7 loops are found), and the "TypeScript only" warning is gone for `target Scala`
  ([Mutations in the Scala Runtime](../reactors/mutations.md)).
- Federations run since 2026-12-06: see [Federation Implementation](federation-implementation.md).
- The validator does not type-check target code; errors in reaction bodies show up only when
  the generated Scala compiles.

## See Also

- [Property-Based Testing](../skills/property-based-testing.md)
- [Runtime Implementation](runtime-implementation.md)
- [Allium Features](allium-features.md): Gherkin scenarios for the LF tools features (020–026)
- [Deterministic Supervision](deterministic-supervision.md)
- [LF Advanced Features](../reactors/lf-advanced-features.md)
- [Precedence Graph](../reactors/precedence-graph.md)
- [Scala 3 Reactor Runtime: Design Options](scala-design-options.md)
