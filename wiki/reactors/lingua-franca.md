# Lingua Franca

> Sources: Lingua Franca handbook (lf-lang.org/docs), snapshot 2026-11-13; lf-lang/lingua-franca compiler, commit f98cfbe, 2026-11-25 (release 0.13.0 of 2026-08-16 is the latest stable); lf-lang GitHub organization listing, 2026-12-02
> Raw: [LF introduction](../../raw/lingua-franca/lf-handbook-introduction.md); [A first reactor](../../raw/lingua-franca/lf-handbook-a-first-reactor.md); [LF grammar](../../raw/lingua-franca/lf-grammar-xtext.md); [Target declaration](../../raw/lingua-franca/lf-handbook-target-declaration.md); [C target details](../../raw/lingua-franca/lf-handbook-target-language-details.md); [Reaction declarations](../../raw/lingua-franca/lf-handbook-reaction-declarations.md); [Polyglot](../../raw/lingua-franca/lf-handbook-polyglot.md); [Composing reactors](../../raw/lingua-franca/lf-handbook-composing-reactors.md); [Glossary](../../raw/lingua-franca/lf-handbook-glossary.md); [Preambles](../../raw/lingua-franca/lf-handbook-preambles.md)

## Overview

Lingua Franca (LF) is a polyglot **coordination language** for the [Reactor Model](reactor-model.md).
LF describes reactors, their interfaces and their composition. Reaction bodies are written in a
**target language** between `{=` and `=}`. The compiler `lfc` checks the structure (scoping,
causality loops, widths) and generates a program in the target language plus a runtime library.
LF itself is not a complete programming language. It is developed at UC Berkeley (Edward A. Lee,
Marten Lohstroh), TU Dresden (reactor-cpp, reactor-rs) and NTNU (reactor-uc), among others.
Targets in the compiler today: C, CCpp, Cpp, Python, TypeScript, Rust, uC, and the meta-target
Polyglot. There is no JVM target (no Java, Kotlin or Scala). The compiler itself is written in
Java and Kotlin on Xtext.

## A minimal program

```lf
target C { timeout: 1 sec, fast: true }

import Count from "Count.lf"

reactor Scale(factor: int = 2) {
  input x: int
  output y: int
  reaction(x) -> y {= lf_set(y, x->value * self->factor); =}
}

main reactor RegressionTest {
  c = new Count()
  s = new Scale(factor = 4)
  c.y -> s.x
}
```

- One `target` line per file, with optional key–value properties.
- `import A, B as C from "File.lf"` or `from <package/file>` (Lingo packages).
- One `main reactor` (or `federated reactor`) is the entry point. It may have parameters; in C
  they become command-line options (`--factor 3`).
- Statements end without semicolons (optional). Comments: `//`, `#`, `/* */`.

## Grammar summary

Top-level: `target`, `import`*, `preamble`*, `reactor`+ (rule `Model` in the grammar).
Reactor body members (rule `Reactor`): preamble, state, method, input, output, timer, action,
watchdog, instantiation, connection, reaction, mode.

| Construct | Syntax |
|---|---|
| Reactor | `[@attr] [main\|federated] [realtime] reactor Name<T>(p: T = v) [at host] [extends A, B] { ... }` |
| State | `[reset] state s: T = v` (also `s: T(v)`, `s: T {a, b}` initializers) |
| Ports | `[mutable] input[width] x: T`, `output[width] y: T` |
| Timer | `timer t(offset, period)` |
| Action | `[logical\|physical] action a(min_delay, min_spacing, "policy"): T` |
| Reaction | `reaction name(trig, ...) src, ... -> eff, ... {= ... =} [tardy {= =}] [deadline(d) {= =}]` |
| Mutation | `mutation(...) -> ... {= ... =}` (TypeScript only) |
| Watchdog | `watchdog w(timeout) -> effects {= ... =}` |
| Instance | `[@attr] name = new[width] Class<T>(p = v)` |
| Connection | `a.y, b.y -> c.x after 10 ms`, `(a.y)+ -> b.x`, `a.y ~> b.x`, `x -> interleaved(c.x)` |
| Mode | `[initial] mode M { ... }`; effects `reset(M)`, `history(M)` |
| Method | `[const] method m(x: T): R {= ... =}` |
| Preamble | `[public\|private] preamble {= ... =}` |
| Attribute | `@name(args)` before reactors, instances, ports, actions, reactions, connections |
| Types | `time`, identifier with type args and `*`, `T[]`, or `{= target type =}` |
| Time values | `10 ms`, `0`, `forever`, `never` |

Target code is opaque to LF. LF only checks the reaction signature. This is the polyglot trick:
one coordination layer, many host languages.

## Targets and their status (2026-11)

| Target | Runtime | Status and notes |
|---|---|---|
| `C` | reactor-c | Most complete. Threaded (default) or `single-threaded`. Schedulers NP, GEDF_NP, adaptive. Federated (centralized and decentralized), modes, watchdogs, enclaves, `lf_async`/`lf_await`, tracing. Runs on Linux, macOS, Windows, Zephyr, RP2040, nRF52, Arduino, FlexPRET, Patmos. |
| `CCpp` | reactor-c | C target compiled with a C++ compiler. Same C API; C++ code allowed in bodies. |
| `Cpp` | reactor-cpp | C++17 library. Workers, `export-dependency-graph`, runtime validation. No `policy` argument. No modes in docs. |
| `Python` | reactor-c + CPython | Bodies in Python; runtime in C. Federated, modes, `lf_async`/`lf_await`. |
| `TypeScript` | reactor-ts | Node.js. Federated with centralized coordination only. Only target with runtime mutations. No `interleaved`, no `policy`. |
| `Rust` | reactor-rs | Generated Cargo project. Typed context API (`ctx.get`, `ctx.set`). No `interleaved`, no `policy`, no modes. |
| `uC` | reactor-uc | "micro-LF" for small embedded systems. Separate tools `ulfg` (generator) and `ulfc` (native compile). Configured with annotations, not target properties. `.ulf` file extension. Static memory (`@max_pending_events`). micro-LF v0.1.0 released 2026-07-04 (unverified: not in any `raw/` source). |
| `Polyglot` | RTI + C/Python | Preliminary meta-target for federations that mix C and Python federates (`@language(C)`, `@language(Python)` on top-level reactors). |

