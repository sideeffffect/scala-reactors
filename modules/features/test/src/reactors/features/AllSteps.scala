package reactors.features

import reactors.features.steps.*

/** Every step trait. Each family's glue class extends this with its `Family`. */
trait AllSteps
    extends World
    with BankSteps
    with CentralizedSteps
    with CliSteps
    with ConformanceSteps
    with ConnectionSteps
    with DeadlineSteps
    with DeterminismSteps
    with EnclaveSteps
    with ExampleSteps
    with FederationSteps
    with InterplaySteps
    with LfDiagramSteps
    with LfExporterSteps
    with LfFormatterSteps
    with LfParserSteps
    with LfScalaGeneratorSteps
    with LfValidatorSteps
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
