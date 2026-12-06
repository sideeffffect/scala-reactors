Feature: LF to Scala generator
  `lfs gen-scala` turns an LF file with `target Scala` into Scala source on the runtime DSL: one
  class per reactor class, a main object, federations, enclaves and supervisors.
  Spec: specs/023-lf-scala-generator.allium. Document: docs/features/023-lf-scala-generator.md.

  @obligation:rule-success.NonScalaTargetIsRejected @obligation:rule-entity-creation.NonScalaTargetIsRejected.1 @obligation:rule-failure.ScalaSourceIsEmitted.1
  Scenario: rule NonScalaTargetIsRejected — a program with target C is not generated
    Given the LF program for the tools:
      """
      target C
      reactor Src { output out: int  reaction(startup) -> out {= out.set(1) =} }
      reactor Dst { input in: int  reaction(in) {= () =} }
      main reactor { s = new Src()  d = new Dst()  s.out -> d.in }
      """
    When the Scala generator generates the program
    Then the Scala generator fails with an error that mentions "only `target Scala` can be generated"

  @obligation:rule-failure.NonScalaTargetIsRejected.1 @obligation:rule-success.ScalaSourceIsEmitted @obligation:rule-entity-creation.ScalaSourceIsEmitted.1 @obligation:invariant.SourceUsesRequestedPackage
  Scenario: rule ScalaSourceIsEmitted — classes, a main object and the package
    Given the LF program for the tools:
      """
      target Scala
      reactor Src { output out: int  reaction(startup) -> out {= out.set(1) =} }
      reactor Dst { input in: int  reaction(in) {= () =} }
      main reactor Pipeline { s = new Src()  d = new Dst()  s.out -> d.in }
      """
    When the Scala generator generates the program in package "my.pkg"
    Then the generated Scala contains these lines:
      """
      package my.pkg
      class Src
      class Dst
      class Pipeline
      object PipelineMain:
      def main(args: Array[String]): Unit = my.runtime.LfMain.run(program(), config, args)
      """

  @obligation:rule-failure.FederatedReactorBecomesFederation.1 @obligation:rule-success.CoordinationDefaultsToDecentralized @obligation:config-default.default_coordination @obligation:rule-success.FederateKeepsHostAndMaxwait @obligation:rule-failure.FederateKeepsHostAndMaxwait.1 @obligation:rule-success.TardyHandlerIsGenerated
  Scenario: rule CoordinationDefaultsToDecentralized — a federated reactor with at, @maxwait, @absent_after and tardy
    Given the LF program for the tools:
      """
      target Scala
      reactor Src { output out: int  reaction(startup) -> out {= out.set(1) =} }
      reactor Dst { input in: int  reaction(in) {= () =} tardy {= println(intendedTag(in)) =} }
      federated reactor Fed at 10.0.0.1:15100 {
        @maxwait(10 ms) s = new Src() at user@10.0.0.2:15101;
        @maxwait(forever) d = new Dst() at [::1]:15102;
        @absent_after(forever) s.out -> d.in after 5 ms
      }
      """
    When the Scala generator generates the program
    Then the generated Scala contains these lines:
      """
      class Fed() extends Federation(Coordination.Decentralized, Host("10.0.0.1", 15100)), Fed.Body
      trait Body extends Federation:
      val s = federateNamed("s", Src(), Host("10.0.0.2", 15101), Some(10.ms))
      val d = federateNamed("d", Dst(), Host("::1", 15102), None)
      link(s.out(_.out), d.in(_.in), Some(5.ms), absentAfter = Duration.Forever)
      }.tardy {
      LfMain.runFederation(program(), config, args)
      """

  @obligation:rule-success.FederatedReactorBecomesFederation @obligation:rule-failure.CoordinationDefaultsToDecentralized.1
  Scenario: rule FederatedReactorBecomesFederation — the target property coordination: centralized
    Given the LF program for the tools:
      """
      target Scala { coordination: centralized }
      reactor Src { output out: int  reaction(startup) -> out {= out.set(1) =} }
      reactor Dst { input in: int  reaction(in) {= () =} }
      federated reactor Fed { s = new Src()  d = new Dst()  s.out -> d.in }
      """
    When the Scala generator generates the program
    Then the generated Scala contains "Federation(Coordination.Centralized"
    And the generated Scala does not contain "coordination"

  @obligation:rule-failure.FederateKeepsHostAndMaxwait.2
  Scenario: rule FederateKeepsHostAndMaxwait — a federate without @maxwait and at has no bound and a local host
    Given the LF program for the tools:
      """
      target Scala
      reactor A { output out: int }
      reactor B { input in: int }
      federated reactor { a = new A()  b = new B()  a.out -> b.in }
      """
    When the Scala generator generates the program
    Then the generated Scala contains "val a = federateNamed(\"a\", A(), Host.local, None)"

  @obligation:rule-success.FederationHoldsOnlyFederates @obligation:rule-entity-creation.FederationHoldsOnlyFederates.1
  Scenario: rule FederationHoldsOnlyFederates — a reaction in a federated reactor is an error
    Given the LF program for the tools:
      """
      target Scala
      federated reactor { reaction(startup) {= () =} }
      """
    When the Scala generator generates the program
    Then the Scala generator fails with an error that mentions "only federates"

  @obligation:rule-failure.FederationHoldsOnlyFederates.1 @obligation:rule-failure.BankOfFederatesIsError.1 @obligation:rule-failure.BankOfFederatesIsError.2
  Scenario: rule FederationHoldsOnlyFederates — single federates and a connection between them are valid
    Given the LF program for the tools:
      """
      target Scala
      reactor A { output out: int }
      reactor B { input in: int }
      federated reactor { a = new A()  b = new B()  a.out -> b.in }
      """
    When the Scala generator generates the program
    Then the Scala generator reports no errors

  @obligation:rule-success.BankOfFederatesIsError @obligation:rule-entity-creation.BankOfFederatesIsError.1 @obligation:rule-failure.ScalaSourceIsEmitted.2
  Scenario: rule BankOfFederatesIsError — a bank of federates is an error, and no source is emitted
    Given the LF program for the tools:
      """
      target Scala
      reactor A { }
      federated reactor { a = new[2] A() }
      """
    When the Scala generator generates the program
    Then the Scala generator fails with an error that mentions "bank of federates"

  @obligation:rule-success.EnclaveMaxwaitIsGenerated
  Scenario: rule EnclaveMaxwaitIsGenerated — @maxwait on an enclave and on an enclave bank
    Given the LF program for the tools:
      """
      target Scala
      reactor A { timer t(0, 10 ms)  reaction(t) {= () =} }
      main reactor { @enclave @maxwait(20 ms) a = new A()  @enclave @maxwait(5 ms) b = new[2] A() }
      """
    When the Scala generator generates the program
    Then the generated Scala contains these lines:
      """
      enclaveNamed("a", A(), Some(Duration.nanos(20000000L)))
      enclaveBankNamed("b", 2, Some(Duration.nanos(5000000L)))
      """

  @obligation:rule-failure.EnclaveMaxwaitIsGenerated.1
  Scenario: rule EnclaveMaxwaitIsGenerated — an enclave without @maxwait has no bound
    Given the LF program for the tools:
      """
      target Scala
      reactor A { timer t(0, 10 ms)  reaction(t) {= () =} }
      main reactor { @enclave a = new A() }
      """
    When the Scala generator generates the program
    Then the generated Scala contains "val a = enclaveNamed(\"a\", A())"

  @obligation:rule-success.SuperviseIsGenerated
  Scenario: rule SuperviseIsGenerated — @supervise becomes superviseNamed with the strategy
    Given the LF program for the tools:
      """
      target Scala
      reactor W { timer t(0, 10 ms)  watchdog wd(20 ms) {= =}  reaction(t) -> wd {= wd.start() =} }
      main reactor {
        a = new W()
        b = new[2] W()
        initial mode Up { }
        mode Down { }
        @supervise(children = "a, b", scope = "rest_for_one", restart_after = 5 ms, max_restarts = 3,
          within = 1 sec, watch = "a.wd, b.wd", on_watchdog_expired = "reset(Down)", on_crashed = "resume")
        logical action sup: Vector<Fault>
        reaction(sup) {= () =}
      }
      """
    When the Scala generator generates the program
    Then the generated Scala contains these lines:
      """
      val sup = superviseNamed("sup", Vector(a) ++ b.members, Strategy(
      RestartScope.RestForOne
      Vector(a.wd) ++ b.members.map(_.wd)
      FaultKind.WatchdogExpired -> Directive.Switch(Down.reset)
      """

  @obligation:rule-failure.SuperviseIsGenerated.1
  Scenario: rule SuperviseIsGenerated — a bad @supervise attribute is an error
    Given the LF program for the tools:
      """
      target Scala
      reactor W { }
      main reactor { a = new W()  @supervise(children = "a", scope = "one_for_some") logical action s: Vector<Fault> }
      """
    When the Scala generator generates the program
    Then the Scala generator fails with an error that mentions "unknown scope"

  @obligation:rule-success.PhysicalActionImpliesKeepalive @obligation:rule-entity-creation.PhysicalActionImpliesKeepalive.1 @obligation:rule-failure.KeepaliveFromTarget.1
  Scenario: rule PhysicalActionImpliesKeepalive — a physical action without the keepalive property sets keepalive, with a warning (as lfc)
    Given the LF program for the tools:
      """
      target Scala
      reactor Sensor {
        physical action a: Int
        reaction(a) {= () =}
      }
      main reactor Main { s = new Sensor() }
      """
    When the Scala generator generates the program
    Then the generated Scala contains "val config: RunConfig = RunConfig(keepalive = true)"
    And the generated Scala contains "// keepalive = true because of the physical action a (as lfc)"
    And the Scala generator warns "Setting keepalive to true because of the physical action a."

  @obligation:rule-failure.PhysicalActionImpliesKeepalive.1 @obligation:rule-success.KeepaliveFromTarget
  Scenario: rule KeepaliveFromTarget — an explicit keepalive: false is kept, also with a physical action
    Given the LF program for the tools:
      """
      target Scala { keepalive: false }
      main reactor Main {
        physical action a: Int
        reaction(a) {= () =}
      }
      """
    When the Scala generator generates the program
    Then the generated Scala contains "val config: RunConfig = RunConfig(keepalive = false)"
    And the Scala generator gives no warning about keepalive

  @obligation:rule-failure.PhysicalActionImpliesKeepalive.2
  Scenario: rule PhysicalActionImpliesKeepalive — without a physical action keepalive stays off
    Given the LF program for the tools:
      """
      target Scala
      main reactor Main {
        logical action a: Int
        reaction(startup) -> a {= a.schedule(1) =}
        reaction(a) {= () =}
      }
      """
    When the Scala generator generates the program
    Then the generated Scala contains "val config: RunConfig = RunConfig()"
    And the Scala generator gives no warning about keepalive

  @obligation:rule-failure.PhysicalActionImpliesKeepalive.2
  Scenario: rule PhysicalActionImpliesKeepalive — a connection between enclaves does not set keepalive (as lfc: its check runs before the enclave transformation)
    Given the LF program for the tools:
      """
      target Scala
      reactor Src {
        output out: Int
        timer t(1 msec)
        reaction(t) -> out {= out.set(42) =}
      }
      reactor Snk {
        input in: Int
        reaction(in) {= () =}
      }
      main reactor Main {
        @enclave src = new Src()
        sink = new Snk()
        src.out -> sink.in
      }
      """
    When the Scala generator generates the program
    Then the generated Scala contains "enclaveNamed("
    And the generated Scala contains "val config: RunConfig = RunConfig()"
    And the Scala generator gives no warning about keepalive
