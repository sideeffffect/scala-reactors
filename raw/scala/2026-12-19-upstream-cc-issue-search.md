# Upstream search for the capture-checking bugs and gaps of phases 1 and 2a

> Source: first-hand compile runs (cs launch of scala3-compiler_3, `-experimental -color:never`) and read-only searches of https://github.com/scala/scala3 issues and PRs (`gh search issues/prs`, `gh issue view`, `gh pr view`); sbt/zinc for the tooling item
> Collected: 2026-12-19
> Published: 2026-12-19

Scope: the compiler limits recorded in `2026-12-19-nightly-port-of-core.md` (P7, P8),
`2026-12-19-phase2a-cap-dsl.md` (Q1–Q8, by-name block) and `2026-12-19-nightly-compiler-probes.md`
(N4–N6). Phase 2b findings F1–F7 have their own upstream search in `2026-12-19-phase2b-cap-dsl.md`.
Nothing was filed or commented upstream (owner decision 2026-12-19: document only).

## Versions and results (errors per probe file)

Compile command (one probe per run):

```sh
R=https://repo.scala-lang.org/artifactory/maven-nightlies
CP=$(cs fetch -r $R org.scala-lang:scala3-library_3:$V --classpath)
cs launch -r $R org.scala-lang:scala3-compiler_3:$V -M dotty.tools.dotc.Main -- \
  -classpath "$CP" -d out -color:never -experimental Probe.scala
```

Re-run by the parent session on 3.10.1 and the pinned nightly:

| Probe | 3.10.1 | 3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY | Meaning |
|-------|--------|------------------------------------------|---------|
| Q6 | 1 error (escape rejected) | 0 errors (escape accepted) | soundness regression |
| P7a | 0 | 1 | regression (probably intended, see below) |
| P7b | 1 | 1 | unchanged limit |
| P8 | 1 | 1 | unchanged limit |
| I10 | 0 | 1 | regression |
| I10b | 1 | 3 | regression, block differs from lambda |
| A3 | 1 (A1 line only) | 2 (A1 and A3 lines) | A3 regression, intended |

Bisect by nightly date (search agent, same command): Q6 is accepted from 3.10.2-RC3 and the
2026-11-19 nightly on; P7a fails first in the 2026-12-14 nightly (12-10 compiles); A3 and I10
compile on 12-14 and fail on 12-18.

## Probe sources

### Q6

```scala
import language.experimental.captureChecking
trait Ctx extends caps.SharedCapability:
  def tag: Int = 1
trait Io extends caps.SharedCapability
var saved: () -> Int = () => 0
def f4(body: (Ctx & Io) ?-> Unit) = ()
def t4 = f4 { val c = summon[Ctx]; saved = () => c.tag }
```

### P7a

```scala
import language.experimental.captureChecking
import language.experimental.saferExceptions
trait Ctx[-E] extends caps.SharedCapability
def use(using Ctx[Int]): Unit = ()
def r2(body: Ctx[Int] ?-> CanThrow[Nothing] ?-> Unit) = ()
def t2 = r2 { use }
```

### P7b

```scala
import language.experimental.captureChecking
trait C extends caps.SharedCapability
def g(body: C ?-> String ?-> Unit): C ?-> String ?-> Unit = body
```

### P7fix

```scala
import language.experimental.captureChecking
import language.experimental.saferExceptions
trait Ctx[-E] extends caps.SharedCapability
def use(using Ctx[Int]): Unit = ()
def r2(body: (c: Ctx[Int]) ?-> CanThrow[Nothing] ?->{c} Unit) = ()
def t2 = r2 { use }
trait C extends caps.SharedCapability
def g(body: (c: C) ?-> String ?->{c} Unit): (c: C) ?-> String ?->{c} Unit = body
```

### P8

```scala
import language.experimental.captureChecking
sealed trait Clock
final class L extends Clock
final class P extends Clock
trait Ctx[-E] extends caps.SharedCapability
trait PCtx[-E] extends Ctx[E]
type CtxOf[K <: Clock, -E] = K match
  case P => PCtx[E]
  case L => Ctx[E]
class B[E, K <: Clock]:
  def a4(body: CtxOf[K, E] ?-> Unit): Unit = ()
def t = B[Nothing, L]().a4 { () }
def r(body: CtxOf[L, Int] ?-> Unit): Unit = ()
def t2 = r { () }
```

### I10

```scala
import language.experimental.captureChecking
import caps.*
class Port extends Mutable:
  var v = 0
  update def set(x: Int): Unit = v = x
class R extends Mutable:
  val x: Port^ = Port()
  def block(body: => Unit): Unit = body
  x.set(1)
  block { x.set(2) }
```

### I10b

