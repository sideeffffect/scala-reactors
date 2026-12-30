package reactors

/** Programs for the feature-interplay tests: mutations with watchdogs, enclaves, supervision and
  * federation. Shared with `crosscheck`. Not capture-checked: `deterministic`, a table of factories
  * (S2-9). The reactors are in [[InterplayReactors]] (capture-checked, safe mode).
  */
object InterplayPrograms:
  export InterplayReactors.{given, *}

  /** Programs whose fast-mode trace is defined: equal for any worker count and runtime. */
  val deterministic: Vector[(String, () => Reactor)] = Vector(
    "watchdog-nursery" -> (() => WdNursery()),
    "enclave-bank" -> (() => EnclaveBank(true)),
    "supervise-created" -> (() => Hatchery(Strategy.oneForOne, Set.empty, Set(30.ms), None)),
    "delete-supervised" -> (() => Hatchery(Strategy.oneForAll, Set(40.ms), Set.empty, Some(25.ms))),
    "one-for-all-dynamic" -> (() => Hatchery(Strategy.oneForAll, Set(30.ms), Set.empty, None)),
    "mutation-fault" -> (() => FickleHost()),
    "restart-restores" -> (() => PoolHost(30.ms)),
    "rest-for-one-dynamic" -> (() => Crew(Set(20.ms), Set.empty)),
    "supervised-bank" -> (() => SupervisedBank(bankRequests))
  )
