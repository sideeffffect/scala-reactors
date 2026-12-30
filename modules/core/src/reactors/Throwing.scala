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
  inline def apply(inline body: (F, View) ->{C} (CanThrow[X] ?->{C} (S, Effects^{E}))): Reaction[S] =
    pure(body, SourceText.of[(F, View) ->{C} (CanThrow[X] ?->{C} (S, Effects^{E}))](body))

  /** A mutation with this body. */
  inline def mutation(inline body: (F, View) ->{C} (CanThrow[X] ?->{C} (S, Mutation[Any]))): Reaction[S] =
    mutate(body, SourceText.of[(F, View) ->{C} (CanThrow[X] ?->{C} (S, Mutation[Any]))](body))

  private[reactors] def pure(
      body: (F, View) ->{C} (CanThrow[X] ?->{C} (S, Effects^{E})),
      code: String
  ): Reaction[S] =
    // Checked at the call site: capture set, effects, exceptions. A throw at run time is a fault.
    val f = (s: F, v: View) => body(s, v)(using caps.unsafe.unsafeErasedValue[CanThrow[X]])
    b.reaction(names, Body.Pure[S](f.asInstanceOf[(S, View) -> (S, Effects)], code))

  private[reactors] def mutate(
      body: (F, View) ->{C} (CanThrow[X] ?->{C} (S, Mutation[Any])),
      code: String
  ): Reaction[S] =
    val f = (s: F, v: View) => body(s, v)(using caps.unsafe.unsafeErasedValue[CanThrow[X]])
    b.reaction(names, Body.Mutate[S](f.asInstanceOf[(S, View) -> (S, Mutation[Any])], code))
