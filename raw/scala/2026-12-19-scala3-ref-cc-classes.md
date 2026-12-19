# Scala 3 Reference: Capture Checking of Classes (excerpts)

> Source: https://github.com/scala/scala3/blob/main/docs/_docs/reference/experimental/capture-checking/classes.md (rendered: https://docs.scala-lang.org/scala3/reference/experimental/capture-checking/classes.html)
> Collected: 2026-12-19
> Published: Unknown (scala/scala3 main; last docs commit 9579fa0, 2026-12-17)

Verbatim excerpts. Hidden doc-test setup blocks (`sc-hidden`, `//{ ... //}`) are removed; fence tags are normalized to `scala`. Omitted: the "A Larger Example" section (LzyList implementation).

## Introduction

The principles for capture checking closures also apply to classes. For instance, consider:
```scala
class Logger(using fs: FileSystem):
  def log(s: String): Unit =
    val _ = summon[FileSystem]

def test(xfs: FileSystem): Logger^{xfs} =
  Logger(using xfs)
```
Here, class `Logger` retains the capability `fs` as a (private) field. Hence, the result
of `test` is of type `Logger^{xfs}`

Sometimes, a tracked capability is meant to be used only in the constructor of a class, but
is not intended to be retained as a field. This fact can be communicated to the capture
checker by declaring the parameter as `@constructorOnly`. Example:
```scala
import scala.annotation.constructorOnly

class NullLogger(using @constructorOnly fs: FileSystem):
def test2(using fs: FileSystem): NullLogger = NullLogger() // OK
```

The captured references of a class include _local capabilities_ and _argument capabilities_. Local capabilities are capabilities defined outside the class and referenced from its body. Argument capabilities are passed as parameters to the primary constructor of the class. Local capabilities are inherited:
the local capabilities of a superclass are also local capabilities of its subclasses. Example:

```scala
class Cap extends caps.SharedCapability

def test(a: Cap, b: Cap, c: Cap): Object^{a, b, c} =
  class Super(y: Cap):
    def f = a
  class Sub(x: Cap) extends Super(x):
    def g = b
  Sub(c)
```
Here class `Super` has local capability `a`, which gets inherited by class
`Sub` and is combined with `Sub`'s own local capability `b`. Class `Sub` also has an argument capability corresponding to its parameter `x`. This capability gets instantiated to `c` in the final constructor call `Sub(c)`. Hence,
the capture set of that call is `{a, b, c}`.

## Capture Set of This

The capture set of the type of `this` of a class is inferred by the capture checker, unless the type is explicitly declared with a self-type annotation like this one:
```scala
class C:
  self: D^{a, b} => ...
```
The inference observes the following constraints:

 - The type of `this` of a class `C` includes all captured references of `C`.
 - The type of `this` of a class `C` is a subtype of the type of `this`
   of each parent class of `C`.
 - The type of `this` must observe all constraints where `this` is used.

For instance, in
```scala
class Cap extends caps.SharedCapability
def test(c: Cap) =
  class A:
    val x: A = this
    def f = println(c)  // error
```
we know that the type of `this` must be pure, since `this` is the right hand side of a `val` with type `A`. However, in the last line we find that the capture set of the class, and with it the capture set of `this`, would include `c`. This leads to a contradiction, and hence to a checking error:
```
   |    def f = println(c)  // error
   |                    ^
   |              Reference `c` is not included in the allowed capture set 's1
   |              of the enclosing class A.
```

### Traits and Open Classes

The self-type inference behaves differently depending on whether all subclasses of a class are known. For a regular (non-open, non-abstract) class, all subclasses are known at compile time,[^1] so the capture checker can precisely infer the self-type. However, for traits, abstract classes, and [`open`](../../other-new-features/open-classes.md) classes, arbitrary subclasses may exist, so the capture checker conservatively assumes that `this` may capture arbitrary capabilities
(i.e., it infers the universal capture set `any`).

[^1]: We ignore here the possibility that non-open classes have subclasses in other compilation units (e.g. for testing) and assume that these subclasses do not change the inferred self type.

For example (assuming all definitions are in the same file):
```scala
class A:
  def fn: A = this   // ok

trait B:
  def fn: B = this   // error
  def fn2: B^ = this // ok

abstract class C:
  def fn: C = this   // error
  def fn2: C^ = this // ok

sealed abstract class D:
  def fn: D = this   // ok

object D0 extends D

open class E:
  def fn: E = this   // error
  def fn2: E^ = this // ok
```

### Inheritance

The capture set of `this` of a class or trait also serves as an upper bound of the possible capture
sets of extending classes

```scala
abstract class Root:
  this: Root^ => // the default, can capture anything

abstract class Sub extends Root:
  this: Sub^{a, b} => // ok, refinement {a, b} <: {any}

class SubGood extends Sub:
  val fld: AnyRef^{a} = a // ok, {a} included in {a, b}

class SubBad extends Sub: // error, inherited self type does not admit {io}
  val fld: IO^{io} = io

class SubBad2 extends Sub: // error, self type SubBad2^{io} does not conform to Sub^{a, b}
  this: SubBad2^{io} =>
```

