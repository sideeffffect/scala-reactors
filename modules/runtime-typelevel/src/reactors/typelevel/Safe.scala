package reactors.typelevel

import language.experimental.captureChecking

// The objects are apart from their implementation: `assumeSafe` needs a capture-checked file, and
// the implementation cannot be in one (cats-effect; register P3-F11). Another experimental import
// would mark them `@experimental` for all users.

/** The reactor runtime on cats-effect. Safe code may use it, but a reaction body may not. */
@caps.assumeSafe
object Runtime extends RuntimeOps

/** Entry point of a program, also of generated `main` objects. Safe code may use it. */
@caps.assumeSafe
object LfMain extends LfMainOps
