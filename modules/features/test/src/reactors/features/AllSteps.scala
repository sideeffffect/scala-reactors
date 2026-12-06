package reactors.features

import reactors.features.steps.*

/** Every step trait. Each family's glue class extends this with its `Family`. */
trait AllSteps
    extends World
    with BankSteps
    with CentralizedSteps
    with ConnectionSteps
    with DeadlineSteps
    with EnclaveSteps
    with FederationSteps
    with InterplaySteps
    with LfFormatterSteps
    with LfParserSteps
    with LifecycleSteps
    with LogicalActionSteps
    with LogicalTimeSteps
    with ModeSteps
    with MutationSteps
    with PhysicalActionSteps
    with PrecedenceSteps
    with ReactionSteps
    with SupervisionSteps
    with TimerSteps
    with TransportSteps
    with VirtualClockSteps
    with WatchdogSteps
