# Scala 3 Reference (main): capture checking how-to-use, polymorphism, scoped capabilities (excerpts)

> Source: https://github.com/scala/scala3/tree/main/docs/_docs/reference/experimental/capture-checking (how-to-use.md, polymorphism.md, scoped-capabilities.md)
> Collected: 2026-12-07
> Published: Unknown (main at 6c04606, 2026-12-07)

## how-to-use.md
---

## Enabling Capture Checking

Use Scala 3 nightly for the latest features and fixes.

Add this import in any file that uses capture checking:
```scala
import language.experimental.captureChecking
```

### Separation Checking

Requires the import above:
```scala
import language.experimental.separationChecking
```
This will implicitly enable capture checking as well.

### SBT Project Template

Alternatively, you can clone a pre-defined SBT project to get
started: https://github.com/lampepfl/scala3-cc-template

### The REPL/Scala-CLI

Using the command line through explicit parameters:
```bash
scala -S 3.nightly -language:experimental.captureChecking
```
or when reading from a file:
```scala sc:nocompile
// foo.scala:
//> using scala 3.nightly
import language.experimental.captureChecking
...
```
Then, it suffices to run
```bash
scala foo.scala
```

## API Documentation

Scaladoc supports capture checking. The nightly standard library API docs have it enabled by default:
https://nightly.scala-lang.org/api/

Pages containing capture-checking syntax have a *Show tracked capabilities* switch below their signature.
Turning it off renders signatures the way code without capture checking sees them, e.g. pure arrows `->` as `=>` and without capture sets. Your browser remembers the choice.

## Compilation Options

The following options are relevant for capture checking.

 - **-Vprint:cc** Prints the program with capturing types as inferred by capture checking.
 - **-Ycc-verbose** Prints capabilities and capturing types in more detail.
 - **-Ycc-debug** Gives more detailed, implementation-oriented information about capture checking, as described in the next section.

## polymorphism.md (lines 34-110)
```scala sc-hidden sc-name:polymorphism-gui-context sc-compile-with:polymorphism-cc-context
object ui extends SharedCapability
object log extends SharedCapability
```

Capture checking supports capture-polymorphic programming in two complementary styles:

1.	**Implicit** capture polymorphism, which is the default and has minimal syntactic overhead.
1.	**Explicit** capture polymorphism, which allows programmers to abstract over capture sets directly through explicit generic parameters.

The difference between implicit and explicit capture polymorphism is analogous to the difference
between polymorphism through subtyping versus parametric polymorphism through type parameters/generics.

### Implicit Polymorphism

