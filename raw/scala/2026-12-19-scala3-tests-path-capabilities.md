# Scala 3 compiler tests: path capabilities in capture sets (`{a.m}`, `{c.readOnly}`, `{x.f}`)

> Source: https://github.com/scala/scala3/tree/main/tests/neg-custom-args/captures (path-simple.scala, path-connection.scala, path-prefix.scala)
> Collected: 2026-12-19
> Published: Unknown (last commits: path-simple 305cb9c and path-connection 57dd030 on 2024-10-27; path-prefix 91a6779 on 2026-03-22)

Verbatim test sources from scala/scala3 main. These are negative tests: lines marked `// error` must fail, all other lines must compile. They show that a capture set may name a path to a field (`a.m`, `c.readOnly`, `a.b.f`), not only a variable. The reference pages state the related monotonicity rule (`{this}` covers `{this.f}`) in `basics.md`.

## path-simple.scala

```scala
class A:
  val m: A^ = ???
  val self: this.type = this

case class C(ca: A^)

def test1(a: A^, b: A^) =
  val c1: A^{a} = a.m
  val c2: A^{a.m} = a.m
  val c3: A^{b} = a.m // error

  val d1: A^{a} = a.self
  val d2: A^{a.self} = a.self
  val d3: A^{a.self} = a

  val e1: A^{a.m} = a.self.m
  val e2: A^{a.self.m} = a.self.m
  val e3: A^{a.self.m} = a.m

def test2(a: A^) =
  val b: a.type = a
  val c1: C^{a} = new C(a)
  val c2: C^{a} = new C(a.m)
  val c3: C^{a.m} = new C(a.m)
  val c4: C^{b} = new C(a)
  val c5: C^{a} = new C(b)
```

## path-connection.scala

```scala
import language.experimental.modularity

trait Reader:
  def read(): String

trait Sender:
  def send(msg: String): Unit

class Connection extends Reader, Sender:
  def read() = "hello"
  def send(msg: String) = ()

  val readOnly: Reader^ = new Reader:
    def read() = Connection.this.read()

class ReaderProxy(tracked val r: Reader^) extends Reader:
  def read() = "(Proxy)" + r.read()

class SenderProxy(tracked val s: Sender^) extends Sender:
  def send(msg: String) = s.send("(Proxy) " + msg)

// TODO: We have to put `c` in the different argument list to make it work.
// See the comments in `integrateRT`.
def testConnection(c: Connection^)(
    handle1: Reader^{c.readOnly} => String,
    handle2: Sender^{c} => Unit,
    handle3: Reader^{c} => String,
    ) =
  val m1 = c.read()
  c.send("hello")

  val m2 = c.readOnly.read()

  val m3a = handle1(c.readOnly)
  val m3b = handle3(c.readOnly)

  val m4a = handle1(c) // error
  val m4b = handle3(c)

  val m5a = handle1(new ReaderProxy(c.readOnly))
  val m5b = handle3(new ReaderProxy(c.readOnly))

  val m6a = handle1(new ReaderProxy(c)) // error
  val m6b = handle3(new ReaderProxy(c))

  handle2(c)

  handle2(new SenderProxy(c))
```

## path-prefix.scala

```scala
import language.experimental.modularity
import language.experimental.captureChecking
import caps.ExclusiveCapability

class F:
  val f: AnyRef^ = ???

case class B(tracked val a: A) extends F, ExclusiveCapability

class A extends F, ExclusiveCapability:
  val b: B { val a: A.this.type } = B(this)

def test(a: A) =
  val x: a.b.type = a.b
  val y: x.a.type = x.a
  // x and y are two distinct singleton types with following properties:
  // x =:= a.b
  // y =:= x.a =:= a.b.a =:= a

  val cx: AnyRef^{x} = ???
  val cy: AnyRef^{y} = ???
  val caf: AnyRef^{a.f} = ???
  val cabf: AnyRef^{a.b.f} = ???
  val cxf: AnyRef^{x.f} = ???
  val cyf: AnyRef^{y.f} = ???

  // x and y subsume to each other:
  // * {x} <:< {y}: the underlying singleton of y is x.a,
  //   and the underlying singleton of x.a is a,
  //   which is a prefix for the underlying type of x (a.b),
  //   hence {x} <:< {y};
  // * {y} <:< {x}: by underlying singleton of y is x.a, whose prefix is x.
  // Hence, {x} =:= {y}.
  val x2y: AnyRef^{y} = cx
  val y2x: AnyRef^{x} = cy

  val yf2af: AnyRef^{a.f} = cyf
  val af2yf: AnyRef^{y.f} = caf
  val xf2abf: AnyRef^{a.b.f} = cxf
  val abf2xf: AnyRef^{x.f} = cabf

  // Since `x !=:= y`, {x.f} !=:= {y.f}
  val yf2xf: AnyRef^{x.f} = cyf // error
  val xf2yf: AnyRef^{y.f} = cxf // error

```
