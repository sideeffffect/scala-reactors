# Scala 3 nightly compiler: probes of the 3.10.1 capture-checking limits

> Source: first-hand compile experiments on scala-reactors (Scala 3.10.1 vs 3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY, Mill 1.4.0), session log
> Collected: 2026-12-19
> Published: 2026-12-19

Question: does the latest nightly compiler remove the limits that `capports` and the
separation-checked engine hit on 3.10.1? Evidence only, no design work.

## N1. Versions

- Nightly: `curl -s https://repo.scala-lang.org/artifactory/maven-nightlies/org/scala-lang/scala3-compiler_3/maven-metadata.xml`
  gives `<latest>3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY</latest>` (lastUpdated 20261219041345).
- Maven Central: newest is `3.10.2-RC3` (not probed).
- Since 3.10.1 (released 2026-11-11) the cc reference got: "Properly implement update classes"
  (2026-11-09; nested classes of a `Stateful` class are read-only unless `update class`, and the
  new `uses` clause), "Don't check updates of arrays in @untrackedCaptures fields" (2026-12-16).

## N2. Whole project on the nightly

Branch `cc/nightly-probes` (from `docs/safe-scala-capture-checking-research` at eda1e88).
`build.mill`: `Versions.scala = "3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY"`, and
`https://repo.scala-lang.org/artifactory/maven-nightlies/` added to `Common.repositories`.

```sh
./mill clean && ./mill -k __.compile      # 1 FAILED: core.compile, 88 errors, 22 s
./mill -k __.test                         # 1 FAILED: core.compile; no test suite ran
```

Mill prints only the first 10 errors. All 88, by the nightly compiler directly (coursier):

```sh
cs launch -r https://repo.scala-lang.org/artifactory/maven-nightlies \
  org.scala-lang:scala3-compiler_3:$V -M dotty.tools.dotc.Main -- \
  -classpath "$(cs fetch -r ... org.scala-lang:scala3-library_3:$V --classpath)" -d out \
  -color:never -deprecation -feature -unchecked -Wunused:all -language:strictEquality \
  -experimental $(find modules/core/src -name '*.scala')
```

All errors are in `Engine.scala` (86) and `Model.scala` (2), the separation-checked or
capture-checked files. No new warning. Classes:

| # | Count | Class | Example |
|---|-------|-------|---------|
| 1 | 46 | Inner class of a `Mutable` class is now read-only toward its owner (update classes) | `Engine.scala:1582` in `Scheduler.Ctx` (a `SharedCapability`): "Reference `Scheduler.this.rd` is not included in the allowed capture set {any, any²} of the self type of class Ctx" |
| 2 | 11 | Same, for `HandlerCtx` and a local method | `Engine.scala:1451` `def startTime = Scheduler.this.startTime`: "Reference `Scheduler.this.rd` is not included in the allowed capture set 's3 of the enclosing class HandlerCtx" |
| 3 | 16 | Array field written in a plain `private def` (no `update`), which 3.10.1 accepted | `Engine.scala:1205` `lastTag(aid) = priorTag(aid)` in `private def scheduleAction` (inside a `foreach` lambda): "Cannot call update method update of Array[Option[Tag]]^{Scheduler.this.rd} since its capture set {Scheduler.this.rd} is read-only"; also `Engine.scala:1524` `portVal(pid) = v` in `private def setPort` |
| 4 | 10 | Array with a `.rd` capture passed where a pure `Array` is expected (`toVector`, `filterNot(done)`, `forall(done)`) | `Engine.scala:304` `m.toVector`: "Found: Array[Option[Duration^{}]]^{m.rd} Required: Array[Option[Duration^'s1]]" |
| 5 | 3 | Lambda capturing `this.rd` passed to a pure function parameter | `Engine.scala:1849` `.sortBy(order)`: "Found: (rid: Int) ->{Scheduler.this.Priority.rd} (Long, Int)^'s5 Required: Int -> (Long, Int)^'s6" |
| 6 | 2 | `CanThrow` context function captures its context | `Model.scala:618` `Throwing.run(body, ...)`: "Found: (erased x$1: CanThrow[X]^) ?->{contextual$4} Unit Required: (erased x$1²: CanThrow[X]^) ?-> Unit" |

Every module that depends on `core` (all but `lfsyntax`, `lfparser-typelevel`, `lfparser-zio`)
was skipped. Those three compile. `lfsyntax.test` has no suites; so 0 tests ran, 0 passed,
0 failed.

## N3. Probe set

Files in `modules/capports/probes/` (not a Mill source folder): `Prelude.scala` (a minimal copy of
the `capports` design: `Ctx`, `Port extends Mutable`, `Builder[C^]`, `CapReactor`, plus core-style
message ports `MPort`/`MReactor`) and one file per probe. `run.sh <version> <probe>` compiles the
prelude, then the probe against it in a separate run, with `-experimental -color:never`.

```sh
PROBE_OUT=<scratch dir> modules/capports/probes/run.sh 3.10.1 A1_own_method.scala
PROBE_OUT=<scratch dir> modules/capports/probes/run.sh 3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY A1_own_method.scala
```

Gotcha (both versions): with the prelude and the probe in **one** run (scala-cli, both files),
each `reaction(a).effects(x)(...)` in a constructor also reports "Reference `C` is not included
in the allowed capture set {} of the enclosing constructor R ... uses C initially". With separate
runs (as Mill compiles a module and its users) it does not. `A0_baseline.scala` gives the
expected single error on both: "Reference `R.this.y` is not included in the allowed capture set
{R.this.a.rd, R.this.local, R.this.x}".

