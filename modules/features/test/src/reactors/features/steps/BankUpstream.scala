package reactors.features.steps

import reactors.*

/** Programs ported from the LF test suite (`test/C/src/multiport`). The checks of the LF reactors
  * become values on a `got` port that the scenarios compare.
  */
object BankUpstream:
  export BankUpstreamReactors.*

  val programs: Map[String, (() => Reactor, RunConfig)] =
    def fast(d: Option[Duration]) = RunConfig(fast = true, timeout = d)
    Map(
      "MultiportFromHierarchy" -> (() => MultiportFromHierarchy(4), fast(Some(2000.ms))),
      "InterleavedHierarchy" -> (() => InterleavedHierarchy(), fast(Some(20.ms))),
      "NestedInterleavedBanks" -> (() => NestedInterleavedBanks(), fast(None)),
      "BroadcastAfter" -> (() => BroadcastAfter(), fast(Some(2000.ms))),
      "MultiportToBankAfter" -> (() => MultiportToBankAfter(3), fast(Some(2000.ms))),
      "DualBanks" -> (() => DualBanks(), fast(None)),
      "MultiportToMultiport2" -> (() => MultiportToMultiport2(), fast(None)),
      "BankIndexInitializer" -> (() => BankIndexInitializer(), fast(None)),
      "NestedBanks" -> (() => NestedBanks(), fast(None)),
      "ReactionToContainedBank" -> (() => ReactionToContainedBank(2), fast(Some(1000.ms))),
      "ReactionToContainedBank2" -> (() => ReactionToContainedBank2(), fast(Some(1000.ms))),
      "ReactionToContainedBankMultiport" -> (
        () => ReactionToContainedBankMultiport(2),
        fast(Some(1000.ms))
      ),
      "Sparse" -> (() => Sparse(20), fast(Some(20.ms)))
    )
