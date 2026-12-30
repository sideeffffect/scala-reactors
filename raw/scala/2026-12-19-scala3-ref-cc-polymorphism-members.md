# Scala 3 Reference: Capability Polymorphism (rest of page: inference, collections, mutable objects, capability members)

> Source: https://github.com/scala/scala3/blob/main/docs/_docs/reference/experimental/capture-checking/polymorphism.md (rendered: https://docs.scala-lang.org/scala3/reference/experimental/capture-checking/polymorphism.html)
> Collected: 2026-12-19
> Published: Unknown (scala/scala3 main; last docs commit 9579fa0, 2026-12-17)

Verbatim excerpts. Hidden doc-test setup blocks (`sc-hidden`, `//{ ... //}`) are removed; fence tags are normalized to `scala`. The first part of the page (Introduction, Implicit Polymorphism, Explicit Polymorphism, Under the hood) is already in `2026-12-07-scala3-ref-cc-howto-polymorphism-scoped.md`; this file holds the rest, from "Instantiation and inference" to the end.

#### Instantiation and inference
Capture-set variables are inferred in the same way as ordinary type variables.
They can also be instantiated explicitly with capture-set literals or other
capture-set variables:
```scala

def listener(a: Async): Listener^{a} = ???

def test1[X^](async1: Async, others: List[Async^{X}]) =
  val src = Source[{async1, X}]
  src.register(listener(async1))
  others.map(x => listener(x)).foreach(src.register)
  val ls: Set[Listener^{async1, X}] = src.allListeners
```
Here, `src` accepts listeners that may capture either the specific capability `async1` or any element of
others. The resulting `allListeners` method reflects this relationship.

#### Transforming collections
A typical use of explicit capture parameters arises when transforming collections of capturing
values, such as `Future`s. In these cases, the API must guarantee that whatever capabilities are
captured by the elements of the input collection are also captured by the elements of the output.

The following example takes an unordered `Set` of futures and produces a `Stream` that yields their
results in the order in which the futures complete. Using an explicit capture variable `C^`, the
signature expresses that the cumulative capture set of the input futures is preserved in the
resulting stream:
```scala
def collect[T, C^](fs: Set[Future[T]^{C}])(using Async^): Stream[Future[T]^{C}] =
  val channel = Channel()
  fs.forEach.(_.onComplete(v => channel.send(v)))
  Stream.of(channel)
```

#### Tracking the evolution of mutable objects
A common use case for explicit capture parameters is when a mutable object’s reachable capabilities
_grow_ due to mutation. For example, concatenating effectful iterators:
```scala
class ConcatIterator[A, C^](var iterators: mutable.ListBuffer[IterableOnce[A]^{C}]):
  def concat(it: IterableOnce[A]^): ConcatIterator[A, {C, it}]^{this, it} =
    iterators += it                              //          ^
    this                                         // track contents of `it` in the result
```
In such cases, the type system must ensure that any existing aliases of the iterator become invalid
after mutation. This is handled by [mutation tracking](mutability.md) and [separation tracking](separation-checking.md), which are currently under development.

## Shall I Be Implicit or Explicit?

Implicit capability polymorphism is intended to cover the most common use cases.
It integrates smoothly with existing functional programming idioms and was expressive enough to
retrofit the Scala standard collections library to capture checking with minimal changes.

Explicit capability polymorphism is introduced only when the capture relationships of an API must be
stated directly in its signature. At this point, we have seen several examples where doing so improves
clarity: naming a capture set explicitly, preserving the captures of a collection, or describing how
mutation changes the captures of an object.

The drawback of explicit polymorphism is additional syntactic overhead. Capture parameters can make
signatures more verbose, especially in APIs that combine several related capture sets.

**Recommendation:** Prefer implicit polymorphism by default.
Introduce explicit capture parameters only when the intended capture relationships cannot be expressed
implicitly or would otherwise be unclear.

## Capability Members

Capture parameters can also be introduced as *capability members*, in the same way that type
parameters can be replaced with type members. The earlier example
```scala
class Source[X^]:
  private var listeners: Set[Listener^{X}] = Set.empty
```
can be written instead as:
```scala
class Source:
  type X^
  private var listeners: Set[Listener^{this.X}] = Set.empty

  def register(l: Listener^{this.X]): Unit =
    listeners += l

  def allListeners: Set[Listener^{this.X}] = listeners
```
A capability member behaves like a path-dependent capture-set variable. It may appear in capture
annotations using paths such as `{this.X}`.

Capability members can also have capture-set bounds, restricting which capabilities they may contain:
```scala
trait Reactor:
  type Cap^ <: {caps.any}
  def onEvent(h: Event ->{this.Cap} Unit): Unit
```
Each implementation of Reactor may refine `Cap^` to a more specific capture set:
```scala
trait GUIReactor extends Reactor:
  type Cap^ <: {ui, log}
```
Here, `GUIReactor` specifies that event handlers may capture only `ui`, `log`, or a subset thereof.
The `onEvent` method expresses this via the path-dependent capture set `{this.Cap}`.

Capability members are useful when capture information should be tied to object identity or form part
of an abstract interface, instead of being expressed through explicit capture parameters.

**Advanced uses:** We discuss more advanced use cases for capability members [here](advanced.md).
