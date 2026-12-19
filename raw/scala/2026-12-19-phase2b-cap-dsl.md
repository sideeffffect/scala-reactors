# Phase 2b: split views, `par`, level-parallel assembly, mutations, freeze: probes and findings

> Source: first-hand compile experiments and implementation on scala-reactors, Scala 3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY, Mill 1.4.0, session log; upstream search with `gh search issues/prs --repo scala/scala3` (read only)
> Collected: 2026-12-19
> Published: 2026-12-19

Phase 2b of the capability redesign, in `modules/core/src/reactors/cap/` and the engine. Probes
were compiled with a standalone harness (`java -cp <nightly classpath> dotty.tools.dotc.Main
-experimental`), files `b1`–`b12`, `f2`–`f7` in the session scratchpad. Minimal repros are below.

## Probe results (B)

- **b2, `par` signature.** `def par(r1: Reaction[?, ?]^, r2: Reaction[?, ?]^): Unit` with
  `Reaction[C, U]^{C}` results: two reactions that write one port are rejected ("The two sets
  overlap at {R.this.x}"); two `.rd` users of one element are accepted; a write and a `.rd` of one
  element are rejected.
- **b4, split views.** `consume def split2(): (El^, El^)` and a split class with `val c0`, `val c1`
  work; tuple destructuring of the result works. `all` as a `val` of type `Multi^{c0, c1}`
  (made with `unsafeAssumePure`) interferes with `c0` and `c1` in `par`.
- **b6, b7, b9, b10, b10x, generic bank.** `Bank[R <: Reactor]` with a selector `R => Port` fails
  in every form (F6). Chosen: a non-generic `Bank` and a `transparent inline` selector macro
  (`BankSelect` in `Meta.scala`) that turns `ws.inputs[Worker](_.in)` into
  `ws.inputsNamed[Int]("Worker", "in")`.
- **b11, b12, mutations.** `Mut.create(name, r: R^): R^{r}` gives a fresh child; `Mut.delete(consume
  r: Reactor^)` consumes a local; a later use is "Illegal access to w.in.rd, which was passed as a
  consume parameter to method delete". A field cannot be consumed from a body (F3): `deleteChild`.
- **Freeze.** `Program.of(consume main: Reactor^)`: a second `Program.of(main)` or `main.x` later
  is "Illegal access to (main : R^), which was passed as a consume parameter to method of".

## Compiler findings of phase 2b (nightly 2026-12-18)

### F1: separation errors are not reported when capture checking reports an error

Seen in every compile-fail snippet with two misuses: only the capture error comes. Separation
checking runs after capture checking and only on a clean tree. Workaround: one misuse per
compile-fail snippet. Probably by design (a later phase).
Upstream: no upstream issue found (searched: "separation checking not reported", "separation
checking skipped errors").

### F2: an explicit capture-set type argument gives a spurious "hidden by the previous definition"

```scala
import language.experimental.captureChecking
import language.experimental.separationChecking
import caps.*

class El extends Mutable:
  def get: Int = 1
  update def set(v: Int): Unit = ()

def make[C^](body: () ->{C} Unit): Unit = ()

def f(): Unit =
  val x: El^ = El()
  val a: El^ = El()
  make[{a.rd, x}](() => x.set(a.get))
  // Separation failure: Illegal access to {`any` of value a} which is hidden by the previous
  // definition of value a with type El^.
```

Same in a class body. Workaround: the builder accumulates the set (`reaction(a).effects(x)`), never
an explicit `[{...}]`.
Upstream: [scala/scala3#26586](https://github.com/scala/scala3/issues/26586) "CC: Spurious
separation failure involving capset parameters", **open** (same message, capset argument `{r}`).

### F3: a field cannot be consumed in a class body or a lambda

```scala
class Buf extends Mutable:
  consume def split(): (Buf^, Buf^) = (Buf(), Buf())

class R:
  val b: Buf^ = Buf()
  val (l, r) = b.split()
  // Separation failure: call prefix of consume method split refers to enclosing instance of
  // class class R. The access must be in a consume method to allow this.
```

Also for a field passed to a `consume` parameter (`m.split2()` of a field `m`; `Mut.delete(old)`
of a child field). Workarounds: split at creation (`multiOutput[Int](3).split3()`), so the
whole multiport is never a field; `Mut.deleteChild(r)` (no consume, run-time check) for fields.
Upstream: related [scala/scala3#26665](https://github.com/scala/scala3/issues/26665) "CC: Allow
consume methods to consume values defined outside of scope", **open** (same restriction for
non-local values); [#27522](https://github.com/scala/scala3/issues/27522) "Lambda allows consuming
this in a non-consume method", closed (the reverse hole, fixed).

### F4: a non-path argument to a capture-dependent builder loses interference

```scala
class El extends Mutable:
  update def set(v: Int): Unit = ()
final class Two(val c0: El^, val c1: El^) extends Mutable:
  def all: El^{c0, c1} = unsafe.unsafeAssumePure(El())
final class Rx[C^](val run: () ->{C} Unit)
final class B[C^]:
  def eff(e: El^): B[{C, e}] = B()
  def apply(body: () ->{C} Unit): Rx[C]^{C} = Rx[C](body)
def par(r1: Rx[?]^, r2: Rx[?]^): Unit = ()

class Host extends Mutable:
  val a: El^ = El()
  def b(t: El^): B[{t.rd}] = B()
  val v: Two^ = Two(El(), El())
  par(b(a).eff(v.c0)(() => v.c0.set(1)), b(a).eff(v.all)(() => ()))  // no error; expected overlap at v.c0
  val w = v.all
  par(b(a).eff(v.c0)(() => v.c0.set(1)), b(a).eff(w)(() => ()))      // error, as expected
```

Workaround: `all` is a `val` of the split class (a path), not a `def`.
Upstream: no matching issue found (searched: "separation argument not a path", "separation path",
"separation"); related open [#27331](https://github.com/scala/scala3/issues/27331) "CC: Separation
of capture set parameters is not checked when they are instantiated".

### F5: one field of two instances overlaps (the field root is per class)

```scala
class El extends Mutable:
  update def set(v: Int): Unit = ()
class Node extends Mutable:
  val in: El^ = El()
def two(a: El^, b: El^): Unit = ()

def test(): Unit =
  val w0 = Node()
  val w1 = Node()
  two(w0.in, w1.in)   // error: overlap at {`any` of value in}
```

Conservative (a false positive). Effect: `par` over reactions that write `w0.in` and `w1.in`
of two children is rejected. Workaround: bank views and split views (fresh per channel) for
parallel writers into children; without `par` the assembly still puts such reactions on one
level when their footprints are disjoint.
Upstream: no matching issue found (searched: "separation checking fields different instances",
"class field fresh capability instances", "separation checking false positive fields",
"separation instance").

### F6: a `Mutable` class as a type argument becomes read-only (`R^{any.rd}`)

```scala
class El extends Mutable:
  update def set(v: Int): Unit = ()
class Node extends Mutable:
  val in: El^ = El()
final class Bank[R <: Node](val n: Int) extends Mutable:
  def ports(f: R => El^): Int = n

class Host extends Mutable:
  def bank[R <: Node](n: Int)(make: Int => R^): Bank[R]^ = Bank[R](n)
  val ws = bank[Node](2)(i => Node())
  val p = ws.ports(_.in)
  // Found: El^{_$1.in.rd}  Required: El^{any}
  // with f: R^ => El^ : Required (Node^{any².rd, any³.rd})^{any} => El^²
```

Extends the phase 2a limit Q7 (a capability type argument gets a fresh root). Workaround: a
non-generic `Bank` and a macro selector that emits the field name.
Upstream: [scala/scala3#22613](https://github.com/scala/scala3/issues/22613) "Things to do for
separation checking", **open**, item "Separation checking for type variables. Clarify what the
rules should be." (unchecked). No specific issue found (searched: "Mutable type argument
read-only", "stateful type argument", "read-only capture set type parameter", "cannot subsume a
read-only capture set").

### F7: a second `consume def` that passes `this` on is "hidden by the previous definition"

```scala
class Holder(w: Buf^) extends Mutable
class Buf extends Mutable:
  consume def a(): Holder^ = Holder(this)
  consume def b(): Holder^ = Holder(this)
  // Separation failure: Illegal access to {Buf.this} which is hidden by the previous definition
  // of method a with result type Holder^.
```

Workaround: extension methods with a `consume` parameter (`extension [T](consume m:
Multiport[T]^) def split2()`, `split3`, `split4`) compile.
Upstream: [scala/scala3#27533](https://github.com/scala/scala3/issues/27533) "Spurious and
order-dependent consume error for consumable class members", **open** (same mechanism: a
`consume def` hides a member for later definitions).

## Engine results

- Assembly: intra-reactor order edges are dropped between two "plain" reactions (static, declared
  state, no mutation/throws/deadline/physical) whose footprints are disjoint, or between members of
  one `par` group. `proveLevelsSeparate` then checks each level: no two reactions of a level write
  one resource or write what the other reads (else an internal `AssemblyError`).
- Mutation rule of the core: an own output as a connection destination must be a declared effect,
  and then it has two sources (the effect and the connection): "port main.got has 2 sources". The
  test program connects into a child (`relay.in`) instead.
- `RunResult.valuesOf` records only writes by reactions; a value that only crosses a connection
  into an output port of the top reactor does not appear.
- Perf smoke (16 cores, fast mode, `Quad(2_000_000)`: 4 independent reactions on one level, 201
  tags): typelevel workers=1 2553/2550/2543 ms, workers=4 662/654/655 ms; zio workers=1
  2543/2529/2532 ms, workers=4 651/668/643 ms. Speed-up 3.9x. Command: a temporary munit test in
  `crosscheck` that runs `Runtime.run(Program.of(Quad(2_000_000)).root, RunConfig(fast = true,
  timeout = Some(200.ms), workers = w))` three times after one warm-up.
- `LevelPoolSuite` "trivial levels stay on the calling thread" failed once under full-suite load
  (timing assertion), passed 3/3 alone.