In many cases, such as higher-order functions, we do not need new syntax to be polymorphic over
capturing types. The classic example is `map` over lists:
```scala
trait List[+A]:
  // Works for pure functions AND capturing functions!
  def map[B](f: A => B): List[B]
```
Due to the conventions established in previous sections, `f: A => B` translates to `f: A ->{any} B`
under capture checking which means that the function argument `f` can capture any capability, i.e.,
`map` will have `f`'s effects, if we think of capabilities as the only means to induce side effects,
then _capability polymorphism equals effect polymorphism_. By careful choice of notation and the
[capture tunneling](classes.md#capture-tunneling) mechanism for generic types, we get effect
polymorphism _for free_, and no signature changes are necessary on an eager collection type
such as `List`.

Contrasting this against lazy collections such as `LzyList` from the [previous section](classes.md),
the implicit capability polymorphism induces an additional capture set on the result of `map`:
```scala sc:nocompile
extension [A](xs: LzyList[A]^)
  def map[B](f: A => B): LzyList[B]^{xs, f}
```
Unlike the eager version which only uses `f` during the computation, the lazy counterpart delays the
computation, so that the original list and the function are captured by the result.
This relationship can be succinctly expressed due to the path-dependent result capture set
`{xs, f}` and would be rather cumbersome to express in more traditional effect-type systems
with explicit generic effect parameters.

### Explicit Polymorphism

In some situations, it is convenient or necessary to parameterize definitions by a capture set.
This allows an API to state precisely which capabilities its clients may use. Consider a `Source`
that stores `Listeners`:
```scala sc-name:polymorphism-source sc-compile-with:polymorphism-listener-context
class Source[X^]:
  private var listeners: Set[Listener^{X}] = Set.empty
  def register(x: Listener^{X}): Unit =
    listeners += x

  def allListeners: Set[Listener^{X}] = listeners
```
Here, `X^` is a _capture-set variable_. It may appear inside capture sets throughout the class body.
The field listeners holds exactly the listeners that capture X, and register only accepts such
listeners.

#### Under the hood

Capture-set variables without user-provided bounds range over the interval
 `>: {} <: {caps.any}` which is the full lattice of capture sets. They behave like type parameters
 whose domain is "all capture sets", not all types.

Under the hood, a capture-set variable is implemented as a normal type parameter with special bounds:
```scala sc:nocompile
class Source[X >: CapSet <: CapSet^]:
  ...
```
`CapSet` is a sealed marker trait in `caps` used internally to distinguish capture-set variables. It
cannot be instantiated or extended; in non-capture-checked code, `CapSet^{a}` and `CapSet^{a,b}`
erase to plain `CapSet`, while with capture checking enabled their capture sets remain distinct.
This representation is an implementation detail and should not be used directly, as `CapSet` might
be erased entirely by the compiler in the future.

#### Instantiation and inference

## scoped-capabilities.md (lines 8-60)
## Introduction

When discussing [escape checking](basics.md#escape-checking), we referred to a scoping discipline.
That is, capture sets can contain only capabilities that are visible at the point where the set is
defined. But that raises the question: where is a universal capability `any` defined?

The key principle is that each occurrence of `any` represents a _different_ capability. Each `any`
can subsume capabilities of the same or outer level, including other `any`s. This property is
central to [separation checking](separation-checking.md), where each `any` gets its own hidden set
of capabilities it subsumes.

Besides `any`, there is a related capability `fresh` (available via `import caps.fresh`) that can
appear in function type results. While `any` in a function result refers to the enclosing scope's
local `any`, `fresh` introduces a new existentially bound capability, guaranteeing that each call
produces a distinct, isolated result. We cover `fresh` in detail
[below](#parameter-and-result-anys-in-function-types).

## Where `any` Appears

We distinguish four positions where `any` (or `fresh`) can appear:

1. **Local `any`s**: Every class, method body, and block has its own local `any`. It abstracts over the
capabilities used inside that scope, representing them by a single name to the outside world. Local
`any`s form a subcapturing hierarchy based on lexical nesting.

2. **Parameter `any`s**: When `any` appears in a function parameter type (e.g., `def foo(x: T^)`), it
gets its own `any` scoped to that parameter. At call sites, parameter `any`s are instantiated to the
actual capabilities passed in.

3. **Result `any`s**: When `any` appears in a function result type (e.g., `A^ -> B^`, i.e.,
`A^{any} -> B^{any}`), it refers to the local `any` of the enclosing scope. Two calls to such a
function produce results with the same capture-set bound.

4. **Result `fresh`s**: Instead of `any`, one can write `fresh` in the result type of a function type
(e.g., `A^ -> B^{fresh}`). This indicates that each call to the function yields a result capturing
a fresh, distinct capability, hence the name. Unlike a result `any`, a result `fresh` is isolated:
it cannot be merged with capabilities from the enclosing scope. Note that `fresh` applies only to
function types, not to method return types (which use `any`).

So, when writing `T^` (shorthand for `T^{any}`), `any` is a way of saying "captures something"
without naming what it is precisely, and depending on the context, the capture checker imposes
restrictions on which capabilities are allowed to flow into them by means of subcapturing. Writing
`T^{fresh}` instead says "captures something new and isolated"; see the comparison
[below](#any-vs-fresh-in-function-type-results) for the practical difference.

Another analogy for the different `any`s is that they are some form of implicitly named existential
or abstract self-capture set attached to elements of the program structure, e.g., scopes,
parameters, or return values.

```scala sc-hidden sc-name:scoped-cc-context
import language.experimental.captureChecking
import caps.*
```
