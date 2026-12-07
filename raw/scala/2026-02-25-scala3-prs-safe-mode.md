# scala/scala3 pull requests: safe mode

> Source: https://github.com/scala/scala3/pull/25307 (and #25462, #25638, #25657, #26154, #25471)
> Collected: 2026-12-07
> Published: 2026-02-25 (merge of #25307)

## #25307 Add safe mode

- URL: https://github.com/scala/scala3/pull/25307
- Merged: 2026-02-25T20:52:19Z
- Base: main

Add safe mode, enabled by language import

```scala
  import language.experimental.safe
```

This is intended to define a language subset that can be safely used in agent-generated code.


## #25462 Disallow @assumeSafe under safe mode

- URL: https://github.com/scala/scala3/pull/25462
- Merged: 2026-03-10T15:25:39Z
- Base: main

Fixes #25459


## #25471 Backport "Add safe mode" to 3.8.3

- URL: https://github.com/scala/scala3/pull/25471
- Merged: 2026-03-10T11:13:31Z
- Base: release-3.8.3

Backports #25307 to the 3.8.3-RC2.

PR submitted by the release tooling.
[skip ci]

## #25638 Enhance safe mode

- URL: https://github.com/scala/scala3/pull/25638
- Merged: 2026-03-31T09:44:24Z
- Base: main

This PR enhance safe mode and fix a bug:
* add `sym` exists check: the test in #25603 forgets the safe mode import
* add some more safe Java classes
* ~~enforce pattern match exhaustivity: The reason to enforce pattern match exhaustivity is one can intentionally create runtime exceptions by not matching a case.~~

Close #25389

## How much have you relied on LLM-based tools in this contribution?

Ask for suggestions on which classes to add


## #25657 Disallow dollars in names in safe mode

- URL: https://github.com/scala/scala3/pull/25657
- Merged: 2026-05-30T00:25:55Z
- Base: main

Dollars are reserved for internal, compiler-generated names. Normally, they are "use at your own risk". For safe mode, we don't want any risk, hence `$`s are disallowed.


## #26154 Revise SafeRefs checking to make it work for inlined defs

- URL: https://github.com/scala/scala3/pull/26154
- Merged: 2026-05-29T12:46:15Z
- Base: main

We want to check the call of an inline def for safe references, not the expansion. To do this, we need to move safe reference checking earlier, where inlining has not yet happened or the original call of an Inline node is still available. This means moving it to PostTyper.

Fixes #25387



