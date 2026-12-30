package reactors

/** E7: one reactor at two places. `consume` on `Child`/`Bank`/`Federate` cannot reject it at
  * compile time (a `Reactor` is a `SharedCapability`, which separation checking does not track), so
  * the elaboration check stays. The compile tests pin the compiler's behaviour: if one starts to
  * fail, static rejection became possible.
  */
class ChildConsumeSuite extends munit.FunSuite:

  private val sep = Seq("-language:experimental.separationChecking", "-experimental")

  private final class W extends Stateless:
    val out: Output[Int] = Output[Int]
    override def outputs = Vector(out)

  private final class Twice extends Stateless:
    val wR: W = W()
    val a: Child.One[W] = Child(wR)
    val b: Child.One[W] = Child(wR)
    override def children = Vector(a, b)

  test("run time: a reactor in two children is an assembly error"):
    val e = intercept[AssemblyError](Assembly.of(Twice()))
    assert(e.errors.exists(_.contains("is used at more than one place")), clue(e.errors))

  private val consumeOnReactor = Compile.checked(
    """object Take:
      |  def one[R <: Reactor](consume r: R^): Int = 1
      |final class W extends Stateless
      |object Use:
      |  def twice(): Int =
      |    val w = W()
      |    Take.one(w) + Take.one(w)
      |""".stripMargin
  )

  test("compile (pin): consume on a Reactor parameter accepts two uses (SharedCapability)"):
    assertEquals(Compile.errors(consumeOnReactor, sep), Vector.empty)

  test("compile (pin): an exclusive field in a reactor is rejected by the classifier rule"):
    val src = Compile.checked(
      """class M extends caps.Mutable
        |final class P extends Stateless:
        |  val m: M^ = M()
        |""".stripMargin
    )
    val errs = Compile.errors(src, sep)
    assert(errs.exists(_.contains("Field classifiers have to conform")), clue(errs))

  test("compile (control): with the same options, consume rejects two uses of an exclusive value"):
    val src = consumeOnReactor
      .replace("final class W extends Stateless", "class W extends caps.Mutable")
      .replace("def one[R <: Reactor](consume r: R^)", "def one(consume r: W^)")
    val errs = Compile.errors(src, sep)
    assert(errs.exists(_.contains("passed as a consume parameter")), clue(errs))
