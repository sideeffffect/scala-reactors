package reactors

/** Programs for the supervision tests. Shared with `crosscheck`. Not capture-checked: a function
  * that returns a new reactor cannot be stored in a collection under capture checking
  * (`wiki/scala/capture-checking-compiler-issues.md`, S2-9). The reactors are in
  * [[SupervisionReactors]].
  */
object SupervisionPrograms:
  export SupervisionReactors.*

  /** Fast-mode programs whose traces must not depend on the runtime or the worker count. */
  val deterministic: Vector[(String, () => Reactor)] = Vector(
    "resume" -> (() => Team(Strategy.oneForOne.otherwise(Directive.Resume), Set(20.ms), Set.empty)),
    "restart" -> (() => Team(Strategy.oneForOne, Set(20.ms), Set.empty)),
    "one-for-all" -> (() => Team(Strategy.oneForAll, Set.empty, Set(20.ms))),
    "rest-for-one" -> (() => Team(Strategy.restForOne, Set.empty, Set(20.ms))),
    "stop" -> (() => Team(Strategy.oneForOne.otherwise(Directive.Stop), Set(20.ms), Set.empty)),
    "restart-after" -> (() => Team(Strategy.oneForOne.restartAfter(15.ms), Set(20.ms), Set.empty)),
    "intensity" -> (() =>
      Nested(Strategy.oneForOne.intensity(2, 100.ms), Strategy.oneForOne, Set(20.ms, 40.ms, 60.ms))
    ),
    "escalate" -> (() =>
      Nested(Strategy.oneForOne.otherwise(Directive.Escalate), Strategy.oneForOne, Set(20.ms))
    ),
    "watchdog-fallback" -> (() => Controller(30.ms)),
    "handler-crash" -> (() => HandlerHost())
  )
