# E7: `consume` for Child/Bank/Federate under separation checking (probes)

> Source: first-hand compile probes on scala-reactors, branch `pr8-kernel` (after step 3a and the step 6 merge), compiler `3.11.0-RC1-bin-20261218-8c93bd5-NIGHTLY`, through `modules/core/test/src/reactors/Compile.scala` with `-experimental` and the separationChecking import
> Collected: 2026-12-30
> Published: 2026-12-30

## Probe source (capture checking, separation checking, safe mode)

```scala
object Take:
  def one[R <: Reactor](consume r: R^): Int = 1
final class W extends Reactor: ...          // Reactor extends caps.SharedCapability

def twice() = { val w = W(); Take.one(w) + Take.one(w) }          // P1
def useAfter() = { val w = W(); val n = Take.one(w); w.out; n }   // P2
final class FieldTwice extends Reactor:                           // P3
  val wR: W = W(); val a = Take.one(wR); val b = Take.one(wR)

class M extends caps.Mutable
object TakeM: def one(consume m: M^): Int = 1
def twiceM() = { val m = M(); TakeM.one(m) + TakeM.one(m) }       // C1 (control)
final class FieldM extends Reactor:                               // C2
  val m: M^ = M(); val a = TakeM.one(m)
```

## Results

- P1, P2, P3: **0 errors**. `consume` on a parameter whose type is a `SharedCapability` (every
  `Reactor`) does not track it: two consumes, use after consume and a consumed field all compile.
- C1: `Separation failure: Illegal access to (m : M^), which was passed as a consume parameter to
  method one on line 32 and therefore is no longer available.`
- C2: `Separation failure: argument to consume parameter with type (FieldM.this.m : M^) refers to
  enclosing instance of class class FieldM. The access must be in a consume method to allow
  this.` and `value m's type M^ is classified as scala.caps.Unscoped, but it is a field of class
  FieldM which is classied as scala.caps.SharedCapability. Field classifiers have to conform to
  the classifier of the containing class.`

## Conclusion

A static "one reactor at two places" error would need an exclusive reactor. A reactor cannot be
exclusive: elements and reactors are `SharedCapability` so that bodies capture them, a
`SharedCapability` class cannot hold an exclusive field (C2), and a field cannot be consumed in a
class body (F3, scala/scala3#26665). Even then, `consume` would forbid `xR.p` after `Child(xR)`
(the step 6 pattern). So no `consume` was added; the elaboration check
(`Instance.tree`, "reactor ... is used at more than one place") stays, now with a test.
