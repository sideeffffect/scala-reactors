# zio-parser and parsers inside zio-blocks (survey notes)

> Source: https://github.com/zio/zio-parser (README, build.sbt, releases); https://github.com/zio/zio-blocks (repository tree, `markdown/.../docs/Parser.scala`)
> Collected: 2026-12-02
> Published: zio-parser v0.1.13 2026-11-19, v0.1.12 2026-11-09, v0.1.11 2024-11-23; zio-blocks `main` as of 2026-12-02

## zio-parser

- README: "Library for constructing parsers and pretty printers based on invertible syntax
  descriptions". "ZIO Parser describes a grammar once, as a `Syntax`, and uses that description
  in both directions: it parses text into values and prints values back to text."
- Published for Scala 2.12, 2.13 and 3; JVM, Scala.js, Scala Native. Artifact
  `"dev.zio" %% "zio-parser"`. Project stage badge: "Development".
- `build.sbt`, project `zioParser`, `libraryDependencies`:
  `"dev.zio" %%% "zio" % zioVersion`, `"dev.zio" %%% "zio-streams" % zioVersion`
  (plus zio-test for tests). So it depends on ZIO core, not on zio-blocks.
- GitHub: 29 stars, not archived, last push 2026-11-28.
- Also in the repo: `calibanParser` (GraphQL parser example/benchmark).

## zio-blocks

- Top-level modules (2026-12-02) include `chunk`, `combinators`, `schema*`, `config*`, `markdown`,
  `smithy`, `sql`, `html`, `http-model`, `openapi`, `async`, `scope`, `streams`, ... No module is
  a general parser-combinator library.
- `combinators` contains `Concat`, `Eithers`, `Tuples`, `Unions`: type-level tuple/either/union
  combinators (used by `async`), not parsing.
- Format-specific hand-written parsers exist: `markdown/.../zio/blocks/docs/Parser.scala`
  ("a small line-based parser, not a full CommonMark implementation"),
  `config-hocon/.../HoconParser.scala`, `smithy/.../SmithyParser.scala`,
  `schema/.../PathParser.scala`, `schema/.../SchemaParser.scala`.
