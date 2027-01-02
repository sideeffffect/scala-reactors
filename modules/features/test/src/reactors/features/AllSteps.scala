package reactors.features

import scala.annotation.experimental

import reactors.features.steps.*

/** Every step trait. Each family's glue class extends this with its `Family`. Experimental because
  * of [[TypedFaultSteps]] (`.throws`, register S8-1).
  */
@experimental
trait AllSteps
    extends World
    with BankSteps
    with CapabilitySteps
    with CentralizedSteps
    with CliSteps
    with ConformanceSteps
    with ConnectionSteps
    with DeadlineSteps
    with DeterminismSteps
    with EnclaveSteps
    with ExampleSteps
    with FederationSteps
    with FootprintSteps
    with ImportSteps
    with InheritanceSteps
    with FedPortSteps
    with InterplaySteps
    with LfDiagramSteps
    with LfExporterSteps
    with LfFormatterSteps
    with LfParserSteps
    with LfProgramSteps
    with LfScalaGeneratorSteps
    with LfValidatorSteps
    with LifecycleSteps
    with LifetimeSteps
    with LogicalActionSteps
    with LogicalTimeSteps
    with ModeSteps
    with MutationSteps
    with ParameterSteps
    with PhysicalActionSteps
    with PrecedenceSteps
    with ReactionSteps
    with SupervisionSteps
    with TypedFaultSteps
    with TimerSteps
    with TransportSteps
    with UpstreamSteps
    with VirtualClockSteps
    with WarningSteps
    with WatchdogSteps
