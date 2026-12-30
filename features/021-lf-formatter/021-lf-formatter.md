# LF Formatter

The formatter writes an AST as Lingua Franca text in one canonical layout. The text parses back
to the same AST, and formatting it again changes nothing. The `lfs fmt` command uses it, and so
do the tools that write LF (the exporter, the round-trip checks).

| Artefact | Path |
|---|---|
| Spec | [`features/021-lf-formatter/021-lf-formatter.allium`](021-lf-formatter.allium) |
| Scenarios | [`features/021-lf-formatter/lf-formatter.feature`](lf-formatter.feature) |
| Code | `modules/lfsyntax/src/reactors/lf/Formatter.scala` (`Formatter.format`, `needsSemi`, `list`, `code`) |
| Steps | `modules/features/test/src/reactors/features/steps/LfFormatterSteps.scala` |
| Wiki | [LF Tools](../../wiki/project/lf-tools.md), [Property-Based Testing](../../wiki/skills/property-based-testing.md) |

## The laws

```mermaid
flowchart LR
  m["AST m"] -->|format| t["text t"]
  t -->|parse| m2["AST m2"]
  m2 -->|format| t2["text t2"]
  m2 -. "RoundTrip: m2 = m" .- m
  t2 -. "Idempotent: t2 = t" .- t
```

- **RoundTrip**: `parse(format(m)) == m` for every AST the parser can produce.
- **Idempotent**: `format(parse(format(m))) == format(m)`.

The scenarios check both laws on hand-written texts, on every vendored corpus file, on 300
generated ASTs and 300 generated members per family (ScalaCheck), and on the LF test corpus
when it is present (`LF_CORPUS`, else `~/Projects/lingua-franca/test`; 1304 files).

## The canonical layout

```lf
target C {
  timeout: 1 sec,
  files: ["a.c"]
}

import Foo as F from "Foo.lf"

@label("Source")
reactor Source<T>(period: time = 1 sec) extends Base {
  input in: T  // the input
  output[2] out: int
  timer t(0, period)

  reaction(t) -> out {=
    lf_set(out, 1);
  =} deadline(10 msec) {= miss(); =}
}
```

- Two spaces per level (`config.indent`), one member per line.
- A blank line around multi-line members and around reactions, modes, methods, watchdogs and
  preambles; a blank line between the target, the imports, the preambles and each reactor.
- Target code keeps its relative indentation and moves to the level of its member.
- A trailing comment stays on its line, after two spaces.
- **AttributesOnOwnLines**: each attribute goes on its own line before what it annotates: a
  reactor, a member, the `target` declaration or an `import` (attributes on the last two are an
  own extension, see [LF parser](../020-lf-parser/020-lf-parser.md)).

## Target code: inline or on its own lines

```mermaid
flowchart TD
  c["code {= ... =}"] --> q1{"written on one line?"}
  q1 -->|no| block["on its own lines<br/>(CodeGoesOnItsOwnLines)"]
  q1 -->|yes| q2{"at most 80 characters?"}
  q2 -->|no| block
  q2 -->|yes| q3{"has //, #, /* or '''?"}
  q3 -->|yes| block
  q3 -->|no| inline["{= code =}<br/>(CodeStaysInline)"]
```

A comment marker forces the block form: inline, a line comment would hide the closing `=}`.

## Semicolons

LF allows `;` after a member; the formatter writes one only where the next member would
otherwise continue the current one (**SemicolonOnlyWhereNeeded**):

| Current member | Next member | Without `;` the parser reads |
|---|---|---|
| `reaction(a)` (no body) | `b.x -> c.y` | `b.x` as a source of the reaction |
| `state s` (no initializer) | `(b.x)+ -> c.y` | `(b.x)` as an initializer |
| `state z = 0` | `u, v -> w` | `0 u` as a time with unit `u` |
| `timer t` / `action a` | `(...)+ -> ...` | the parentheses as arguments |

## Wrapping

**LongListsWrap**: a parameter or argument list that does not fit puts one item per line. A
long list value packs its items into lines of at most 100 columns (`config.max_line_width`).
An item longer than the width stays on its own line.

## Comments

**CommentsAreWrittenBack**: the parser keeps comments in the AST
([LF parser](../020-lf-parser/020-lf-parser.md)); the formatter writes each one back at its place: leading
comments on their own lines, a trailing comment after its member, comments before `}` and at
the end of the file.

## Bugs the properties found

- A long reactor header without parameters got an empty parameter list `()`, which does not
  parse. Fixed; a scenario keeps it fixed.
- `@a` followed by an iterated connection `(x)+ -> y` read `(x)` as the attribute's arguments.
  The formatter now writes `@a()` there; a scenario keeps it fixed.

## Deviations from upstream

- **Own layout.** Upstream has the formatter `lff` (`org.lflang.ast.ToLf`, `FormattingUtil`).
  This formatter does not copy its layout. The laws are the same: the text parses back to the
  same AST, and formatting is idempotent. A layout difference changes no meaning.
- **Comments from the AST.** `lff` takes comments from the Xtext node model. Here they come
  from the AST (see [LF parser](../020-lf-parser/020-lf-parser.md), "Deviations from upstream").
