package reactors

import language.experimental.captureChecking
import language.experimental.separationChecking
import language.experimental.saferExceptions // makes this file experimental, as `CanThrow`

/** [[ReactionBuilder]] after `throws[X]`: the body gets a `CanThrow[X]`, so it may throw `X` (and
  * only the checked exceptions declared with `throws`, in a file with `saferExceptions`). The
  * `CanThrow` is a parameter of the result, so the body's capture set stays `C`.
  */
@caps.assumeSafe
final class ThrowingBuilder[S, F, C^, E^, X <: Exception] private[reactors] (
    b: ReactionBuilder[S, F, C, E],
    names: Vector[String]
):
  /** The body may also throw `X2`. */
  def throws[X2 <: Exception](using t: TypeName[X2]): ThrowingBuilder[S, F, C, E, X | X2] =
    ThrowingBuilder(b, names :+ t.value)

  /** The reaction with this body. */
  inline def apply(inline body: (ct: CanThrow[X]) ?->{C} ((F, View) ->{C, ct} (F, Effects^{E}))): Reaction[S] =
    pure(body, SourceText.of[(ct: CanThrow[X]) ?->{C} ((F, View) ->{C, ct} (F, Effects^{E}))](body))

  /** A mutation with this body. */
  inline def mutation(inline body: (ct: CanThrow[X]) ?->{C} ((F, View) ->{C, ct} (F, Mutation[Any]^{E}))): Reaction[S] =
    mutate(body, SourceText.of[(ct: CanThrow[X]) ?->{C} ((F, View) ->{C, ct} (F, Mutation[Any]^{E}))](body))

  private[reactors] def pure(
      body: (ct: CanThrow[X]) ?->{C} ((F, View) ->{C, ct} (F, Effects^{E})),
      code: String
  ): Reaction[S] =
    // Checked at the call site: capture set, effects, exceptions. A throw at run time is a fault.
    val f = (s: F, v: View) => body(using caps.unsafe.unsafeErasedValue[CanThrow[X]])(s, v)
    b.reaction(names, Body.Pure[S](f.asInstanceOf[(S, View^) -> (S, Effects)], code))

  private[reactors] def mutate(
      body: (ct: CanThrow[X]) ?->{C} ((F, View) ->{C, ct} (F, Mutation[Any]^{E})),
      code: String
  ): Reaction[S] =
    val f = (s: F, v: View) => body(using caps.unsafe.unsafeErasedValue[CanThrow[X]])(s, v)
    b.reaction(names, Body.Mutate[S](f.asInstanceOf[(S, View^) -> (S, Mutation[Any])], code))