Generally, the further up a class hierarchy we go, the more permissive/impure the `this` capture set
of a class will be (and the more restrictive/pure it will be if we traverse the hierarchy downwards).
For example, Scala 3's top reference type `AnyRef`/`Object` conceptually has the universal
capability
```scala
class AnyRef:
  this: AnyRef^ =>
  // ...
```
Similarly, pure `Iterator`s are subtypes of impure ones.

## Capture Tunneling

Consider the following simple definition of a `Pair` class:
```scala
class Pair[+A, +B](x: A, y: B):
  def fst: A = x
  def snd: B = y
```
What happens if `Pair` is instantiated like this (assuming `ct` and `fs` are two capabilities in scope)?
```scala
def x: Int ->{ct} String
def y: Logger^{fs}
def p = Pair(x, y)
```
The last line will be typed as follows:

```scala
def p: Pair[Int ->{ct} String, Logger^{fs}] = Pair(x, y)
```
This might seem surprising. The `Pair(x, y)` value does capture capabilities `ct` and `fs`. Why don't they show up in its type at the outside?

The answer is capture tunneling. Once a type variable is instantiated to a capturing type, the
capture is not propagated beyond this point. On the other hand, if the type variable is instantiated
again on access, the capture information "pops out" again. For instance, even though `p` is technically pure because its capture set is empty, writing `p.fst` would record a reference to the captured capability `ct`. So if this access was put in a closure, the capability would again form part of the outer capture set. E.g.
```scala
val f: () ->{ct} Int ->{ct} String = () => p.fst
```
In other words, references to capabilities "tunnel through" in generic instantiations from creation to access; they do not affect the capture set of the enclosing generic data constructor applications.
This principle plays an important part in making capture checking concise and practical.

## Captures of New

Consider the following class, assuming we have capabilities `io`, `async`, and `out` in our environment:
```scala
class C(x: () => Unit):
  val f: File^{io} = File()
  def g() =
    out.println("one")
    f.write("two")
    x()
```
What is the capture set of a class creation expression `C(y)`, assuming `y` has type `() ->{async} Unit`? This capture set is computed from _local_ and _external_ elements. The local elements are:

 - all capabilities passed in parameters, in this case `y` if it is a value, or its underlying capability `async` otherwise, and
 - all capabilities in the types of class fields, in this case `io`, which comes from the type of `f`.

The external elements are all capabilities from outside the class that are referenced
by a method of the class. In this case the external elements are `out` and `io`. `out` is accessed directly from method `g`. `io` is accessed indirectly through the
field `f`.

The external elements of the capture set of a class can be declared explicitly with a `uses` clause:

```scala
class C(x: () => Unit) uses out, io:
  val f: File^{io} = File()
  def g() =
    out.println("one")
    f.write("two")
    x()
```

A `uses` clause must be given if a class that is visible in other compilation units captures external capabilities. This is to support separate compilation where we need to know the capture set of `C(...)` without analyzing the internals of `C`.

If `C` extends `Capability` then we always add an `any` to the capture set of `new C`.

```scala
class C extends SharedCapability
val c = C() // `c` has type `C^`
```

An `any` also gets added if the class has fields that capture `any`:

```scala
class C:
  val x: D^ = D()
val c = C() // `c` has type `C^`
```

If a class `C` with fields that capture `any` is visible in other compilation units,
it must extend `Capability`. This makes sure we add the proper capture set to `new C`
under separate compilation without having to scan its fields.

## Captures due to Class Initialization

The previous section described what capabilities get captured by the value of a class instance creation expression. But this is not the only relevant capture set linked with `new`. It's also important to know which capabilities are accessed when a class is initialized.

For example, consider:
```scala
class D():
  val str: String =
    out.println("str was initialized")
    "abc"
```
Here, the initialization of `D` accesses the capability `out`. Therefore, the function value `() => D()` has type `() ->{out} D`.

The capabilities accessed during initialization of a class can be declared in the class with a `uses` clause, where each accessed capability is followed by `initially`, like this:

```scala
class D() uses out initially:
  val str: String =
    out.println("str was initialized")
    "abc"
```
If a class uses a capability initially in its constructor and also retains it for further
use in the created instance, the capability appears twice in the `uses` clause, once with `initially`
and once without.

```scala
class D() uses out initially, out:
  val str: String =
    out.println("str was initialized")
    "abc"
  def print() = out.println(str)
```
A `uses` clause must be given if a class that is visible in other compilation units accesses capabilities during initialization. Like for regular `uses` clauses, this is to support separate compilation where we need to know the use set of a class instance creation without analyzing the internals of the class.

**Syntax**

A `uses` clause comes after `extends` and `derives` clauses.

```
InheritClauses    ::=  [‘extends’ ConstrApps]
                       [‘derives’ QualId {‘,’ QualId}]
                       [‘uses’ UseRef {‘,’ UseRef}]
UseRef            ::=  CaptureRef [‘initially’]
```

