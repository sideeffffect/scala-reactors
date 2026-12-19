package reactors.features.steps

import reactors.*
import reactors.features.steps.EnclaveUpstreamPrograms.*

/** Enclave tests of the LF test suite (`test/C/src/enclave`), ported. An `LF_TEST` or
  * `lf_print_error_and_exit` check becomes an output that the scenario asserts.
  */
object EnclaveUpstream:

  // PhysicalEnclavedConnection.lf

  // EnclaveBlockingReaction.lf

  // ShutdownStarvation1.lf, ShutdownStarvation2.lf

  // ContainedEnclaveToParent.lf (lib/SimpleEnclave.lf)

  /** Keepalive is explicit, as in lfc (an enclave connection does not set it). The C test of
    * `EnclaveBlockingReaction` sets it itself. Names with `+` are variants of an LF test.
    */
  val programs: Map[String, (() => Any, RunConfig)] = Map(
    "PhysicalEnclavedConnection" -> (
      () => PhysicalEnclavedConnection(),
      RunConfig(timeout = Some(1.sec))
    ),
    "EnclaveBlockingReaction" -> (
      () => EnclaveBlockingReaction(),
      RunConfig(keepalive = true, timeout = Some(1.sec))
    ),
    "ShutdownStarvation1" -> (() => ShutdownStarvation(scheduleInFirst = false), RunConfig()),
    "ShutdownStarvation2" -> (() => ShutdownStarvation(scheduleInFirst = true), RunConfig()),
    "ShutdownStarvation1 + timeout 1 s" -> (
      () => ShutdownStarvation(scheduleInFirst = false),
      RunConfig(timeout = Some(1.sec))
    ),
    "ShutdownStarvation1 + timeout 1 s + no enclaves" -> (
      () => ShutdownStarvation(scheduleInFirst = false, enclaves = false),
      RunConfig(timeout = Some(1.sec))
    ),
    "ShutdownStarvation2 + keepalive + stop at 1 s" -> (
      () => ShutdownStarvation(scheduleInFirst = true, stopAtA = true),
      RunConfig(keepalive = true)
    ),
    "ContainedEnclaveToParent" -> (
      () => ContainedEnclaveToParent(),
      RunConfig(fast = true, timeout = Some(1.sec))
    )
  )
