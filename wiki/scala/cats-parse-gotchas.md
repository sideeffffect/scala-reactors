# cats-parse Gotchas

> Sources: First-hand work on the LF parser (`modules/lfparser-typelevel/src/reactors/lf/typelevel/Parser.scala`), cats-parse 1.1.0, 2026-12-02
> Raw: none (first-hand experience)

## Overview

Lessons from writing a full Lingua Franca parser with cats-parse 1.1.0. Most bugs came from
backtracking rules and operator precedence. See [LF Tools](../project/lf-tools.md).

## Gotchas

- **No implicit backtracking.** `a | b` tries `b` only if `a` failed **without consuming
  input**. Wrap a prefix that can partly match in `.backtrack`, or use `soft` sequencing
  (`a.soft ~ b`) so that a failure of `b` rewinds to before `a`.
- **Operator precedence:** `~` binds tighter than `*>` and `<*` (Scala precedence by first
  character). `a *> b ~ c` is `a *> (b ~ c)`. Use parentheses.
- **Error offsets:** `failedAtOffset` points before the skipped whitespace. To report a useful
  line and column, map the offset forward over whitespace and comments.
- **Ambiguous LF times:** `0 s` vs the literal `0` followed by an identifier `s`. Try the time
  form (number + known unit) first, with backtracking, then the plain literal.
- **Union results:** `P.oneOf[Literal | Time](...)` needs the explicit type argument, or type
  inference picks a too-wide type.
- **Case classes with positions:** a second parameter list (`Node(...)(pos)`) keeps positions
  out of `equals`, so parse → format → parse can be compared with `==`.

## Testing skill

1. Scenarios per grammar rule (`features/020-lf-parser`).
2. Formatter round trip and idempotence (`features/021-lf-formatter`).
3. A real corpus: clone `https://github.com/lf-lang/lingua-franca`, run the feature tests with
   `LF_CORPUS=<clone>/test` (default `~/Projects/lingua-franca/test`). Vendor a small sample into
   test resources so CI covers it.

## See Also

- [LF Tools](../project/lf-tools.md)
- [Scala Implementation Gotchas](implementation-gotchas.md)
- [Lingua Franca](../reactors/lingua-franca.md)