## N4. (a) A body calls a method of its own reactor

| Probe | Code | 3.10.1 | Nightly |
|-------|------|--------|---------|
| A1 | `def twice(v: Int): Int`; body `x.set(twice(a.get))` | error | error, same: "Reference `R.this.rd` is not included in the allowed capture set {R.this.a.rd, R.this.local, R.this.x}" |
| A2 | self type `this: R^{local} =>` | error | error: "Reference `any` is not included in the allowed capture set {R.this.local} of the self type of class R" (the port fields capture fresh `any`) |
| A3 | `inline def twice` | **compiles** | **error** (regression): "Reference `R.this.rd` is not included ..." |
| A4 | `val twice: Int -> Int = v => v * 2` | compiles | compiles |
| A5a | `class Helpers { def twice }`; `val h: Helpers = Helpers()`; `h.twice(...)` | compiles | compiles |
| A5b | nested `object helpers { def thrice }` | error | error: "Reference `R.this.rd` ..." |
| A6 | `def doubled(using Ctx): Int = a.get * 2` (uses only a declared port) | error | error: "Reference `R.this.rd` ..." (a call is charged `this.rd`, not the method's use set) |

The nightly docs list no method-level `uses` clause; `uses` is for classes only.

## N5. (b) Bank member ports

`B1_bank_member.scala`: `val ws: Vector[Worker^]`, `reaction(go).effects(ws(0).in)(ws(0).in.set(go.get))`.
Both versions: "Reference `any` is not included in the allowed capture set {Top.this.go.rd,
Top.this.local, any²?} ... where: any is a root capability classified as Unscoped in the type of
value ws". Unchanged. Through a `val w0: Worker^ = ws(0)`, `effects(w0.in)(w0.in.set(...))`
compiles on both, and an undeclared `ws(1).in` is rejected (same vague `any` message).

## N6. (c) Lambdas over read-only `Mutable` values

`C2_lambda_readonly_field.scala` (separation checking; `private var runs: Vector[Sched2]`,
`link: Option[Sched2]`, `Sched2.peek` read-only):

- 3.10.1: `runs.map(_.peek)`, `runs.foreach(s => ...)`, `link.map(_.peek)` each fail: "Found:
  (_$1: Sched2^{any.rd}) ->{any.rd} Int Required: Sched2^{any.rd} => Int ... {any.rd} of
  parameter _$1 is an exclusive capture set of the stateful type ..., it cannot subsume a
  read-only capture set".
- Nightly: **compiles** (all three lambdas and the `while` loop).

`C3_store_readonly_param.scala` (`update def attach(rs: Vector[Sched3]): Unit = runs = rs`):
both versions "Local any in the type of parameter rs leaks into capture scope of method attach.
You could try to abstract the capability in a capset variable." Unchanged; the E78 capset-variable
workaround is still needed.

`C1_lambda_readonly.scala` (the field initialised from a constructor parameter `init`): the
nightly reports "Local any in the type of value init leaks into capture scope of class Coord" at
each use of `runs`, the `while` loop included; 3.10.1 reports only the lambda errors.

`FederateLink.scala` itself was not retried: it needs `core`, which does not compile on the
nightly (N2).

## N7. (d) Mutable message ports (core-DSL style, separation checking)

| Probe | Code | 3.10.1 | Nightly |
|-------|------|--------|---------|
| D1a | `val in = mport[Array[Int]]` (inferred) | error: "value in needs an explicit type ... Inferred type: MPort[Array[Int]^{any.rd}] Externally visible type: MPort[Array[Int]]" | same |
| D2b | pure body `got.set(in.get(0))` | error: "Found: (MCtx) ?->{any.rd} Unit Required: (MCtx) ?-> Unit" | same |
| D3c | `val a = Array(1, 2); out.set(a); a(0) = 9` | compiles (not checked) | compiles (not checked) |
| D3e | `out.give(a); a(0) = 9` | "Separation failure: Illegal access to (a : Array[Int]^), which was passed as a consume parameter to method give" | same |
| D1d | `in.get(0) = 1` | "Found: ... ?->{any.rd} Unit Required: ... ?-> Unit" | clearer: "Cannot call update method update of Array[Int]^{any.rd} since its capture set {any.rd} of value in is read-only" |

## N8. (e) Inferred capture-set parameters

`E1_inferred_capsets.scala`: `def r2[T^, E^](t: Port[?]^{T}, e: Port[?]^{E})(body: Ctx ?->{T, E} Unit)`
and a `List` variant with `<: {caps.any.only[caps.Unscoped]}` bounds. `r2(a, x)(y.set(a.get))`
and `rL(List(a), List(x))(y.set(a.get))` **compile on both** (the sets widen to the body; unsound
as a declaration). With explicit arguments `r2[{a.rd}, {x}](a, x)(...)` both reject `y`.

## N9. Verdicts

| Limit | Nightly verdict |
|-------|-----------------|
| (a) own pure method in a body | still broken; `inline def` workaround of 3.10.1 is gone; pure `val` function or a field of a helper class works |
| (b) bank member ports | still broken (vague `any`); `val` alias per member works |
| (c) lambdas over read-only `Mutable` | **fixed**; storing a read-only parameter still needs a capset variable |
| (d) explicit field types, element read in pure body, `set` unchecked | all three still as on 3.10.1; one message clearer |
| (e) inferred capture-set parameters | still widen (unsound); explicit arguments needed |
| engine (`core`) | does not compile: 88 errors, mostly from update classes (inner classes and lambdas of `Mutable` classes are read-only) |