```scala
import language.experimental.captureChecking
import caps.*
class Port extends Mutable:
  var v = 0
  update def set(x: Int): Unit = v = x
def blockTop(body: => Unit): Unit = body
class R extends Mutable:
  val x: Port^ = Port()
  def blockF(f: () => Unit): Unit = f()
  update def blockU(body: => Unit): Unit = body
  blockF(() => x.set(2))
  blockU { x.set(3) }
  blockTop { x.set(4) }
  def m(): Unit = blockTop { x.set(5) }
```

### A3

```scala
import language.experimental.captureChecking
import caps.*
class Port extends Mutable:
  var v = 0
  def get: Int = v
  update def set(x: Int): Unit = v = x
def run[C^](body: () ->{C} Unit): Unit = ()
class R extends Mutable:
  val a: Port^ = Port()
  val x: Port^ = Port()
  inline def twice(v: Int): Int = v * 2
  def plain(v: Int): Int = v * 2
  run[{a.rd, x}](() => x.set(twice(a.get)))   // A3
  run[{a.rd, x}](() => x.set(plain(a.get)))   // A1
```

## Upstream matches

| # | Item | Upstream | State (2026-12-19) | Match | Note |
|---|------|----------|--------------------|-------|------|
| 1 | P7a curried context literal | https://github.com/scala/scala3/pull/27775 | merged 2026-12-10 | related (suspect cause) | "Fix unsound type comparison between polymorphic types": capture sets of refined function types are now compared; an erased function type is one. 3.10.1 probably accepted P7a unsoundly. |
| 2 | P7b curried context value | https://github.com/scala/scala3/issues/26679 | open (needs-sip) | exact | Correct type `(c: C) ?-> String ?->{c} Unit` (P7fix) gives "curried dependent context function type ... not yet supported". |
| 3 | P8 match-type context closure | https://github.com/scala/scala3/issues/27724, https://github.com/scala/scala3/issues/27145 | open / closed | related | No issue for a closure of an unreduced match type getting a fresh `any`. |
| 4 | Q6 intersection escape | https://github.com/scala/scala3/issues/27393 ("CC: Intersections of tracked types are pure"), https://github.com/scala/scala3/pull/27532 ("Two fixes for intersections of capturing types"), https://github.com/scala/scala3/pull/27541 ("Fix under-approximation of capture sets of intersections") | issue closed; PRs merged 2026-11-10, in 3.10.2-RC3 | related (probable cause) | No issue for the new escape. |
| 5 | Q7 capability type argument | https://github.com/scala/scala3/issues/27772, https://github.com/scala/scala3/issues/27861 | open | related | Not re-probed. |
| 6 | Q1–Q4 `uses` as classifiers / global objects | https://github.com/scala/scala3/issues/27332, https://github.com/scala/scala3/issues/27196, https://github.com/scala/scala3/issues/26544, https://github.com/scala/scala3/issues/27843, https://github.com/scala/scala3/pull/24857 | open; #24857 merged | related | No classifier for global capabilities yet; class-level `uses` by design. Not re-probed. |
| 7 | A3 inline helper | https://github.com/scala/scala3/pull/27643 ("Move up CC phases to after PostTyper") | merged 2026-12-14 | exact (cause) | Intended: inline calls are checked against their signature. Same gap as A1 now. |
| 8 | A1/A6 own-method call charged `this.rd` | https://github.com/scala/scala3/issues/21387 | open | related | By design (methods are read-only on the receiver); no method-level `uses` clause, no issue asks for one. |
| 9 | N5 `ws(i).in` not a path | https://github.com/scala/scala3/issues/22723 | open | related | `ws(i)` is a call, not a path. Vague "any ... Unscoped" message has no issue. Not re-probed. |
| 10 | By-name block sees `Mutable` fields read-only (I10, I10b) | none; suspects https://github.com/scala/scala3/pull/27643, https://github.com/scala/scala3/pull/27872 | — | none | Queries: `"is read-only"`, `"not an update method"`, `"update class"`, `by-name read-only Mutable`. |
| 11 | C3 stored read-only parameter leaks | https://github.com/scala/scala3/issues/23889, https://github.com/scala/scala3/issues/26584 | open | related | Probably by design (parameter `any` is method-local). Queries: `"leaks into capture scope"`, `capset variable parameter leaks`. Not re-probed. |
| 12 | Zinc misses inline-macro call sites; false enum errors | https://github.com/sbt/zinc/issues/1478, https://github.com/sbt/zinc/issues/1574 | open / closed | related | Enum `Array[...]^{any}` false errors: no issue (queries `incremental enum`, `capture checking` on sbt/zinc and com-lihaoyi/mill). |

Caveats: suspect PRs for items 1, 4 and 10 come from nightly date ranges, not a commit bisect.
