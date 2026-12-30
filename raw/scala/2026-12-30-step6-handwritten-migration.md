# Step 6: migration of the hand-written reactors to the typed builder: compiler notes

> Source: first-hand migration on scala-reactors (branch pr8-handwritten), Scala 3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY, Mill, session log; probes compiled with the nightly against the `core.test` classpath; upstream search with `gh search issues --repo scala/scala3` (read only)
> Collected: 2026-12-30
> Published: 2026-12-30

Step 6 of the functional capability layer moves every hand-written reactor (features steps,
core tests, literature-zio, bench, examples-common tests) to `Reaction[S].on(..).effects(..)`, in
files with `import language.experimental.captureChecking` and `import language.experimental.safe`.

## S6-1: `members` of a `Bank[R]` field has the field's root in `R`

```scala
final class Undeclared extends Stateless:
  val test: Bank[Cell] = Bank(2)(_ => Cell())
  override def reactions = Vector(
    Reaction[S].on(startup)((s, _) => (s, Effects.all(test.members.map(_.in := 1))))
  )
```

Error: `Found: (_$1: Cell^{}) ->'s4 Effects^{_$1.in}`, `Required: (Cell^{any})^{} => Effects^'s5`.
The class type argument `R` of the field type carries the field's own root (as S5-1 for a member
selector). Fix: an extension in the companion, `def views: Vector[R^{}]` (`Model.scala`); then
`test.views.map(m => m.in := 1)` type-checks and its effect is `m.in`.

## S6-2: what capture checking tracks on a pure view

Probe (`Cell` has `val in: Input[Int]`), all without a declared effect:

| Body | Result |
|------|--------|
| `test(0).in := 1` | compiles (not charged) |
| `test.views(0).in := 1` | compiles (not charged) |
| `test.views.map(m => m.in := 1)` | error: `Effects^{m.in}` is not in `{}` |
| `c.reactor.in := 1` | compiles (S5-3) |
| `val r = c.reactor; r.in := 1` | error (the local `r` is a path) |

So a selection on a named value (lambda parameter, local `val`) of a pure type is a tracked path;
a selection on a call or field result (`test(0)`, `c.reactor`) is not. Feature 011's compile-fail
scenario uses the tracked form; the run-time check stays for the other form.

A declared bank port and the member ports a body writes are related only through one value: keep
`val testIn: BankPorts[Int] = test.ports(_.in)` in a field, declare `.effects(testIn)`, write
`testIn.channels.map(_ := v)`. `.effects(test.ports(_.in))` with a body over `test.views` fails
(`Effects^{m.in}` is not in `{fresh}`).

## S6-3: type arguments of `foldLeft` and `collect` are inferred without the capture set

```scala
received(v).foldLeft((s, Effects.none)) { case ((s, e), m) => (s, e ++ (log := m.toString)) }
received(v).collect { case m if m.ok => out := m.id }  // then Effects.all(...)
```

The accumulator type is fixed from the first argument as `(S, Effects)` (pure), so the lambda's
`Effects^{log}` cannot flow into `{}`. Same for `collect`: its result type is fixed as `Effects`.
Fix: explicit type arguments, `foldLeft[(S, Effects^{out, log})](...)`,
`collect[Effects^{out}] {...}`, `Effects.all[{out}](...)`. Upstream: none exact; related
[#22808](https://github.com/scala/scala3/issues/22808) (closed, global vs local capture inference).

## S6-4: an `if` over two elements is not a path

`val next = if c then primary else backup; next.reset.effect` has the effect
`{next.reset}`, and `(if c then backup else primary).reset.effect` has `{backup, primary}`; neither
is in `{backup.reset, primary.reset}`. Fix: `if c then primary.reset.effect else backup.reset.effect`.
By design (the result of an `if` is not a path).

## S6-5: a `Child.One[R]` or `Federate[R]` as a lambda result gets a fresh root

`views.zipWithIndex.map((r, j) => Federate.named(s"n$j", r, ...))` fails: the type argument `R`
of the result gets a fresh root. Fix: ascribe `Federate[?]` / `Child[?]` in the lambda. Related
S2-1, S2-9.

## S6-6: folding over the builder needs an explicit builder type

`specs.foldLeft(Reaction[S].effects(out))((b, x) => b.on(x))` fails: the lambda parameter `b`
gets a fresh root. Fix: `type B = ReactionBuilder[S, S, {out}, {out}]` and
`(b: B, x) => b.on(x): B`.

## S6-7: helpers of a reactor class capture `this`

A private method (`send`, `received`, `say`, `schedulePrompt`) used in a body is charged
`Node.this` (A1/A6). Fix: a function in the companion object that takes the elements it uses as
capability parameters, e.g. `def send(out: MultiPort[Message]^, ...): Effects^{out}`.

## S6-8: safe mode and drivers

Safe code cannot name non-safe objects: `BodyTime.Virtual`, `Run.costs`, `Thread`, `System`,
`java.lang.AssertionError`, and objects of files without capture checking (factory tables kept
non-cc for S2-9). Literature examples split into `X.scala` (reactors) and `XMain.scala` (the
`@main`, `*Costs` objects, keyboard and pedal sources); a reactor takes a `Source[T]` parameter.

## Tooling

- After edits, Mill/Zinc sometimes reports "class assumeSafe is marked @experimental" with no
  position (three times, in `features.test` and `core.test`). `./mill clean <module>` fixes it.
  Related S2-8 and the Zinc row; no upstream issue found (query "experimental incremental
  compilation").
- `scalafmt` sometimes writes `Vector[RNode^{}]` as `Vector[RNode ^ {}]`; both parse.
- An `import FedPrograms.{Pipeline as FedPipeline}` of an `export` forwarder was reported unused
  under `-Wunused:imports` although used; importing from the object that defines it fixed it.
  Upstream: none exact found (queries "unused import export", "unused import renamed").

## Search log (2026-12-30)

`gh search issues --repo scala/scala3` with: "capture foldLeft", "capture checking type argument
inferred", "capture checking if then else capture set", "unused import export", "unused import
renamed", "capture class type parameter root field", "cc lambda result fresh", "capability member
type argument", "Wunused export", "capture checking inference", "capture checking type parameter
instantiation", "cc capture set inference lambda", "capture checking class type argument",
"experimental incremental compilation". Read: #25830 (closed; capture-polymorphic lambda
inference, not ours), #22808 (closed; global inference design).
