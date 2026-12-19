package reactors.features.steps

/** Programs of `features/014-watchdogs` checked at run time (dynamic reactions). */
object WatchdogStepsDynamic:

  /** A reaction that starts (or stops) a watchdog it does not declare: the engine rejects it at run
    * time. The static form does not compile ([[WatchdogStepsPrograms.undeclaredUseStatic]]).
    */
  final class UndeclaredUse(stop: Boolean) extends WatchdogStepsPrograms.UndeclaredUseBase:
    dynamicReaction(Vector(startup))(if stop then w.stop() else w.start())
