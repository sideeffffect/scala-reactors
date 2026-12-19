# Scala 3 Reference: Stateful Capabilities (mutability.md) — change since saved copy

> Source: https://github.com/scala/scala3/blob/main/docs/_docs/reference/experimental/capture-checking/mutability.md (rendered: https://docs.scala-lang.org/scala3/reference/experimental/capture-checking/mutability.html)
> Collected: 2026-12-19
> Published: Unknown (scala/scala3 main; last docs commit 9579fa0, 2026-12-17)

Delta against `scala3-ref-capture-checking-mutability.md` (collected 2026-12-02). On 2026-12-19 the page differs in one paragraph only (section on `@untrackedCaptures`). `separation-checking.md` is unchanged against `scala3-ref-capture-checking-separation-checking.md`.

New text (the added sentence is the second one):

> We can avoid the need for stateful classes and `update` methods by annotating mutable fields with `@untrackedCaptures`. Assignments to untracked mutable fields are then not checked for read-only restrictions. If an untracked field holds an array, updates of the array's elements through the field, such as `this.table(i) = x`, are not checked either. The `@untrackedCaptures` annotation can be imported from the `scala.caps.unsafe` object. It is up to the developer

Old text:

> We can avoid the need for stateful classes and `update` methods by annotating mutable fields with `@untrackedCaptures`. Assignments to untracked mutable fields are then not checked for read-only restrictions. The `@untrackedCaptures` annotation can be imported from the `scala.caps.unsafe` object. It is up to the developer
