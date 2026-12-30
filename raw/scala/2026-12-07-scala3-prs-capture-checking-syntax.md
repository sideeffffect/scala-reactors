# scala/scala3 pull requests: capture checking syntax changes (cap->any, fresh, reach caps dropped, update classes, classifiers)

> Source: https://github.com/scala/scala3/pull/24923 ; https://github.com/scala/scala3/pull/26246 ; https://github.com/scala/scala3/pull/27543 ; https://github.com/scala/scala3/pull/27399 ; https://github.com/scala/scala3/pull/24470
> Collected: 2026-12-07
> Published: 2025-11-20 .. 2026-11-17 (see each PR)

## #24470 Add Unscoped classifier

- URL: https://github.com/scala/scala3/pull/24470
- Merged: 2025-11-20T18:53:30Z

At the same time, drop Read classifier and the idea that .rd is a kind of restriction. That does not work anymore since `.rd` has to be combinable with classified capabilities like `Unscoped`. 



## #24923 Rename caps.cap to caps.any

- URL: https://github.com/scala/scala3/pull/24923
- Merged: 2026-01-21T11:09:47Z


 - Internally rename FreshCap to LocalCap
 - Introduce `fresh`

    - New global definition: `caps.fresh`.
    - `fresh` is for ResultCaps in function types.
    - Disallow `fresh` outside result types of function types.

 - Fix isTrackableRef: previously, a static term ref was trackable if its prefix was the ThisType
   of a package, but was not trackable if the prefix was a TermRef to the same package.
   Now both versions are trackable.

 - Don't go to basetypes when comparing dependent functions at cc

 - Improve printing of capabilities:

    - Don't elide a universal capture set in a TypeMismatch message if one of its capabilities is mentioned
      in an error note.
    - Don't elide capture sets containing fresh when printing
    - Don't use the verbose output for fresh if there are no open existentials
    - Systematically backquote all entities shown as capabilities



## #25057 CC Language Reference: Rename `cap` to `any/fresh`

- URL: https://github.com/scala/scala3/pull/25057
- Merged: 2026-02-15T13:20:05Z

This reflects the recent [CC changes](https://github.com/scala/scala3/pull/24923) in the docs.

## #26246 Drop reach capabilities

- URL: https://github.com/scala/scala3/pull/26246
- Merged: 2026-06-16T12:11:10Z

Based on #26193 

 - [x] Change or disable reach capability tests
 - [x] Drop deprecated features of cap
 - [x] Drop generation of reach capabilties
 - [x] Drop types and infrastructure for reach capabilities



## #27543 Properly implement update classes

- URL: https://github.com/scala/scala3/pull/27543
- Merged: 2026-11-10T09:50:24Z

With changes to docs, compiler, and tests.

Fixes #25643

As a first step, I made Mutable and Open common flags that apply to types and terms

Previously, they were two halfs of one flag. But we need to split them into two flags since

 - Mutable also means `update` and that can also apply to classes,
 - For Open, we might want to use it in the future also for methods, in the sense
   of "overridable" similar to what Kotlin and Swift do.

## Have you relied on LLM-based tools in this contribution?

<!-- Pick one; "running tests" is not enough; refer to https://github.com/scala/scala3/blob/main/LLM_POLICY.md for details -->

Claude made an initial proposal, which I found too complicated. I first made modifier flags more regular in the first commit, then let Claude try again. This time, I found the solution after careful review correct, so that's the second commit.

## How was the solution tested?

<!-- Pick one; exceptions must have a very good reason -->

New automated tests (including the issue's reproducer, if applicable)


## #27399 CC: Implement Classifier Exclusion Pt. 4

- URL: https://github.com/scala/scala3/pull/27399
- Merged: 2026-11-17T13:32:42Z

Follow-up to #26409.

Soundness fixes:
- A trait that extends `caps.Classifier` but not `caps.Capability` could make a class's classifier `Nothing`, so a `Control` capability passed `any.except[Control]`. Such traits no longer count as classifiers, and declaring one is now an error.
- For an inferred `X`, `X.only[C]` and `X.except[C]` accepted capabilities that the projection removes. They now make the same check as an explicit `X`.
- Classifiers computed during Setup, before member types are transformed, could be wrong. A wrong answer was cached and reused during checking, and it also dropped x from a declared type such as `(A^{x.only[C]})^{x}`. Classifiers are now cached only during capture checking, and during Setup the classifiers of a reference that is not of a capability class are unknown.

Completeness improvements:
- `x.only[C]` with `x: C1^` is classified as `C1`.
- ~A projection of a capture set parameter widens through its bound: `X.except[C]` with `X^ <: {c, d}` widens to `{c.except[C], d.except[C]}`.~ (Fixed by #27532)
- A capability can be split across projections of different roots, e.g. `{x} <: {any.only[C], any.except[C]}`.

Performance: 

- The new checks run behind cheap guards, so code without projections never reaches them. On the standard library, cc time and the number of times each guard is evaluated are the same as on main. 
- Classifier-free capability hierarchies cost the same as on main or less. The more expensive work (splitting, widening, the check for inferred projections) runs only in corner cases, and its cost stays small even in generated stress tests.

Out of scope: projections of `fresh` cannot be split or joined yet, e.g. `{fresh.only[C]}` vs `{fresh.only[C].except[C1], fresh.only[C1]}` in a function result. Each `fresh` occurrence currently stands for a different capability. It's actually not clear if we want to allow that.

## Have you relied on LLM-based tools in this contribution?

Yes, pair programming. I let Claude do a deep audit of the implementation against System Capless(K) and its Lean mechanization from the OOPSLA'26 paper.

## How was the solution tested?

New automated tests.

