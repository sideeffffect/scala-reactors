# Scala 3 Reference (nightly): Capture Checking Basics, by-name parameters and lazy vals

> Source: https://nightly.scala-lang.org/docs/reference/experimental/capture-checking/basics.html (markdown: https://github.com/scala/scala3/blob/main/docs/_docs/reference/experimental/capture-checking/basics.md)
> Collected: 2026-12-19
> Published: Unknown (scala/scala3 main; last docs commit 9579fa0, 2026-12-17; rendered in nightly 3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY)

Verbatim text. Hidden doc-test setup blocks (`sc-hidden`, `//{ ... //}`) are removed; fence tags are normalized to `scala`. Only the sections "By-Name Parameter Types" and "Lazy Vals" (markdown lines 179-264), which `2026-12-19-scala3-ref-cc-basics.md` omits. Identical in the 3.10.1 tag.

## By-Name Parameter Types

A convention analogous to function types also extends to by-name parameters. In
```scala
def f(x: => Int): Int
```
the actual argument can refer to arbitrary capabilities. So the following would be OK:
```scala
f(if p(y) then throw Ex() else 1)
```
On the other hand, if `f` was defined like this
```scala
def f(x: -> Int): Int
```
the actual argument to `f` could not refer to any capabilities, so the call above would be rejected.
One can also allow specific capabilities like this:
```scala
def f(x: ->{c} Int): Int
```
Here, the actual argument to `f` is allowed to use the `c` capability but no others.

## Lazy Vals

Lazy vals receive special treatment under capture checking, similar to parameterless methods. A lazy val has two distinct capture sets:

1. **The initializer's capture set**: What capabilities the initialization code uses
2. **The result's capture set**: What capabilities the lazy val's value captures

### Initializer Captures

When a lazy val is declared, its initializer is checked in its own environment (like a method body). The initializer can capture capabilities, and these are tracked separately:


```scala
def example(console: Console^) =
  lazy val x: () -> String =
    console.println("Computing x")  // console captured by initializer
    () => "Hello, World!"           // result doesn't capture console

  val fun: () ->{console} String = () => x()   // ok: accessing x uses console
  val fun2: () -> String = () => x()           // error: x captures console
```

Here, the initializer of `x` uses `console` (to print a message), so accessing `x` for the first time will use the `console` capability. However, the **result** of `x` is a pure function `() -> String` that doesn't capture any capabilities.

The type system tracks that accessing `x` requires the `console` capability, even though the resulting value doesn't. This is reflected in the function types: `fun` must declare `{console}` in its capture set because it accesses `x`.

### Lazy Val Member Selection

When accessing a lazy val member through a qualifier, the qualifier is charged to the current capture set, just like calling a parameterless method:

```scala
trait Container:
  lazy val lazyMember: String =

def client(c: Container^): Unit =
  val f1: () -> String = () => c.lazyMember        // error
  val f2: () ->{c} String = () => c.lazyMember     // ok
```

Accessing `c.lazyMember` can trigger initialization, which may use capabilities from `c`. Therefore, the capture set must include `c`.

### Equivalence with Methods

For capture checking purposes, lazy vals behave identically to parameterless methods:

```scala
trait T:
  def methodMember: String
  lazy val lazyMember: String

def test(t: T^): Unit =
  // Both require {t} in the capture set
  val m: () ->{t} String = () => t.methodMember
  val l: () ->{t} String = () => t.lazyMember
```

This equivalence reflects that both can trigger computation using capabilities from their enclosing object.
