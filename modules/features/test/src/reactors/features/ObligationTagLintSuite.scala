package reactors.features

import java.nio.file.Path

/** The lint itself, on fixture feature texts. */
class ObligationTagLintSuite extends munit.FunSuite:

  private val path = Path.of("features/000-fixture/fixture.feature")

  private def lint(text: String): List[String] =
    ObligationTagLint.check(path, text).map(_.show)

  test("a clean file has no offenders") {
    val text =
      """Feature: F
        |
        |  @obligation:rule-success.A @obligation:rule-failure.A.1 @obligation:invariant.X
        |  Scenario: rule A — at most three tags
        |    Given x
        |
        |  @obligation:rule-failure.B.2
        |  Scenario: rule A, B — a head may name several rules
        |    Given x
        |""".stripMargin
    assertEquals(lint(text), Nil)
  }

  test("more than the maximum number of tags is an offender, with file:line") {
    val text =
      """Feature: F
        |
        |  @obligation:rule-success.A @obligation:invariant.X
        |  @obligation:invariant.Y @obligation:invariant.Z
        |  Scenario: rule A — four tags
        |    Given x
        |""".stripMargin
    assertEquals(
      lint(text),
      List(
        s"features/000-fixture/fixture.feature:5: rule A — four tags: 4 @obligation tags, at most ${ObligationTagLint.MaxTags}"
      )
    )
  }

  test("feature-level tags count for every scenario") {
    val text =
      """@obligation:invariant.W
        |Feature: F
        |
        |  @obligation:rule-success.A @obligation:invariant.X @obligation:invariant.Y
        |  Scenario: rule A — three own and one inherited
        |    Given x
        |""".stripMargin
    assertEquals(lint(text).size, 1)
  }

  test("a rule-failure tag needs the rule in the head of the title") {
    val text =
      """Feature: F
        |
        |  @obligation:rule-success.A @obligation:rule-failure.B.1
        |  Scenario: rule A — B is named only after the dash
        |    Given x
        |
        |  @obligation:rule-failure.C.1
        |  Scenario: a title without a rule head
        |    Given x
        |""".stripMargin
    assertEquals(
      lint(text),
      List(
        "features/000-fixture/fixture.feature:4: rule A — B is named only after the dash: @obligation:rule-failure.B.1 on a scenario whose title does not name rule B",
        "features/000-fixture/fixture.feature:8: a title without a rule head: @obligation:rule-failure.C.1 on a scenario whose title does not name rule C"
      )
    )
  }

  test("a rule name matches whole words only") {
    val text =
      """Feature: F
        |
        |  @obligation:rule-failure.Fmt.1
        |  Scenario: rule FmtCheck — not rule Fmt
        |    Given x
        |""".stripMargin
    assertEquals(lint(text).size, 1)
  }

  test("a scenario without an @obligation tag is an offender") {
    val text =
      """Feature: F
        |
        |  @slow
        |  Scenario: rule A — no obligation
        |    Given x
        |""".stripMargin
    assertEquals(
      lint(text),
      List("features/000-fixture/fixture.feature:4: rule A — no obligation: no @obligation tag")
    )
  }

  test("an outline: tags on an Examples block count per block; the block name may name the rule") {
    val text =
      """Feature: F
        |
        |  @obligation:rule-success.A
        |  Scenario Outline: rule A — <x>
        |    Given <x>
        |
        |    @obligation:rule-failure.B.1 @obligation:invariant.X
        |    Examples: rule B — fails
        |      | x |
        |      | 1 |
        |
        |    @obligation:invariant.Y @obligation:invariant.Z
        |    Examples: more
        |      | x |
        |      | 2 |
        |""".stripMargin
    assertEquals(lint(text), Nil)
  }

  test("an outline: an Examples block over the limit or with a foreign rule-failure tag") {
    val text =
      """Feature: F
        |
        |  @obligation:rule-success.A @obligation:invariant.X
        |  Scenario Outline: rule A — <x>
        |    Given <x>
        |
        |    @obligation:invariant.Y @obligation:invariant.Z
        |    Examples: too many
        |      | x |
        |      | 1 |
        |
        |    @obligation:rule-failure.B.1
        |    Examples: not named
        |      | x |
        |      | 2 |
        |""".stripMargin
    assertEquals(
      lint(text),
      List(
        "features/000-fixture/fixture.feature:8: rule A — <x> / too many: 4 @obligation tags, at most 3",
        "features/000-fixture/fixture.feature:13: rule A — <x> / not named: @obligation:rule-failure.B.1 on a scenario whose title does not name rule B"
      )
    )
  }

  test("the allow-list silences exactly the listed offenders") {
    val text =
      """Feature: F
        |
        |  Scenario: rule A — untagged
        |    Given x
        |
        |  Scenario: rule A — also untagged
        |    Given x
        |""".stripMargin
    val all = ObligationTagLint.check(path, text)
    val allowed = Set("features/000-fixture/fixture.feature:3")
    assertEquals(all.filterNot(o => allowed(o.where)).map(_.line), List(6))
  }

  test("the features of this repository pass the lint (allow-list aside)") {
    val offenders = ObligationTagLint.checkAll(Repo.root)
    val left = offenders.filterNot(o => ObligationTagLint.allowList(o.where))
    assert(left.isEmpty, left.map(_.show).mkString("\n", "\n", ""))
    val stale = ObligationTagLint.allowList -- offenders.map(_.where)
    assert(stale.isEmpty, s"allow-list entries that are no longer offenders: $stale")
  }
