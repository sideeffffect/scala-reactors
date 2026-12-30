# Scala 3 Reference (nightly): Capture Checking index page

> Source: https://nightly.scala-lang.org/docs/reference/experimental/capture-checking/index.html (markdown: https://github.com/scala/scala3/blob/main/docs/_docs/reference/experimental/capture-checking/cc.md)
> Collected: 2026-12-19
> Published: Unknown (scala/scala3 main; rendered in nightly 3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY)

Verbatim page text (navigation chrome removed). The markdown source `cc.md` has front matter `layout: index`, `title: "Capture Checking"`, `redirectFrom: /experimental/cc.html`.

---

Scala 3 / Reference / Experimental / Capture Checking

This is a nightly documentation. The content of this page may not be consistent with the current stable version of language.

# Capture Checking

Capture checking is a research project that modifies the Scala type system to track references to capabilities in values.

## Table of Contents

1. Tracked Capabilities Overview (`overview.html`)
2. Capture Checking Basics (`basics.html`)
3. Capture Checking of Classes (`classes.html`)
4. Capability Polymorphism (`polymorphism.html`)
5. Scoped Capabilities (`scoped-capabilities.html`)
6. Capability Classifiers (`classifiers.html`)
7. Checked Exceptions (`checked-exceptions.html`)
8. Stateful Capabilities (`mutability.html`)
9. Separation Checking (`separation-checking.html`)
10. Safe Mode (`safe.html`)
11. How to Use the Capture Checker (`how-to-use.html`)
12. Capture Checking Internals (`internals.html`)

There is no separate page for `advanced.md` in the table of contents; it is rendered at `advanced.html` (redirect from `/experimental/cc-advanced.html`).

## Where each page is saved in raw/scala (2026-12-19 check against main)

All page sources on main were fetched on 2026-12-19 and compared with the saved copies:

| Page | Saved copy | Status on 2026-12-19 |
| --- | --- | --- |
| overview | `scala3-ref-capture-checking-overview.md` | identical |
| basics | `2026-12-19-scala3-ref-cc-basics.md` + `2026-12-19-nightly-cc-basics-byname-lazyvals.md` | identical (excerpts + omitted sections) |
| classes | `2026-12-19-scala3-ref-cc-classes.md` + `2026-12-19-nightly-cc-classes-larger-example.md` | identical |
| polymorphism | `2026-12-07-scala3-ref-cc-howto-polymorphism-scoped.md` + `2026-12-19-scala3-ref-cc-polymorphism-members.md` | identical |
| scoped-capabilities | `2026-12-19-nightly-cc-scoped-capabilities.md` (full) | identical |
| classifiers | `scala3-ref-capture-checking-classifiers.md` | identical |
| checked-exceptions | `2026-12-19-scala3-ref-cc-checked-exceptions.md` | identical |
| mutability | `scala3-ref-capture-checking-mutability.md` + `2026-12-19-scala3-ref-cc-mutability-delta.md` | identical with the delta |
| separation-checking | `scala3-ref-capture-checking-separation-checking.md` | identical |
| safe | `2026-02-24-scala3-ref-safe-mode.md` | identical |
| how-to-use | `scala3-ref-capture-checking-how-to-use.md` | identical |
| internals | `2026-12-19-nightly-cc-internals.md` | new copy |
| advanced | `2026-12-19-scala3-ref-cc-advanced.md` | identical |
