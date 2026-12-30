# LF Parser

A parser reads Lingua Franca (LF) source text. It gives an abstract syntax tree (AST), or the
first parse error with its line and column. The project has two parsers, one per library
family. Both accept the same language and give the same AST, positions and code text included.

| Artefact | Path |
|---|---|
| Spec | [`features/020-lf-parser/020-lf-parser.allium`](020-lf-parser.allium) |
| Scenarios | [`features/020-lf-parser/lf-parser.feature`](lf-parser.feature) |
| Reference results | [`features/020-lf-parser/reference-results.tsv`](reference-results.tsv) |
| Code | `modules/lfsyntax/src/reactors/lf/LfParser.scala` (`LfParser`, `ParseError`), `Ast.scala` (`Model`, `Code`, `Pos`); `modules/lfparser-typelevel/src/reactors/lf/typelevel/Parser.scala` (`Parser`, cats-parse); `modules/lfparser-zio/src/reactors/lf/zio/Parser.scala`, `Grammar.scala`, `Cursor.scala` (`Cursor.MaxDepth`) |
| Steps | `modules/features/test/src/reactors/features/steps/LfParserSteps.scala` |
| Wiki | [LF Tools](../../wiki/project/lf-tools.md), [cats-parse Gotchas](../../wiki/scala/cats-parse-gotchas.md), [Lingua Franca](../../wiki/reactors/lingua-franca.md) |

## Two parsers, one language

```mermaid
flowchart LR
  text["LF text"] --> tl["lfparser-typelevel<br/>cats-parse (the reference)"]
  text --> zio["lfparser-zio<br/>hand-written recursive descent"]
  tl --> r{"Either"}
  zio --> r
  r -->|Right| ast["Model (AST)<br/>positions in a 2nd parameter list"]
  r -->|Left| err["ParseError<br/>line, column, message, line text"]
```

Both parsers implement `LfParser.parse(text): Either[ParseError, Model]` and follow the upstream
grammar `LinguaFranca.xtext`. The steps reach the parser of the family through
`family.parser`, so each scenario runs on both parsers.

```scala
given LfParser = reactors.lf.zio.Parser
summon[LfParser].parse("target C\nmain reactor { timer t }") // Right(Model(...))
```

## What the AST holds

```lf
target C { timeout: 1 sec, fast: true }    // TargetIsParsed: name and ordered pairs
import A, B as C from "lib/X.lf"           // ImportsAreParsed
private preamble {= #include <stdio.h> =}  // PreamblesAreParsed
@label("x")
main realtime reactor<T>(n: int = 2) extends Base {   // ReactorsAreParsed: the header
  input[2] a: int                          // ... and every member kind
  reaction(a) -> out {= ... =} deadline(10 msec) {= ... =}
}
// end                                     // CommentsAreKept
```

| Construct | Kept in the AST |
|---|---|
| Target | attributes (own extension); name; configuration pairs in order; values typed: time, bool, int, float, string, array, nested pairs, path |
| Import | attributes (own extension); reactor names with aliases; file path or package path |
| Reactor header | kind (plain, main, federated), `realtime` (either order), name, type parameters, parameters, `at` host, `extends`, attributes |
| Members | state, method, input/output with widths, timer, action, watchdog, instantiation (banks, type arguments, host), connection (lists, iterated, `after`, `~>`, serializer, interleaved, alias), reaction (name, triggers, sources, effects, transitions, STP, STAA, tardy, deadline), mutation, mode |
| Code | the exact text between `{=` and `=}` (`Code.raw`) |
| Comments | leading comments of an element, a same-line trailing comment, comments before `}` and at the end of the file |
| Positions | line and column of every target, import, reactor, member and reference |

## Accept or reject

```mermaid
stateDiagram-v2
  [*] --> Parsing: ParseRequested
  Parsing --> AST: in grammar and within limits\n(ParseAccepts)
  Parsing --> Error: not in grammar\n(ParseRejects)
  Parsing --> Error: beyond limits, hand-written parser\n(LimitExceeded)
  Parsing --> Throws: beyond limits, cats-parse parser\n(recorded difference)
  AST --> [*]
  Error --> [*]
  Throws --> [*]
```

A parse error points at the first token that cannot continue a sentence of the grammar. It
carries the 1-based line and column, a message with the expected tokens, and the text of that
line. `ParseError.show` draws a caret under the column (here the hand-written parser):

```text
4:14: expected '(', '[', 'forever', 'never', '{', '{=', identifier, literal, number
  timer t(0, ?)
             ^
```

## Rules

- **ParseAccepts**: a text of the grammar, within the limits, gives an AST.
- **ParseRejects**: a text outside the grammar gives a parse error. Reserved words are not
  identifiers (`state reset`). A mode has no inputs. A file has at least one reactor (upstream
  `Model`: `(reactors+=Reactor)+`), so `target C` alone is not LF. `widthof(` is one upstream
  terminal: `widthof (x)` with a space is not LF.
