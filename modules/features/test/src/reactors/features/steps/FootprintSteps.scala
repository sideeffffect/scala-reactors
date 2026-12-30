package reactors.features.steps

import reactors.*
import reactors.FootprintPrograms
import reactors.FootprintPrograms.{Capital, LoopTop, Menu, Peek, Quad, Random, Readers, Shared}
import reactors.features.{Steps, World}

/** Programs and sources of `features/035-footprint-parallelism`. */
object FootprintSteps:
  export FootprintReactors.*

  private def reactorY(reaction: String): String = Compile.checked(
    s"""final class Y extends Reactor:
       |  type S <: Rec { val a: Int; def withA(v: Int): S; val b: Int; def withB(v: Int): S }
       |  def initial: S = Rec.of[S](a = 0, b = 0)
       |  val in: Input[Int] = Input[Int]
       |  override def inputs = Vector(in)
       |  override def reactions = Vector(
       |    $reaction
       |  )""".stripMargin
  )

  /** `.state[F]` with a field `m` that `S` does not have. */
  val notSupertype: String = reactorY(
    "Reaction[S].on(in).state[[T] =>> Rec { val m: Int }]((f, v) => (f, Effects.none))"
  )

  /** A footprint of field `a` whose body reads field `b`. */
  val readsOutside: String = reactorY(
    "Reaction[S].on(in).state[[T] =>> Rec { val a: Int; def withA(v: Int): T }]((f, v) => (f.withA(f.b), Effects.none))"
  )

  /** A footprint of field `a` whose body also updates field `b`, on the result of `withA`. */
  val writesOutside: String = reactorY(
    "Reaction[S].on(in).state[[T] =>> Rec { val a: Int; def withA(v: Int): T }]((f, v) => (f.withA(1).withB(2), Effects.none))"
  )

  /** Port values per tag, sorted inside a tag (the order of parallel reactions is free). */
  def outputs(r: RunResult): Vector[String] =
    r.trace.groupBy(_.tag).toVector.sortBy(_._1).flatMap { (t, es) =>
      es.flatMap(_.writes.map((p, v) => s"$t ${p.split('.').last}=$v")).sorted
    }

  /** The levels of the reactions of `owner`, by reaction index. */
  def levels(main: Reactor, owner: String): Vector[Int] =
    Assembly
      .of(main)
      .reactions
      .filter(_.fqn.startsWith(s"$owner.reaction_"))
      .sortBy(_.fqn.stripPrefix(s"$owner.reaction_").toInt)
      .map(_.level)

/** Steps of `features/035-footprint-parallelism`. */
trait FootprintSteps extends World:
  import FootprintSteps.*

  private def fast(tags: Int, workers: Int): RunConfig =
    RunConfig(
      fast = true,
      timeout = Some(Duration.nanos((tags - 1) * 1_000_000L)),
      workers = workers
    )

  private def runOf(main: Reactor, tags: Int, workers: Int): RunResult =
    family.runSync(main, fast(tags, workers), BodyTime.Real)

  Given("""a reactor whose four reactions on one timer each update their own field""") { () =>
    program = Some(() => Quad(10))
  }

  Given("""the same four reactions without footprints""") { () =>
    program = Some(() => QuadPlain(10))
  }

  Given("""the same four reactions with footprints, where the first one has a deadline""") { () =>
    program = Some(() => QuadDeadline(10))
  }

  Given("""a reactor whose two reactions on one timer both update field a""") { () =>
    program = Some(() => Shared())
  }

  Given("""two connected reactors whose reactions have separate footprints""") { () =>
    program = Some(() => Pipe())
  }

  Given("""a reactor whose reaction with a footprint of field a asks for field b by its name""") {
    () => program = Some(() => Peek())
  }

  Given(
    """a reactor whose first two reactions read field a and whose third reaction updates it"""
  ) { () =>
    program = Some(() => Readers())
  }

  Given("""a reactor with a footprint of a state field that is named N""") { () =>
    program = Some(() => Capital())
  }

  Given(
    """two reactions of one reactor with separate footprints, where the second feeds the first through a connection"""
  ) { () => program = Some(() => LoopTop()) }

  Given("""a reaction whose footprint names a field that the state does not have""") { () =>
    snippet = Some(notSupertype)
  }

  Given("""a reaction with a footprint of field a whose body reads field b""") { () =>
    snippet = Some(readsOutside)
  }

  Given("""a reaction with a footprint of field a whose body updates field a and then field b""") {
    () => snippet = Some(writesOutside)
  }

  When("""the program runs in fast mode for {int} tags with {int} workers""") {
    (tags: Int, workers: Int) =>
      runProgram(fast(tags, workers))
  }

  Then("""the reactions of {string} are at the levels {string}""") { (owner: String, ls: String) =>
    val main = program.getOrElse(sys.error("no program"))()
    val exp = ls.split(",").toVector.map(_.trim.toInt)
    Steps.equal(levels(main, owner), exp, s"levels of the reactions of $owner")
  }

  Then("""the outputs are {string}""") { (exp: String) =>
    val got = outputs(run).map(_.split(' ').last)
    Steps.equal(got, exp.split(",").toVector.map(_.trim), "outputs")
  }

  Then("""the run writes the four fields' values at each tag, as with 1 worker""") { () =>
    val serial = outputs(runOf(Quad(10), 3, 1))
    Steps.equal(serial.size, 12, "values of 3 tags × 4 fields")
    Steps.equal(outputs(run), serial, "outputs with 4 workers vs 1 worker")
  }

  Then(
    """for random reactors, footprints on 4 workers give the outputs of the serial LF order"""
  ) { () =>
    val rnd = scala.util.Random(20261230L)
    for round <- 1 to 60 do
      val n = 2 + rnd.nextInt(5)
      val steps = Vector.tabulate(n)(i =>
        FootprintPrograms.Step(rnd.nextInt(Menu.kinds), rnd.nextInt(1000), i)
      )
      val rounds = rnd.nextInt(3000)
      val serial = outputs(runOf(Random(steps, rounds, fp = false), 20, 1))
      val par = outputs(runOf(Random(steps, rounds, fp = true), 20, 4))
      Steps.equal(par, serial, s"round $round, steps $steps, 4 workers")
      val one = outputs(runOf(Random(steps, rounds, fp = true), 20, 1))
      Steps.equal(one, serial, s"round $round, steps $steps, 1 worker")
  }

  Then("""Quad with 2000 rounds per body gives one output for 1 and 4 workers""") { () =>
    val serial = outputs(runOf(Quad(2000), 50, 1))
    for _ <- 1 to 5 do Steps.equal(outputs(runOf(Quad(2000), 50, 4)), serial, "4 vs 1 worker")
  }
