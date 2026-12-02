// Generated from NestedBanks.lf by reactors-lf. Do not edit.
package examples.conformance.nestedbanks

import reactors.*

class NestedBanks() extends Reactor, NestedBanks.Body

object NestedBanks:
  trait Body extends Reactor:
    val a = bankNamed("a", 2)(bank_index => A(bank_index = bank_index))
    val c = bankNamed("c", 3)(bank_index => C(bank_index = bank_index))
    val d = childNamed("d", D())
    val e = childNamed("e", E())
    connectAll(Vector(a.ports(_.x)), Vector(c.ports(_.z), d.u, e.t), true, None, false)

class A(val bank_index: Int = 0) extends Reactor, A.Body

object A:
  trait Body extends Reactor:
    val bank_index: Int
    paramNamed("bank_index", "Int", bank_index, "0")
    val x = multiportNamed[Int]("x", "Int", false, 4, "4")
    val b = bankNamed("b", 2)(bank_index => B(bank_index = bank_index, a_bank_index = this.bank_index))
    lfSource(b.members, "arg:a_bank_index", "bank_index")
    connect(b.ports(_.y), x)

class B(val a_bank_index: Int = 0, val bank_index: Int = 0) extends Reactor, B.Body

object B:
  trait Body extends Reactor:
    val a_bank_index: Int
    val bank_index: Int
    paramNamed("a_bank_index", "Int", a_bank_index, "0")
    paramNamed("bank_index", "Int", bank_index, "0")
    val y = multiportNamed[Int]("y", "Int", false, 2, "2")
    reaction(startup).effects(y) {
      val base = a_bank_index * 4 + bank_index * 2
      y(0).set(base)
      y(1).set(base + 1)
    }

class C(val bank_index: Int = 0) extends Reactor, C.Body

object C:
  trait Body extends Reactor:
    val bank_index: Int
    paramNamed("bank_index", "Int", bank_index, "0")
    val z = multiportNamed[Int]("z", "Int", true, 2, "2")
    val f = childNamed("f", F(c_bank_index = this.bank_index))
    lfSource(f, "arg:c_bank_index", "bank_index")
    val g = childNamed("g", G(c_bank_index = this.bank_index))
    lfSource(g, "arg:c_bank_index", "bank_index")
    connectAll(Vector(z), Vector(f.w, g.s), false, None, false)

class D() extends Reactor, D.Body

object D:
  trait Body extends Reactor:
    val u = multiportNamed[Int]("u", "Int", true, 2, "2")
    reaction(u) {
      for i <- 0 until u.width do
        if u(i).get != 6 + i then throw AssertionError(s"Expected ${6 + i}, got ${u(i).get}.")
    }

class E() extends Reactor, E.Body

object E:
  trait Body extends Reactor:
    val t = multiportNamed[Int]("t", "Int", true, 8, "8")
    reaction(t) {
      for i <- 0 until t.width do
        if t(i).get != i then throw AssertionError(s"Expected $i, got ${t(i).get}.")
    }

class F(val c_bank_index: Int = 0) extends Reactor, F.Body

object F:
  trait Body extends Reactor:
    val c_bank_index: Int
    paramNamed("c_bank_index", "Int", c_bank_index, "0")
    val w = inputNamed[Int]("w", "Int")
    reaction(w) {
      if w.get != c_bank_index * 2 then
        throw AssertionError(s"Expected ${c_bank_index * 2}, got ${w.get}.")
    }

class G(val c_bank_index: Int = 0) extends Reactor, G.Body

object G:
  trait Body extends Reactor:
    val c_bank_index: Int
    paramNamed("c_bank_index", "Int", c_bank_index, "0")
    val s = inputNamed[Int]("s", "Int")
    reaction(s) {
      if s.get != c_bank_index * 2 + 1 then
        throw AssertionError(s"Expected ${c_bank_index * 2 + 1}, got ${s.get}.")
    }

object NestedBanksMain:
  val config: RunConfig = RunConfig()
  def program(): NestedBanks = NestedBanks()
  def main(args: Array[String]): Unit = reactors.typelevel.LfMain.run(program(), config, args)