Runtimes are compared in [Reactor Runtimes](../scheduling/reactor-runtimes.md). Distributed support
is in [Federated Execution](../scheduling/federated-execution.md).

History note: no JVM target exists in the compiler, the docs or the lf-lang GitHub organization
(checked 2026-12-02). For JVM reactor-like libraries see
[JVM Reactor Landscape](../scala/jvm-reactor-landscape.md). Prokopec's "Reactors.IO" is a different,
unrelated model with the same name: see [Reactors.IO (Prokopec)](../concurrency/reactors-io-prokopec.md).

## Important target properties (C target)

| Property | Meaning |
|---|---|
| `timeout: 5 s` | Final tag (start + 5 s, 0). |
| `fast: true` | Do not wait for physical time. |
| `keepalive: true` | Do not stop when the event queue is empty (needed with physical actions). |
| `workers: n` | Number of worker threads. Default: number of cores. |
| `single-threaded: true` | One thread; no pthreads; for bare metal. |
| `scheduler: GEDF_NP` | Choice of C scheduler (NP default). |
| `coordination: decentralized` | Federated coordination mode (default `centralized`). |
| `logging: debug` | Runtime log level. |
| `tracing: true` | Record a trace for later analysis. |
| `files`, `cmake-include`, `cmake-args`, `protobufs`, `docker`, `build-type` | Build integration. |

Most also exist as command-line flags of the generated binary: `-f/--fast`, `-o/--timeout 2 sec`,
`-k/--keepalive`, `-w/--workers n`, `-i/--id` (federation id). Some exist as attributes on the main
reactor: `@fast`, `@timeout`, `@keepalive`, `@logging`.

## Tooling

- `lfc src/Foo.lf`: generates `src-gen/` and builds `bin/Foo`. Needs Java 17.
  `lfd` renders diagrams. `lff` formats LF code. Install: `curl -Ls https://install.lf-lang.org | bash -s cli`
  (add `nightly` for the pre-release).
- **VS Code extension** `lf-lang.vscode-lingua-franca` (also works in Cursor): syntax, validation,
  automatic interactive diagrams (KLighD), package explorer. The Eclipse-based IDE "Epoch" is
  archived.
- **Lingo**: package manager and build tool (`Lingo.toml`). Packages have `src/` and `src/lib/`.
- Project layout: `src/` (LF sources), `src-gen/`, `bin/`, `include/` (generated headers for
  reaction declarations), `fed-gen/` (federations), `lf-packages/`, `build/` (Lingo).
- Reaction declarations: a reaction without a body; in C its implementation is a C function in a
  separate file that includes the generated header `include/<File>/<Reactor>.h`. This lets normal C
  tooling work on reaction code.
- Diagrams: reactions are chevrons, timers clocks, `startup` a circle, `shutdown` a diamond, logical
  actions a triangle with L, physical actions with P, deadlines a small clock, causality loops in red.
- Examples: `lf-lang/playground-lingua-franca` (examples per target: C, CCpp, Cpp, Python, Rust,
  TypeScript), `lf-lang/lingua-franca/test/<Target>/src` (regression tests, very good for exact
  semantics), `lf-lang/benchmarks-lingua-franca` (Savina ports), `lf-lang/lf-demos`.
- Formal model: `lf-lang/reactor-model` (Lean). See [Reactor Papers](../determinism/reactor-papers.md).

## Notes for a Scala 3 embedded DSL

Design observations, not LF facts.

- LF is an external DSL with a code generator because C has no type system for reactors and no
  closures. In Scala 3 an embedded DSL is possible: reactors as classes, ports as typed fields,
  reactions as values that list trigger, source and effect handles, and the body as a function of
  a capability context. The compile-time checks of `lfc` (scoping, widths) become Scala type
  checks; causality-loop detection becomes an assembly-time check.
- The LF syntax table above is a checklist of features to cover. A minimum viable subset:
  reactors, ports, reactions with triggers/sources/effects, state, parameters, timers, logical and
  physical actions, `after`, startup/shutdown, timeout, fast mode, deadlines without handlers.
- Generic reactors, banks and multiports come almost free in Scala. Modes, federation and
  `lf_async` are later work.
- The LF regression tests (`test/C/src/*.lf`) are a ready conformance suite. Porting a selection
  of them to the Scala DSL would show semantic equivalence. See
  [Scala Design Options](../project/scala-design-options.md).

## See Also

- [LF Tools](../project/lf-tools.md): this project's LF parser, formatter, validator and Scala target
- [Reactor Model](reactor-model.md)
- [Actions and Timers](actions-and-timers.md)
- [Precedence Graph](precedence-graph.md)
- [LF Advanced Features](lf-advanced-features.md)
- [Reactor Runtimes](../scheduling/reactor-runtimes.md)
- [Federated Execution](../scheduling/federated-execution.md)
- [JVM Reactor Landscape](../scala/jvm-reactor-landscape.md)
- [Scala Design Options](../project/scala-design-options.md)
