package reactors

import language.experimental.captureChecking
import language.experimental.saferExceptions // makes this file experimental, as `CanThrow`

/** [[ReactionBuilder]] after `throws[X]`: the body gets a `CanThrow[X]`, so it may throw `X` (and
  * only the exceptions declared with `throws`, in a file with `saferExceptions`).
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
  inline def apply(inline body: CanThrow[X] ?=> (F, View) ->{C} (S, Effects^{E})): Reaction[S] =
    pure(body, SourceText.of[CanThrow[X] ?=> (F, View) ->{C} (S, Effects^{E})](body))

  /** A mutation with this body. */
  inline def mutation(inline body: CanThrow[X] ?=> (F, View) ->{C} (S, Mutation[Any])): Reaction[S] =
    mutate(body, SourceText.of[CanThrow[X] ?=> (F, View) ->{C} (S, Mutation[Any])](body))

  private[reactors] def pure(
      body: CanThrow[X] ?=> (F, View) ->{C} (S, Effects^{E}),
      code: String
  ): Reaction[S] =
    // Checked at the call site: capture set, effects, exceptions. A throw at run time is a fault.
    val f = body(using caps.unsafe.unsafeErasedValue[CanThrow[X]])
    b.reaction(names, Body.Pure[S](f.asInstanceOf[(S, View) -> (S, Effects)], code))

  private[reactors] def mutate(
      body: CanThrow[X] ?=> (F, View) ->{C} (S, Mutation[Any]),
      code: String
  ): Reaction[S] =
    val f = body(using caps.unsafe.unsafeErasedValue[CanThrow[X]])
    b.reaction(names, Body.Mutate[S](f.asInstanceOf[(S, View) -> (S, Mutation[Any])], code))
