# "Capybara" in scala/scala3: PR #22218 "Exclusive capabilities" and related threads

> Source: https://github.com/scala/scala3/pull/22218 ; https://github.com/scala/scala3/pull/17444 ; https://github.com/scala/scala3/issues/22490
> Collected: 2026-12-19
> Published: 2024-12-16 (PR #22218 opened; merged 2025-02-05)

Verbatim excerpts. Search for "capybara" on 2026-12-19: GitHub issues/PRs in scala/scala3 gave only these three hits; GitHub code search in scala/scala3 and the scala org gave none; the Scala Contributors forum search (contributors.scala-lang.org/search.json?q=capybara) gave none; no scala-lang.org blog post was found. The formal paper is saved as `2026-07-10-arxiv-system-capybara-separation.md` (System Capybara: Tracking Capabilities for Separation and Freshness, Xu, Bračevac, Pham, Zhao, Odersky).

## PR #22218 "Exclusive capabilities" (author: odersky, state: MERGED, created 2024-12-16, merged 2025-02-05)

Body:

> implement capybara-like mutation checking
>
>  - [x]  Add read-only capabilities `x.rd`
>  - [x]  Add `Mutable` and `SharedCapability` as subclasses of `Capability`.
>  - [x]  Add update methods.
>  - [x]  Implement access rules for `Mutable` types - exclusive if they can invoke an update method, read-only otherwise.
>  - [x]  Add `Fresh.Cap` as a family of new top-types that keep track of references that were widened to them
>  - [x]  Add a separation checker that checks that references hidden by a `Fresh.Cap` don't appear as aliases
>      - [x] In applications
>      - [x] In sequences of statements and definitions
>      - [x] in the same type
>  - [x] Introduce @consume annotation for parameters
>  - [x] Check that hidden references that are parameters are annotated with `@consume`
>  - [x] Check that parameter references passed in arguments to @consume parameters are also annotated with `@consume`.
>
> To be done in a separate PR: Add qualifiers to capture sets so that we can talk of the read-only part of a `Mutable` type.

A comment in the PR shows a picture captioned "scapybara" and "The earliest European representation of a capybara from "A Relation of a voyage" (1698)".

## PR #17444 "Implement separation checking" (author: Linyxus, CLOSED 2025-02-16)

Comment (maintainer):

> @Linyxus This PR has been superseded by Capybara. Is there something we want to keep or should we close it?

Reply (Linyxus):

> Right. I will close it. This branch still serves as a prototype for the separation degrees system tho.

## Issue #22490 "CC: Better End-User Syntax for Declaring and Mentioning Capture Variables" (author: bracevac, closed 2025-05-12)

> * TODO: how does/will [Capybara](https://github.com/scala/scala3/pull/22218) affect capture set notations?

## Notes (collector)

- In 2026 the names changed: `cap` became `any`, and (inference) `Fresh.Cap` corresponds to today's `fresh`; `@consume` became the soft modifier `consume`; `Mutable` was split into `Stateful` (has `update` methods) + `Unscoped` classifier, with `Mutable` = both (see the mutability page).
- "CapybaraClaw" (talk, 2026-10-13, VirtusLab/EPFL agent built on TACIT) reuses the name; see `2026-06-29-talks-safe-scala-agents.md`.
