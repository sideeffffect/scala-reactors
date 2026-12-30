package reactors

/** The `CanEqual` instances of the public types: users get these errors without `strictEquality`.
  */
class EqualitySuite extends munit.FunSuite:

  private def errors(cond: String): Vector[String] = Compile.errors(
    Compile.checked(s"def c(d: Duration, t: Tag, k: FaultKind): Boolean = $cond")
  )

  test("compile: equal types compare"):
    assertEquals(errors("d == Duration.Zero && t == Tag.Never"), Vector.empty)

  List("d == 5L", "t == Some(t)", "k == t").foreach { cond =>
    test(s"compile: $cond does not compile"):
      val errs = errors(cond)
      assert(errs.exists(_.contains("cannot be compared with == or !=")), clue(errs))
  }
