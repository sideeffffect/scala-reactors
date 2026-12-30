# 0002. One engine, two library families

- Status: accepted
- Decided: 2026-12-02 (one engine, two parsers) and 2026-12-03 (module split), project owner
  (recorded 2026-12-30)

## Decision

One effect-free engine in `core` executes all programs. Each library family has a small driver
for it: Typelevel (cats-effect, fs2) and ZIO (zio-blocks only). Each family also has its own LF
parser. A module depends on one family or on none. Only `crosscheck` (tests) and `bench` use both.

## Context

We want to support both the Typelevel and the ZIO ecosystem. This gives a potentially broader user
base, and integration with other libraries of each ecosystem (project owner, 2026-12-30).

So the runtime supports two effect systems. Both must give the same trace for the same program,
because determinism is the purpose of the project. The Typelevel driver must keep the virtual
time of `TestControl`. zio-blocks has no parser library.

## Alternatives

- **Two full schedulers.** The coordinator would be duplicated. Four races had already been fixed
  in it.
- **One thread-based engine with thin adapters.** It loses the virtual time of `TestControl`.
- **One tool with `--parser` and `--runtime` flags.** It would depend on both families.
- **zio-parser for the ZIO side.** It depends on ZIO core, and the ZIO family uses only zio-blocks.

## Consequences

- Users of either ecosystem can use the project without the libraries of the other one.
- Semantics are written once. A driver only reads the clock, waits and calls the engine.
- Each family is a check of the other: feature 028 compares both with one stored reference.
- Every feature scenario runs twice, so the tests take longer.
- There are two parsers to maintain, and each family has its own set of modules.
- `runtime-zio` is not published while it depends on a zio-blocks snapshot. The Typelevel family
  is not affected.

## Links

- Feature: [028 Cross-Family Conformance](../../features/028-cross-family-conformance/028-cross-family-conformance.md)
- Wiki: [Runtime Implementation](../../wiki/project/runtime-implementation.md),
  [LF Tools](../../wiki/project/lf-tools.md), [ZIO Blocks](../../wiki/scala/zio-blocks.md)
- Code: `modules/core/src/reactors/Engine.scala`
