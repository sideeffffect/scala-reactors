# Fail on Warning, Allow per Site

> Sources: Project owner, 2026-12-19 (principle and answers below); first-hand inventory of warning sites, 2026-12-19
> Raw: none (owner decision)

## Overview

Decision (project owner, 2026-12-19): **a warning fails by default. Ignoring a warning is
opt-in, per warning.** It applies to the runtime and to every LF tool. Before this, a warning was
printed and ignored everywhere, as in upstream lfc. The trigger: a connection width mismatch only
warned, and its extra channels stayed silently unconnected
([Literature Examples](literature-examples.md)).

## Owner answers

| Question | Answer |
|----------|--------|
| Which tools fail? | All: `Assembly.of` (program start), `lfs check`, `lfs gen-scala`, `lfs gen-lf`, the examples build (gen-scala at build time) |
| Granularity of the opt-in | Per site, like Scala's `@nowarn`. Other sites of the same kind still fail. An allow that suppresses nothing is an error |
| LF syntax | Attribute on the statement: `@allow("width-mismatch") p.out -> t.in`. A deviation: upstream lfc has no `@allow` |
| Warning identity | Stable kebab-case names; messages show them: `warning[width-mismatch]: ...` |
| Warnings on `import` / `target` | Grammar extended: attributes on `import` and on the `target` declaration (both parsers, formatter) |
| "Setting keepalive to true because of the physical action X." | New severity **info**: printed, never fails, needs no allow (upstream means it as information) |
| "cannot evaluate `c` as a time; using 0" | **Error**: guessing 0 changes the timing; no allow can hide it |

## Design

- One kind enum, shared by core and LF tools: `reactors.Warning` (core), each case with a stable
  `id` (kebab case). Assembly reports warnings with a kind; LF `Diagnostic` carries
  `kind: Option[Warning]` and `Severity.Info | Warning | Error`.
- DSL per site: `connect(a, b, after = ..., allow = Set(Warning.WidthMismatch))` (and any other
  declaration that can warn). `Assembly.of` throws `AssemblyError` when a warning is not allowed,
  or when an allow suppresses nothing. A non-throwing report stays for tools and tests that test a
  warning itself.
- LF per site: `@allow("id", ...)` on the statement that causes the warning: connection,
  instantiation, reaction, declaration, reactor, `import`, `target`. Unknown id: error. Unused
  allow: error. The Scala generator emits `allow = ...` for `@allow` on connections; the exporter
  writes `@allow` back, so round trips keep it.
- `lfs`: exit code 1 when a warning is not allowed; info lines never change the exit code.
- The same width mismatch must be reported once (the validator's own width check and assembly's
  gave two lines for one connection).

## Inventory of warning sites (2026-12-19)

- `Assembly` (core): width mismatch, iterated width not a multiple.
- `Validator`: package import unsupported; unused reactor class; unused import; reaction without
  trigger; `reset` outside a modal context; mutations target; width mismatch, width not divisible.
- `Elaborator`: unevaluated time (becomes an error); `interleaved` on a non-bank port.
- `ScalaGenerator`: package import classes; `at host` ignored (two sites); type arguments on a
  non-generic class; `@enclave` on a federate; serializers ignored; tardy clause without body;
  target property ignored; implicit keepalive (becomes info).
- `LfProgram`: package import unsupported. `LfExporter`: its own warning list.

## See Also

- [Literature Examples](literature-examples.md)
- [LF Tools](lf-tools.md)
- [Allium Features](allium-features.md)
- [Scala Implementation Gotchas](../scala/implementation-gotchas.md): Scala's own unused `@nowarn` is an error, the model for unused allows
