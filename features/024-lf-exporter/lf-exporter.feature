Feature: Scala to LF exporter
  `lfs gen-lf` writes an assembled Scala reactor program as an LF file with `target Scala`. The
  parser, the validator and the Scala generator accept the result again.
  Spec: specs/024-lf-exporter.allium. Document: docs/features/024-lf-exporter.md.

  @obligation:rule-success.FederationExportsAsFederatedReactor @obligation:rule-entity-creation.FederationExportsAsFederatedReactor.1 @obligation:rule-failure.ReactorExportsAsMainReactor.1
  Scenario: rule FederationExportsAsFederatedReactor, ReactorExportsAsMainReactor — a Federation exports as a federated reactor and generates back
    Given the Scala program "Fed": a centralized federation at 10.0.0.1:15100 with federate s at 10.0.0.2:15101 and maxwait 10 ms, federate d with a tardy handler, and a link s.out to d.in after 5 ms with absent_after 2 ms
    When the LF exporter exports it
    Then the exported LF contains these lines:
      """
      coordination: centralized
      federated reactor Fed at 10.0.0.1:15100
      @maxwait(10 ms)
      at 10.0.0.2:15101;
      @absent_after(2 ms)
      after 5 ms
      tardy {=
      """
    And the exported LF parses back to the exported model, validates without errors, and the Scala generator generates it back

  @obligation:rule-success.FederationExportsNoKeepalive
  Scenario: rule FederationExportsNoKeepalive — a federation with keepalive in its run config exports without keepalive (implied, as lfc)
    Given the Scala program "OneFed": a federation with the default coordination and one federate a
    When the LF exporter exports it with RunConfig(keepalive = true)
    Then the exported LF does not contain "keepalive"

  @obligation:rule-failure.FederationExportsNoKeepalive.1
  Scenario: rule FederationExportsNoKeepalive — a main reactor with keepalive in its run config exports keepalive: true
    Given the Scala program "Top": a main reactor with a child Hello that has a timer t(0, 10 ms), a counter state n and a reaction that counts and sets out
    When the LF exporter exports it with RunConfig(keepalive = true)
    Then the exported LF contains "keepalive: true"

  @obligation:invariant.CoordinationIsExplicit
  Scenario: invariant CoordinationIsExplicit — centralized coordination is written although it is the default
    Given the Scala program "OneFed": a federation with the default coordination and one federate a
    When the LF exporter exports it
    Then the exported LF contains "coordination: centralized"

  @obligation:rule-success.ReactorExportsAsMainReactor @obligation:rule-entity-creation.ReactorExportsAsMainReactor.1 @obligation:rule-failure.FederationExportsAsFederatedReactor.1
  Scenario: rule ReactorExportsAsMainReactor, FederationExportsAsFederatedReactor — a hand-written Scala reactor round-trips through the parser and the validator
    Given the Scala program "Top": a main reactor with a child Hello that has a timer t(0, 10 ms), a counter state n and a reaction that counts and sets out
    When the LF exporter exports it
    Then the exported LF declares the reactor classes "Hello, Top"
    And the exported LF contains these lines:
      """
      main reactor Top
      timer t(0, 10 ms)
      n.update(_ + 1)
      """
    And the exported LF does not contain "coordination"
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.WatchdogIsExported
  Scenario: rule WatchdogIsExported — a watchdog exports with its timeout and effects, and validates
    Given the Scala program "Dog": a reactor with a logical action a, a watchdog w(5 ms) whose handler schedules a, a reaction that starts w at startup, and reactions to w and to a
    When the LF exporter exports it
    Then the exported LF contains these lines:
      """
      watchdog w(5 ms) -> a
      reaction(startup) -> w
      reaction(w)
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.FailingFederatePolicyIsExported @obligation:rule-failure.DefaultFederatePolicyIsNotExported.1
  Scenario: rule FailingFederatePolicyIsExported, DefaultFederatePolicyIsNotExported — a FailFederate federate exports @on_unhandled_fault and generates back with it
    Given the Scala program "FailingFed": a federation with federate a of class One with onUnhandledFault FailFederate, federate b of class Dst with the default policy, and a link a.out to b.in
    When the LF exporter exports it
    Then the exported LF contains "@on_unhandled_fault(\"fail_federate\")\n  a = new One()"
    And the exported LF does not contain "stop_federation"
    When the LF validator checks the program
    Then the validator reports no errors
    When the Scala generator generates the program
    Then the generated Scala contains "val a: Federate[One] = federateNamed[One](\"a\", One(), Host.local, None, onUnhandledFault = OnUnhandledFault.FailFederate)"
    And the generated Scala contains "val b: Federate[Dst] = federateNamed[Dst](\"b\", Dst(), Host.local, None)"

  @obligation:rule-success.DefaultFederatePolicyIsNotExported @obligation:rule-failure.FailingFederatePolicyIsExported.1
  Scenario: rule DefaultFederatePolicyIsNotExported, FailingFederatePolicyIsExported — a federate with the default policy writes no @on_unhandled_fault and generates back with the default
    Given the Scala program "OneFed": a federation with one federate a of class One and the default policy
    When the LF exporter exports it
    Then the exported LF does not contain "@on_unhandled_fault"
    When the Scala generator generates the program
    Then the generated Scala does not contain "onUnhandledFault"

  @obligation:rule-success.EnclaveIsExported
  Scenario: rule EnclaveIsExported — an enclave child keeps the @enclave attribute
    Given the Scala program "EnclaveTop": a main reactor with an enclave child s of class Leaf
    When the LF exporter exports it
    Then the exported LF contains "@enclave\n  s = new Leaf()"
    And the exported LF does not contain "@maxwait"

  @obligation:rule-success.EnclaveIsExported
  Scenario: rule EnclaveIsExported — an enclave with a maxwait exports @maxwait
    Given the Scala program "MaxwaitTop": a main reactor with an enclave child a with maxwait 20 ms
    When the LF exporter exports it
    Then the exported LF contains "@maxwait(20 ms)"
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.DeadlineFaultIsExported @obligation:rule-success.SupervisorIsExported
  Scenario: rule DeadlineFaultIsExported — @deadline_fault and @supervise export, and elaborate back
    Given the Scala program "FaultTop": a main reactor that supervises a child r whose timer reaction has a deadline fault of 3 ms
    When the LF exporter exports it
    Then the exported LF contains these lines:
      """
      @deadline_fault
      @supervise(children = "r")
      """
    When the elaborator assembles the program
    Then reaction "main.r.reaction_1" turns a missed deadline into a fault

  @obligation:rule-failure.DeadlineFaultIsExported.1
  Scenario: rule DeadlineFaultIsExported — a plain deadline has no @deadline_fault
    Given the Scala program "DeadlineTop": a main reactor with a child r whose timer reaction has a deadline of 3 ms with a handler
    When the LF exporter exports it
    Then the exported LF contains "deadline(3 ms)"
    And the exported LF does not contain "@deadline_fault"

  @obligation:rule-success.PhysicalReactionIsExported
  Scenario: rule PhysicalReactionIsExported — a reaction with physical time exports @physical, and generates back
    Given the Scala program "PhysicalTop": a main reactor whose second timer reaction sleeps withPhysicalTime
    When the LF exporter exports it
    Then the exported LF contains "@physical"
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-failure.PhysicalReactionIsExported.1
  Scenario: rule PhysicalReactionIsExported — a logical reaction has no @physical
    Given the Scala program "DeadlineTop": a main reactor with a child r whose timer reaction has a deadline of 3 ms with a handler
    When the LF exporter exports it
    Then the exported LF does not contain "@physical"

  @obligation:invariant.ExportRoundTrips
  Scenario: invariant ExportRoundTrips — every exported program parses back to its model, validates and generates back
    Then every Scala program of these scenarios, exported to LF, parses back to the exported model, validates without errors, and generates back

  @obligation:invariant.ExportKeepsLevels
  Scenario: invariant ExportKeepsLevels — for any network, the exported LF validates and elaborates to the same levels
    Then for any random network, the LF exported from the Scala network validates and has the levels of the Scala network
