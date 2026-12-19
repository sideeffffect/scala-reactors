package reactors.cap

import language.experimental.captureChecking

/** A bank of reactors (LF `new[n] R()`), as one capability. Its ports are multiport views:
  * [[inputs]] (an effect of the bank's parent) and [[outputs]] (a trigger). Split a view
  * (`ws.inputs[Worker](_.in).split2()`) to declare one member's port in a reaction.
  *
  * Not generic in the member class: a capability class as a type argument gets a root capability
  * of its own (nightly 2026-12-18), and then no selector lambda type checks. The selectors name
  * the member class instead; a macro keeps only the field name.
  */
@caps.assumeSafe
final class Bank private[cap] (
    private[cap] val core: reactors.Bank[Shell],
    members: Vector[Reactor^{}]
) extends caps.Mutable:
  def width: Int = core.width
  def name: String = core.name

  // A view is fresh, so each port of the members may have one view (checked when the program is
  // built): two views of one port would be two "separate" capabilities for the same channels.
  private val viewed = scala.collection.mutable.Set.empty[String]

  private def channels[T](cls: String, field: String, input: Boolean): reactors.BankPorts[T] =
    if !viewed.add(field) then
      throw reactors.ReactorError(s"bank $name: port $field already has a view; keep it in a val")
    val ps = members.map { m =>
      if m.core.className != cls then
        throw reactors.ReactorError(s"bank $name has members of class ${m.core.className}, not $cls")
      m.core.portNamed(field, input).asInstanceOf[reactors.Port[T]]
    }
    reactors.BankPorts(core.asInstanceOf[reactors.Bank[?]], field, ps)

  /** The input `sel` of every member, bank-major (LF `b.in`): `ws.inputs[Worker](_.in)`. */
  transparent inline def inputs[R <: Reactor](inline sel: R => Any): Any =
    ${ reactors.BankSelect.impl[R]('this, 'sel, input = true) }

  /** The output `sel` of every member, bank-major (LF `b.out`): `ws.outputs[Worker](_.out)`. */
  transparent inline def outputs[R <: Reactor](inline sel: R => Any): Any =
    ${ reactors.BankSelect.impl[R]('this, 'sel, input = false) }

  /** [[inputs]] by name (for generated code): checked when the program is built. */
  def inputsNamed[T](cls: String, field: String): MultiInput[T]^ =
    MultiInput(channels[T](cls, field, input = true))

  /** [[outputs]] by name (for generated code): checked when the program is built. */
  def outputsNamed[T](cls: String, field: String): MultiOutput[T]^ =
    MultiOutput(channels[T](cls, field, input = false))

  override def toString: String = name
