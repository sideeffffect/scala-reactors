Feature: LF to Scala generator
  `lfs gen-scala` turns an LF file with `target Scala` into Scala source on the runtime DSL: one
  class per reactor class, a main object, federations, enclaves and supervisors.
  Spec: specs/023-lf-scala-generator.allium. Document: docs/features/023-lf-scala-generator.md.

  @obligation:rule-success.NonScalaTargetIsRejected @obligation:rule-entity-creation.NonScalaTargetIsRejected.1 @obligation:rule-failure.ScalaSourceIsEmitted.1
  Scenario: rule NonScalaTargetIsRejected, ScalaSourceIsEmitted — a program with target C is not generated
    Given the LF program for the tools:
      """
      target C
      reactor Src { output out: int  reaction(startup) -> out {= out.set(1) =} }
      reactor Dst { input in: int  reaction(in) {= () =} }
      main reactor { s = new Src()  d = new Dst()  s.out -> d.in }
      """
    When the Scala generator generates the program
    Then the Scala generator fails with an error that mentions "only `target Scala` can be generated"

  @obligation:rule-failure.NonScalaTargetIsRejected.1
  Scenario: rule NonScalaTargetIsRejected — a program with target Scala is generated without an error
    Given the LF program for the tools:
      """
      target Scala
      main reactor Pipeline { }
      """
    When the Scala generator generates the program
    Then the Scala generator reports no errors

  @obligation:rule-success.ScalaSourceIsEmitted @obligation:rule-entity-creation.ScalaSourceIsEmitted.1 @obligation:invariant.SourceUsesRequestedPackage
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
      import language.experimental.safe
      def main(args: Array[String]): Unit = my.runtime.LfMain.run(program(), config, args.toList)
      """

  @obligation:rule-success.CoordinationDefaultsToCentralized @obligation:config-default.default_coordination @obligation:rule-failure.FederatedReactorBecomesFederation.1
  Scenario: rule CoordinationDefaultsToCentralized, FederatedReactorBecomesFederation — without the coordination property a federated reactor is centralized, as LF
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
      class Fed() extends Federation(Coordination.Centralized, Host("10.0.0.1", 15100)), Fed.Body
      trait Body extends Federation:
      link(s.out(_.out), d.in(_.in), Some(5.ms), absentAfter = Duration.Forever)
      LfMain.runFederation(program(), config, args.toList)
      """

  @obligation:rule-success.FederateKeepsHostAndMaxwait @obligation:rule-failure.FederateKeepsHostAndMaxwait.1
  Scenario: rule FederateKeepsHostAndMaxwait — at and @maxwait give the host and the bound; @maxwait(forever) gives no bound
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
      val s: Federate[Src] = federateNamed[Src]("s", Src(), Host("10.0.0.2", 15101), Some(10.ms))
      val d: Federate[Dst] = federateNamed[Dst]("d", Dst(), Host("::1", 15102), None)
      """

  @obligation:rule-success.PhysicalAttributeGivesPhysicalTime
  Scenario: rule PhysicalAttributeGivesPhysicalTime — a reaction with @physical may sleep and read physical time
    Given the LF program for the tools:
      """
      target Scala
      main reactor Busy {
        timer t
        reaction(t) {= () =}
        @physical
        reaction(t) {= sleep(1.ms) =}
      }
      """
    When the Scala generator generates the program
    Then the generated Scala contains "reaction(t).withPhysicalTime {"
    And the Scala generator reports no errors

  @obligation:rule-success.TardyHandlerIsGenerated
  Scenario: rule TardyHandlerIsGenerated — a tardy handler becomes a tardy handler of the reaction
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
    Then the generated Scala contains "}.tardy {"

  @obligation:rule-success.FederatedReactorBecomesFederation @obligation:rule-failure.CoordinationDefaultsToCentralized.1
  Scenario: rule FederatedReactorBecomesFederation, CoordinationDefaultsToCentralized — the target property coordination: decentralized
    Given the LF program for the tools:
      """
      target Scala { coordination: decentralized }
      reactor Src { output out: int  reaction(startup) -> out {= out.set(1) =} }
      reactor Dst { input in: int  reaction(in) {= () =} }
      federated reactor Fed { s = new Src()  d = new Dst()  s.out -> d.in }
      """
    When the Scala generator generates the program
    Then the generated Scala contains "Federation(Coordination.Decentralized"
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
    Then the generated Scala contains "val a: Federate[A] = federateNamed[A](\"a\", A(), Host.local, None)"

  @obligation:rule-success.FederateKeepsUnhandledFaultPolicy
  Scenario: rule FederateKeepsUnhandledFaultPolicy — @on_unhandled_fault("fail_federate") gives OnUnhandledFault.FailFederate
    Given the LF program for the tools:
      """
      target Scala
      reactor A { output out: int }
      reactor B { input in: int }
      federated reactor { @maxwait(10 ms) @on_unhandled_fault("fail_federate") a = new A()  b = new B()  a.out -> b.in }
      """
    When the Scala generator generates the program
    Then the generated Scala contains "val a: Federate[A] = federateNamed[A](\"a\", A(), Host.local, Some(10.ms), onUnhandledFault = OnUnhandledFault.FailFederate)"
    And the generated Scala contains "val b: Federate[B] = federateNamed[B](\"b\", B(), Host.local, None)"

  @obligation:rule-failure.FederateKeepsUnhandledFaultPolicy.1
  Scenario: rule FederateKeepsUnhandledFaultPolicy — "stop_federation" and no attribute give the default policy
    Given the LF program for the tools:
      """
      target Scala
      reactor A { output out: int }
      reactor B { input in: int }
      federated reactor { @on_unhandled_fault("stop_federation") a = new A()  b = new B()  a.out -> b.in }
      """
    When the Scala generator generates the program
    Then the generated Scala contains "val a: Federate[A] = federateNamed[A](\"a\", A(), Host.local, None)"
    And the generated Scala does not contain "onUnhandledFault"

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
  Scenario: rule FederationHoldsOnlyFederates, BankOfFederatesIsError — single federates and a connection between them are valid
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
  Scenario: rule BankOfFederatesIsError, ScalaSourceIsEmitted — a bank of federates is an error, and no source is emitted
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
    Then the generated Scala contains "val a: A^ = enclaveNamed(\"a\", A())"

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
      val sup: LogicalAction[Vector[Fault]]^ = superviseNamed("sup", Vector(a) ++ b.members, Strategy(
      RestartScope.RestForOne
      Vector(a.wd) ++ b.watchdogsNamed("wd")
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
  Scenario: rule PhysicalActionImpliesKeepalive, KeepaliveFromTarget — a physical action without the keepalive property sets keepalive, with a notice (as lfc; info here)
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
    And the Scala generator informs "Setting keepalive to true because of the physical action a."

  @obligation:rule-success.FederatedProgramKeepsAlive @obligation:rule-failure.PhysicalActionImpliesKeepalive.3
  Scenario: rule FederatedProgramKeepsAlive, PhysicalActionImpliesKeepalive — a federated program runs with keepalive = true; a physical action gives no notice (as lfc FedGenerator)
    Given the LF program for the tools:
      """
      target Scala
      reactor Sensor { physical action a: int  output out: int  reaction(a) -> out {= () =} }
      reactor Dst { input in: int  reaction(in) {= () =} }
      federated reactor Fed { s = new Sensor()  d = new Dst()  s.out -> d.in }
      """
    When the Scala generator generates the program
    Then the generated Scala contains "val config: RunConfig = RunConfig(keepalive = true)"
    And the generated Scala contains "// keepalive = true for a federated program (as lfc)"
    And the Scala generator says nothing about keepalive

  @obligation:rule-failure.KeepaliveFromTarget.2
  Scenario: rule FederatedProgramKeepsAlive, KeepaliveFromTarget — keepalive: false in a federated program is overridden (as lfc FedGenerator)
    Given the LF program for the tools:
      """
      target Scala { keepalive: false, timeout: 1 sec }
      reactor Src { output out: int  reaction(startup) -> out {= out.set(1) =} }
      reactor Dst { input in: int  reaction(in) {= () =} }
      federated reactor Fed { s = new Src()  d = new Dst()  s.out -> d.in }
      """
    When the Scala generator generates the program
    Then the generated Scala contains "val config: RunConfig = RunConfig(timeout = Some(1.sec), keepalive = true)"

  @obligation:rule-failure.PhysicalActionImpliesKeepalive.1 @obligation:rule-success.KeepaliveFromTarget
  Scenario: rule KeepaliveFromTarget, PhysicalActionImpliesKeepalive — an explicit keepalive: false is kept, also with a physical action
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
    And the Scala generator says nothing about keepalive

  @obligation:rule-failure.PhysicalActionImpliesKeepalive.2 @obligation:rule-failure.FederatedProgramKeepsAlive.1
  Scenario: rule PhysicalActionImpliesKeepalive, FederatedProgramKeepsAlive — without a physical action keepalive stays off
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
    And the Scala generator says nothing about keepalive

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
    And the Scala generator says nothing about keepalive

  # Links between federates: physical `after`, serializers, STP/STAA (upstream FedASTUtils.findMaxSTAA).

  @obligation:rule-success.StpHandlerIsTardy @obligation:rule-success.StpValueIsAbsentAfterFallback
  Scenario: rule StpValueIsAbsentAfterFallback — a link without @absent_after waits for the largest STP/STAA value of the reactions that react to its port
    Given the LF program for the tools:
      """
      target Scala { coordination: decentralized }
      reactor Src { output out: int  reaction(startup) -> out {= out.set(1) =} }
      reactor Waits(stp: time = 500 ms) {
        input in: int
        reaction(in) {= () =} STP(stp) {= println("late") =}
        reaction(in) {= () =} STP(20 ms) {= () =}
      }
      reactor Reader { input in: int  reaction(startup) in {= () =} STP(60 ms) {= () =} }
      reactor Inner { input in: int  reaction(in) {= () =} STAA(30 ms) {= () =} }
      reactor Box { input in: int  k = new Inner()  in -> k.in }
      federated reactor Fed {
        s = new Src()  w = new Waits(stp = 200 ms)  r = new Reader()  b = new Box()
        s.out -> w.in
        s.out -> r.in
        s.out -> b.in
      }
      """
    When the Scala generator generates the program
    Then the generated Scala contains these lines:
      """
      }.tardy {
      println("late")
      link(s.out(_.out), w.in(_.in), None, absentAfter = Duration.nanos(200000000L))
      link(s.out(_.out), r.in(_.in), None, absentAfter = Duration.nanos(60000000L))
      link(s.out(_.out), b.in(_.in), None, absentAfter = Duration.nanos(30000000L))
      """

  @obligation:rule-success.ExplicitAbsentAfterIsKept @obligation:rule-failure.StpValueIsAbsentAfterFallback.1 @obligation:rule-failure.ExplicitAbsentAfterIsKept.1
  Scenario: rule ExplicitAbsentAfterIsKept, StpValueIsAbsentAfterFallback — @absent_after wins over STP; @absent_after(0) is no attribute (as upstream)
    Given the LF program for the tools:
      """
      target Scala { coordination: decentralized }
      reactor Src { output out: int  reaction(startup) -> out {= out.set(1) =} }
      reactor Waits { input in: int  reaction(in) {= () =} STP(500 ms) {= () =} }
      federated reactor Fed {
        s = new Src()  a = new Waits()  z = new Waits()
        @absent_after(7 ms) s.out -> a.in
        @absent_after(0) s.out -> z.in
      }
      """
    When the Scala generator generates the program
    Then the generated Scala contains these lines:
      """
      link(s.out(_.out), a.in(_.in), None, absentAfter = 7.ms)
      link(s.out(_.out), z.in(_.in), None, absentAfter = Duration.nanos(500000000L))
      """

  @obligation:rule-failure.StpValueIsAbsentAfterFallback.2 @obligation:rule-failure.PhysicalLinkKeepsAfter.1
  Scenario: rule StpValueIsAbsentAfterFallback, PhysicalLinkKeepsAfter — with centralized coordination the STP value is not used; a logical link keeps its after
    Given the LF program for the tools:
      """
      target Scala { coordination: centralized }
      reactor Src { output out: int  reaction(startup) -> out {= out.set(1) =} }
      reactor Waits { input in: int  reaction(in) {= () =} STP(500 ms) {= () =} }
      federated reactor Fed { s = new Src()  w = new Waits()  s.out -> w.in after 5 ms }
      """
    When the Scala generator generates the program
    Then the generated Scala contains "link(s.out(_.out), w.in(_.in), Some(5.ms))"
    And the generated Scala does not contain "absentAfter"
    And the generated Scala does not contain "linkPhysical"

  @obligation:rule-success.PhysicalLinkKeepsAfter @obligation:rule-failure.AbsentAfterOnPhysicalLinkIsError.1 @obligation:rule-failure.UnsupportedSerializerIsError.1
  Scenario: rule PhysicalLinkKeepsAfter, AbsentAfterOnPhysicalLinkIsError, UnsupportedSerializerIsError — a physical link keeps its after; serializer "native" is the Codec in scope
    Given the LF program for the tools:
      """
      target Scala
      reactor Src { output out: int  output out2: int  reaction(startup) -> out, out2 {= out.set(1) =} }
      reactor Dst { input in: int  input in2: int  reaction(in, in2) {= () =} }
      federated reactor Fed {
        s = new Src()  d = new Dst()
        s.out ~> d.in after 100 ms
        s.out2 -> d.in2 serializer "native"
      }
      """
    When the Scala generator generates the program
    Then the Scala generator reports no errors
    And the generated Scala contains these lines:
      """
      linkPhysical(s.out(_.out), d.in(_.in), Some(100.ms))
      link(s.out(_.out2), d.in(_.in2), None)
      """

  @obligation:rule-success.AbsentAfterOnPhysicalLinkIsError @obligation:rule-entity-creation.AbsentAfterOnPhysicalLinkIsError.1
  Scenario: rule AbsentAfterOnPhysicalLinkIsError — @absent_after on a physical link is an error
    Given the LF program for the tools:
      """
      target Scala
      reactor Src { output out: int  reaction(startup) -> out {= out.set(1) =} }
      reactor Dst { input in: int  reaction(in) {= () =} }
      federated reactor Fed { s = new Src()  d = new Dst()  @absent_after(5 ms) s.out ~> d.in }
      """
    When the Scala generator generates the program
    Then the Scala generator fails with an error that mentions "@absent_after has no effect on a physical link"

  @obligation:rule-success.UnsupportedSerializerIsError @obligation:rule-entity-creation.UnsupportedSerializerIsError.1
  Scenario Outline: rule UnsupportedSerializerIsError — serializer "<s>" on a link is an error
    Given the LF program for the tools:
      """
      target Scala
      reactor Src { output out: int  reaction(startup) -> out {= out.set(1) =} }
      reactor Dst { input in: int  reaction(in) {= () =} }
      federated reactor Fed { s = new Src()  d = new Dst()  s.out -> d.in serializer "<s>" }
      """
    When the Scala generator generates the program
    Then the Scala generator fails with an error that mentions "serializer <s> is not supported"

    Examples:
      | s     |
      | proto |
      | ros2  |

  # Generated, compiled and run: modules/examples-common/lf/generator/*.lf, built by the family's
  # examples module (as in 027-examples).

  @obligation:rule-success.PhysicalLinkKeepsAfter
  Scenario: rule PhysicalLinkKeepsAfter — run: a physical link after 100 ms tags the value 100 ms after its arrival; a native link carries its value
    When the example "generator/PhysicalLinkAfter" runs
    # Physical by nature: the tag is the arrival time (any time before 900 ms) plus 100 ms.
    Then the example port "main.d.got" carries one value from 100 to 1000
    And the example port "main.d.got2" carries the values:
      | 2 |

  @obligation:rule-success.FederateKeepsUnhandledFaultPolicy
  Scenario: rule FederateKeepsUnhandledFaultPolicy — run: a federate with @on_unhandled_fault("fail_federate") fails alone; the other federate counts to the timeout
    When the example "generator/FailingFederate" runs and federate "f" fails alone with an error containing "crash at 10 ms"
    Then the example port "main.c.got" carries, at times in ms:
      | 0  | 1 |
      | 10 | 2 |
      | 20 | 3 |
      | 30 | 4 |
      | 40 | 5 |
      | 50 | 6 |

  @obligation:rule-success.StpValueIsAbsentAfterFallback @obligation:rule-success.StpHandlerIsTardy
  Scenario: rule StpValueIsAbsentAfterFallback — run: STP(2 s) waits for a slow federate; STAA(0) does not, and its handler runs
    # Physical by nature: n must pass tag 0 within the 300 ms busy-wait of s; w waits 2 s for it.
    Then the links of the example "generator/StpFallback" have absent_after 2 s, 0 ms
    When the example "generator/StpFallback" runs
    Then the example port "main.w.got" carries the values:
      | on time |
    And the example port "main.n.got" carries the values:
      | tardy |
