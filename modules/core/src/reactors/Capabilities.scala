package reactors

import language.experimental.captureChecking

/** Effect capabilities at run time: what a reaction declared with `uses` (feature 034). The
  * capability DSL ([[reactors.cap.Io]], [[reactors.cap.Rng]]) records them on the reaction.
  */
@caps.assumeSafe
object Capability:

  /** The capabilities, at run time. */
  enum Kind:
    case Io, Rng
