# Scala 3 Reference (main): explicit nulls, relaxed null checks, pure functions, erased, modularity, safer exceptions, safe init; ScalaSettings (excerpts)

> Source: https://github.com/scala/scala3/tree/main/docs/_docs/reference ; https://github.com/scala/scala3/blob/main/compiler/src/dotty/tools/dotc/config/ScalaSettings.scala ; https://github.com/scala/scala3/blob/main/library/src/scala/runtime/stdLibPatches/language.scala
> Collected: 2026-12-07
> Published: Unknown (main at 6c04606, 2026-12-07)

## experimental/explicit-nulls.md
Explicit nulls is an opt-in feature that modifies the Scala type system, which makes reference types
(anything that extends [`AnyRef`](https://scala-lang.org/api/3.x/scala/AnyRef.html)) _non-nullable_.

This means the following code will no longer typecheck:

```scala
val x: String = null // error: found `Null`, but required `String`
```

Instead, to mark a type as nullable we use a [union type](../new-types/union-types.md)

```scala
val x: String | Null = null // ok
```

A nullable type could have null value during runtime; hence, it is not safe to select a member without checking its nullity.

```scala
x.trim // error: trim is not member of String | Null
```

Explicit nulls are enabled via a `-Yexplicit-nulls` flag.
  ```

Flexible types can be disabled by using `-Yno-flexible-types` flag.
The ordinary union type `| Null` will be used instead.
It is difficult to work with many nullable values, we introduce a language feature [`unsafeNulls`](https://scala-lang.org/api/3.x/scala/language$$unsafeNulls$.html).
Inside this "unsafe" scope, all `T | Null` values can be used as `T`.

Users can import [`scala.language.unsafeNulls`](https://scala-lang.org/api/3.x/scala/language$$unsafeNulls$.html) to create such scopes, or use `-language:unsafeNulls` to enable this feature globally (for migration purpose only).


## experimental/relaxed-null-checks.md

Relaxed null checks are an experimental extension of [strict equality](../contextual/multiversal-equality.md)
proposed in [SIP-79](https://github.com/scala/improvement-proposals/pull/133). They are enabled with

```scala
import scala.language.experimental.relaxedNullChecks
```

or with the command line option `-language:experimental.relaxedNullChecks`.

## Motivation

With [explicit nulls](./explicit-nulls.md), nullable types are written as unions with `Null`, and a comparison
with `null` narrows the type of a stable reference. Under `strictEquality`, such comparisons are rejected for
nullable value types and type parameters, because there is no `CanEqual` instance for them:

```scala
//> using options -Yexplicit-nulls -language:strictEquality
def f(x: Int | Null): Int =
  if x != null then x // error: Values of types Int | Null and Null cannot be compared with == or !=

## experimental/purefuns.md

Pure functions are an experimental feature that can be enabled by the language import
```scala
import language.experimental.pureFunctions
```
Under that import the syntax `A -> B` is available with the intention that it should denote a pure, side effect-free function from `A` to `B`. Some other variants are also supported:
```scala
   (A1, ..., An) -> B           // a multi-argument pure function
   (x1: A1, ..., xn: An) -> B   // a dependent pure function
   A ?-> B                      // a pure context function
   (A1, ..., An) ?-> B          // a multi-argument pure context function
   (x1: A1, ..., xn: An) ?-> B  // a dependent pure context function
   -> B                         // a pure call-by-name parameter
```
A function's purity can be checked by capture tracking, another experimental language feature which is presently in a very early stage. Until that second feature matures, the pure function syntax should be understood to be for documentation only. A pure function type is a requirement that all its instances should be side effect-free. This requirement currently needs to be checked manually, but checking might be automated in the future.

## Why Enable It Now?

There are at least three reasons why one might want to enable `pureFunctions` today:

 - to get better documentation since it makes the intent clear,
 - to prepare the code base for a time when full effect checking is implemented,
 - to have a common code base that can be compiled with or without capture checking enabled.

## More info:


## experimental/erased-defs.md

`erased` is a modifier that expresses that some value or parameter is erased by the compiler instead of being represented in the compiled output. It is not yet part of the Scala language standard. To enable `erased`, turn on the language feature
[`experimental.erasedDefinitions`](https://scala-lang.org/api/3.x/scala/language$$experimental$$erasedDefinitions$.html). This can be done with a language import
```scala
import scala.language.experimental.erasedDefinitions
```
or by setting the command line option `-language:experimental.erasedDefinitions`.

## The Erased Trait

In some cases we would expect all instances of a trait to be erased. For instance, one could argue that it does not make sense to ever have a `CanSerialize[T]` instance at runtime. In that case we
can make `CanSerialize` extend from a new trait `compiletimetime.Erased` and avoid the explicit
`erased` modifiers in erased parameters and vals. Here is an alternative version of our example using this scheme:
```scala
class CanSerialize[T] extends compiletime.Erased
...
def safeWriteObject[T <: java.io.Serializable](out: java.io.ObjectOutputStream, x: T)(using CanSerialize[T]) = ...

## experimental/modularity.md

The suggested improvements have been implemented and are available
in source version `future` if the additional experimental language import `modularity` is present. For instance, using the following command:

```
  scala compile -source:future -language:experimental.modularity
```

modularity constructs that rely on dependent typing.

**Proposal:** Introduce a `tracked` modifier that can be added to
a `val` parameter of a class or trait. For every tracked class parameter of a class `C`, add a refinement in the constructor type of `C` that the class member is the same as the parameter.

**Example:** In the setting above, assume `F` is instead declared like this:
```scala
  class F(tracked val x: C):
    val result: x.T = ...

## experimental/canthrow.md
---
layout: doc-page
title: "CanThrow Capabilities"
nightlyOf: https://docs.scala-lang.org/scala3/reference/experimental/canthrow.html
---

This page describes experimental support for exception checking in Scala 3. It is enabled by the language import
```scala
import language.experimental.saferExceptions
```
The reason for publishing this extension now is to get feedback on its usability. We are working on more advanced type systems that build on the general ideas put forward in the extension. Those type systems have application areas beyond checked exceptions. Exception checking is a useful starting point since exceptions are familiar to all Scala programmers and their current treatment leaves room for improvement.


## other-new-features/safe-initialization.md

Scala 3 implements experimental safe initialization check, which can be enabled by the compiler option `-Wsafe-init`.

The design and implementation of the initialization checker is described in the

## ScalaSettings.scala (excerpts)
```scala
  val Werror: Setting[Boolean] = BooleanSetting(WarningSetting, "Werror", "Fail the compilation if there are any warnings.", aliases = SettingAlias("-Xfatal-warnings", Deprecation()) :: Nil)
  val Wall: Setting[Boolean] = BooleanSetting(WarningSetting, "Wall", "Enable all warning settings.")
  private val WvalueDiscard: Setting[Boolean] = BooleanSetting(WarningSetting, "Wvalue-discard", "Warn when non-Unit expression results are unused.")
  private val WNonUnitStatement = BooleanSetting(WarningSetting, "Wnonunit-statement", "Warn when block statements are non-Unit expressions.")
  private val WenumCommentDiscard = BooleanSetting(WarningSetting, "Wenum-comment-discard", "Warn when a comment ambiguously assigned to multiple enum cases is discarded.")
  private val WimplausiblePatterns = BooleanSetting(WarningSetting, "Wimplausible-patterns", "Warn if comparison with a pattern value looks like it might always fail.")
  private val WunstableInlineAccessors = BooleanSetting(WarningSetting, "WunstableInlineAccessors", "Warn an inline methods has references to non-stable binary APIs.")
  private val WtoStringInterpolated = BooleanSetting(WarningSetting, "Wtostring-interpolated", "Warn a standard interpolator used toString on a reference type.")
  private val WrecurseWithDefault = BooleanSetting(WarningSetting, "Wrecurse-with-default", "Warn when a method calls itself with a default argument.")
  private val WwrongArrow = BooleanSetting(WarningSetting, "Wwrong-arrow", "Warn if function arrow was used instead of context literal ?=>.")
  private val WinferUnion = BooleanSetting(WarningSetting, "Winfer-union", "Warn if type argument was inferred as union type.")
  private val WsafeInit: Setting[Boolean] = BooleanSetting(WarningSetting, "Wsafe-init", "Ensure safe initialization of objects.")
  private val Wshadow: Setting[List[ChoiceWithHelp[String]]] = MultiChoiceHelpSetting(
    WarningSetting,
    name = "Wshadow",
    helpArg = "warning",
    descr = "Enable or disable specific `shadow` warnings",
    choices = List(
      ChoiceWithHelp("all", ""),
      ChoiceWithHelp("private-shadow", "Warn if a private field or class parameter shadows a superclass field"),
      ChoiceWithHelp("type-parameter-shadow", "Warn when a type parameter shadows a type already in the scope"),
    ),
    default = Nil
  )

  object WshadowHas:
    // Is any choice set for -Wshadow?
    def any(using Context): Boolean = Wall.value || Wshadow.value.nonEmpty

    private def allOr(s: String)(using Context): Boolean =
      Wall.value || Wshadow.value.pipe(us => us.contains("all") || us.contains(s))
  val YexplicitNulls: Setting[Boolean] = BooleanSetting(ForkSetting, "Yexplicit-nulls", "Make reference types non-nullable. Nullable types can be expressed with unions: e.g. String|Null.")
  val YnoFlexibleTypes: Setting[Boolean] = BooleanSetting(ForkSetting, "Yno-flexible-types", "Disable turning nullable Java return types and parameter types into flexible types, which behave like abstract types with a nullable lower bound and non-nullable upper bound.")
  val YflexifyTasty: Setting[Boolean] = BooleanSetting(ForkSetting, "Yflexify-tasty", "Apply flexification to Scala code compiled without -Yexplicit-nulls, when reading from tasty.")
  val YsafeInitGlobal: Setting[Boolean] = BooleanSetting(ForkSetting, "Ysafe-init-global", "Check safe initialization of global objects.")
```

## library/src/scala/language.scala experimental objects (excerpt)
```scala
    /** Experimental support for `erased` modifier
     *
     *  @see [[https://nightly.scala-lang.org/docs/reference/experimental/erased-defs]]
     */
    @compileTimeOnly("`erasedDefinitions` can only be used at compile time in import statements")
    object erasedDefinitions

    /** Experimental support for typechecked exception capabilities
     *
     *  @see [[https://nightly.scala-lang.org/docs/reference/experimental/canthrow]]
     */
    @compileTimeOnly("`saferExceptions` can only be used at compile time in import statements")
    object saferExceptions

    /** Adds support for clause interleaving:
      * Methods can now have as many type clauses as they like, this allows to have type bounds depend on terms: `def f(x: Int)[A <: x.type]: A`
      *
      * @see [[https://docs.scala-lang.org/sips/clause-interleaving.html]]
      */
    @compileTimeOnly("`clauseInterleaving` can only be used at compile time in import statements")
    @deprecated("`clauseInterleaving` is now standard, no language import is needed", since = "3.6")
    object clauseInterleaving

    /** Experimental support for pure function type syntax
     *
     *  @see [[https://nightly.scala-lang.org/docs/reference/experimental/purefuns]]
     */
    @compileTimeOnly("`pureFunctions` can only be used at compile time in import statements")
    object pureFunctions

    /** Experimental support for capture checking; implies support for pureFunctions
     *
     *  @see [[https://nightly.scala-lang.org/docs/reference/experimental/capture-checking]]
     */
    @compileTimeOnly("`captureChecking` can only be used at compile time in import statements")
    object captureChecking

    /** Experimental support for separation checking; requires captureChecking also to be enabled.
     *
     *  @see [[https://nightly.scala-lang.org/docs/reference/experimental/capture-checking/separation-checking]]
     */
    @compileTimeOnly("`separationChecking` can only be used at compile time in import statements")
    object separationChecking

    /** Experimental support for automatic conversions of arguments, without requiring
     *  a language import `import scala.language.implicitConversions`.
     *
     *  @see [[https://nightly.scala-lang.org/docs/reference/other-new-features/into]]
     */
    @compileTimeOnly("`into` can only be used at compile time in import statements")
    @deprecated("The `into` language import is no longer needed since the feature is now in preview", since = "3.8")
    object into


    /** Experimental support for single-line lambdas and case clause expressions after `:`
     */
    @compileTimeOnly("`relaxedLambdaSyntax` can only be used at compile time in import statements")
    @deprecated("The `experimental.relaxedLambdaSyntax` language import is no longer needed since the feature is now in preview", since = "3.10")
    object relaxedLambdaSyntax

    /** Experimental support for safe mode
     */
    @compileTimeOnly("`safe` can only be used at compile time in import statements")
    object safe

```

## library/src/scala/compiletime/Erased.scala
```scala
package scala.compiletime
import annotation.experimental

import language.experimental.captureChecking

/** A marker trait for erased values. vals or parameters whose type extends
 *  `Erased` get an implicit `erased` modifier.
 */
@experimental trait Erased
```