- **LimitExceeded**: a nesting deeper than 256 levels, a time beyond 64 bits or a width beyond
  32 bits gives a parse error in the hand-written parser.
- **TargetIsParsed**, **ImportsAreParsed**, **PreamblesAreParsed**, **ReactorsAreParsed**,
  **CommentsAreKept**, **PositionsAreRecorded**: the AST holds these parts of the text.
- **TopLevelAttributesAreParsed**: attributes before `target` and before each `import`, such as
  `@allow("unused-import") import A from "A.lf"` ([Warnings](../033-warnings/033-warnings.md)). The element's
  position is that of its first attribute.

```mermaid
flowchart LR
  A["@attr ..."] --> K{next keyword}
  K -- target --> T[TargetDecl.attributes]
  K -- import --> I[Import.attributes]
  K -- "other (reactor)" --> R["back off: the attributes<br/>belong to the reactor"]
```

Invariants:

- **PointsIntoText**: the line and column of an error are in the text, and its line text is
  that line.
- **NeverCrashes**: within the limits, a parse never throws (fuzzing with edited corpus files,
  token soup and arbitrary strings).
- **CodeIsKeptExactly**: `=}` inside a string, a character or a comment does not end target
  code. Equality compares the normalized code (`Code.normalize`: common indentation removed).
- **EqualityIgnoresPositions**: positions are in a second parameter list, so `==` ignores them.
- **SameResultAsReference**: each parser gives the result of the other family's parser.

## The reference results

The old differential suite compared the hand-written parser with cats-parse in one module.
The feature modules hold one family each, so the comparison now goes through a table:
`reference-results.tsv` maps a hash of a text to the result of each family's parser, one
column per family (`reject`, or `accept:` and a hash of the AST, every position and the exact
code text). A family is checked against the **other** family's column: the Typelevel run
compares cats-parse with the hand-written parser, the ZIO run the other way round. No parser is
checked against its own recorded results.

```mermaid
sequenceDiagram
  participant S as scenario (one family)
  participant P as family.parser
  participant T as reference-results.tsv
  S->>P: parse(text)
  P-->>S: result
  S->>S: hash(text), hash(AST + positions + code)
  S->>T: look up hash(text), the other family's column
  T-->>S: the other parser's result
  S->>S: equal, else fail
```

The texts are: the 20 vendored corpus files, 300 formatted generated ASTs and 500 edited
corpus files (fixed ScalaCheck seeds 0, 1, …, so the same texts on every run), and the 1304
files of the LF test corpus. Each family writes only its own column; regenerate both and review
the diff:

```sh
LF_REFERENCE_UPDATE=1 ./mill features-typelevel.test   # with ~/Projects/lingua-franca/test or LF_CORPUS
LF_REFERENCE_UPDATE=1 ./mill features-zio.test
```

The LF test corpus is optional: `LF_CORPUS`, else `~/Projects/lingua-franca/test`. Its scenario
has the tag `@lf-corpus`. When the directory does not exist, the runner (`FeatureRunner.tags`)
leaves out `@lf-corpus` scenarios and prints `@lf-corpus scenarios are SKIPPED`; the step itself
fails without the corpus or with fewer than 1304 files. The scenario has no obligation tag, so
the coverage gate never depends on it.

## Deviations from upstream

- **Comments in the AST.** Xtext hides comments from the AST (they stay in its node model).
  Here they are part of the AST, so that the [formatter](../021-lf-formatter/021-lf-formatter.md) can write them
  back. This changes no accepted text.
- **First error only.** Xtext recovers and reports several errors. These parsers stop at the
  first error. A tool needs only one error to reject a file.
- **Limits.** The grammar has no limits. The hand-written parser stops at 256 nesting levels and
  rejects numbers that do not fit their type, with a parse error. The cats-parse parser throws
  (`NumberFormatException`, `StackOverflowError` at about 1000 levels). This difference is a
  recorded decision ([LF Tools](../../wiki/project/lf-tools.md), "Intended differences"). The
  limit scenarios state the expectation of each family (`family.name`).
- **Attributes on `target` and `import`.** Upstream allows attributes only on reactors,
  parameters and members. Here the `target` declaration and each `import` may carry attributes,
  so that `@allow(...)` can sit on the statement it allows (owner decision 2026-12-19,
  [Warnings](../033-warnings/033-warnings.md)). Attributes that no `target` or `import` keyword follows belong to
  the next element, so every upstream text parses as before. Both parsers back off softly in the
  same way (cats-parse `attributes.soft ~ kw(...)`, hand-written `soft(attributes())(kw(...))`).
- **Commit points.** The hand-written parser copies the commit points of cats-parse, so both
  reject the same texts (for example `reactor R() {}` and `a = Foo()`). Error positions can
  differ on texts outside the scenarios: the hand-written parser reports the furthest failing
  token.
