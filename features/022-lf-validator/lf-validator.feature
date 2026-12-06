Feature: LF validator and elaborator
  The validator checks an LF program: references, connection directions, causality loops, time
  units, modes, watchdogs and the supervision attributes. The elaborator turns the classes into
  reactor instances and assembles them with the runtime, so levels and loops come from the same
  code that runs programs.
  Spec: specs/022-lf-validator.allium. Document: docs/features/022-lf-validator.md.

  @obligation:invariant.LevelsFollowDataPath
  Scenario: a valid pipeline has no errors, and its levels follow the data path
    Given the LF program for the tools:
      """
      target Scala
      reactor Src { output out: int  reaction(startup) -> out {= out.set(1) =} }
      reactor Dst { input in: int  reaction(in) {= () =} }
      main reactor { s = new Src()  d = new Dst()  s.out -> d.in }
      """
    When the LF validator checks the program
    Then the validator reports no errors
    When the elaborator assembles the program
    Then reaction "main.s.reaction_1" has a lower level than reaction "main.d.reaction_1"

  @obligation:rule-success.UnknownPortIsError @obligation:rule-entity-creation.UnknownPortIsError.1
  Scenario: rule UnknownPortIsError — a connection to a port that does not exist is an error
    Given the LF program for the tools:
      """
      target Scala
      reactor A { output out: int }
      main reactor { a = new A()  b = new A()  a.nope -> b.out }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "unknown port a.nope"

  @obligation:rule-failure.UnknownPortIsError.1
  Scenario: rule UnknownPortIsError — ports that exist are not unknown
    Given the LF program for the tools:
      """
      target Scala
      reactor A { output out: int }
      reactor B { input in: int }
      main reactor { a = new A()  b = new B()  a.out -> b.in }
      """
    When the LF validator checks the program
    Then the validator reports no error that mentions "unknown port"
    And the validator reports no errors

  @obligation:rule-success.ConnectionDirectionIsChecked @obligation:rule-entity-creation.ConnectionDirectionIsChecked.1
  Scenario: rule ConnectionDirectionIsChecked — an output to an output is an error
    Given the LF program for the tools:
      """
      target Scala
      reactor A { output out: int }
      main reactor { a = new A()  b = new A()  a.out -> b.out }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "b.out (child-out) cannot be on the right of a connection"

  @obligation:rule-failure.ConnectionDirectionIsChecked.1
  Scenario: rule ConnectionDirectionIsChecked — an unknown port has no direction error
    Given the LF program for the tools:
      """
      target Scala
      reactor A { output out: int }
      main reactor { a = new A()  b = new A()  a.nope -> b.out }
      """
    When the LF validator checks the program
    Then the validator reports no error that mentions "a.nope ("

  @obligation:rule-failure.ConnectionDirectionIsChecked.2
  Scenario: rule ConnectionDirectionIsChecked — an input of the container to an output of the container is valid
    Given the LF program for the tools:
      """
      target Scala
      reactor Relay { input in: int  output out: int  in -> out }
      main reactor { r = new Relay() }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.CausalityLoopIsError @obligation:rule-entity-creation.CausalityLoopIsError.1
  Scenario: rule CausalityLoopIsError — a cycle without delay is a causality loop
    Given the LF program for the tools:
      """
      target Scala
      reactor P { input in: int  output out: int  reaction(in) -> out {= out.set(in.get) =} }
      main reactor { a = new P()  b = new P()  a.out -> b.in  b.out -> a.in }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "causality loop"

  @obligation:rule-failure.CausalityLoopIsError.1
  Scenario: rule CausalityLoopIsError — an after delay on the cycle breaks the loop
    Given the LF program for the tools:
      """
      target Scala
      reactor P { input in: int  output out: int  reaction(in) -> out {= out.set(in.get) =} }
      main reactor { a = new P()  b = new P()  a.out -> b.in  b.out -> a.in after 1 ms }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.BadTimeUnitIsError @obligation:rule-entity-creation.BadTimeUnitIsError.1
  Scenario: rule BadTimeUnitIsError — an unknown time unit is an error
    Given the LF program for the tools:
      """
      target Scala
      main reactor { timer t(0, 10 parsecs) }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "parsecs"

  @obligation:rule-failure.BadTimeUnitIsError.1 @obligation:config-default.time_units
  Scenario: rule BadTimeUnitIsError — every LF time unit is valid
    Then every LF time unit is valid in a timer, an after delay and a deadline

  @obligation:rule-success.InitialModeCountIsChecked @obligation:rule-entity-creation.InitialModeCountIsChecked.1
  Scenario: rule InitialModeCountIsChecked — two initial modes are an error
    Given the LF program for the tools:
      """
      target Scala
      main reactor {
        initial mode A { reaction(startup) {= () =} }
        initial mode B { reaction(startup) {= () =} }
      }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "exactly one initial mode"

  Scenario: rule InitialModeCountIsChecked — modes without an initial mode are an error
    Given the LF program for the tools:
      """
      target Scala
      main reactor {
        mode A { reaction(startup) {= () =} }
        mode B { reaction(startup) {= () =} }
      }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "exactly one initial mode"

  @obligation:rule-failure.InitialModeCountIsChecked.1
  Scenario: rule InitialModeCountIsChecked — a reactor without modes needs no initial mode
    Given the LF program for the tools:
      """
      target Scala
      main reactor { reaction(startup) {= () =} }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-failure.InitialModeCountIsChecked.2
  Scenario: rule InitialModeCountIsChecked — one initial mode is valid
    Given the LF program for the tools:
      """
      target Scala
      main reactor {
        initial mode A { reaction(startup) -> reset(B) {= () =} }
        mode B { reaction(startup) {= () =} }
      }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.WatchdogEffectMustBeAction @obligation:rule-entity-creation.WatchdogEffectMustBeAction.1
  Scenario: rule WatchdogEffectMustBeAction — a watchdog handler that sets an output is an error
    Given the LF program for the tools:
      """
      target Scala
      main reactor { output o: int  watchdog w(1 ms) -> o {= =} }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "must be an action"

  @obligation:rule-failure.WatchdogEffectMustBeAction.1
  Scenario: rule WatchdogEffectMustBeAction — a watchdog handler that schedules an action is valid
    Given the LF program for the tools:
      """
      target Scala
      main reactor {
        logical action a
        watchdog w(5 ms) -> a {= =}
        reaction(startup) -> w {= w.start() =}
        reaction(w) {= () =}
        reaction(a) {= () =}
      }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.BadSuperviseAttributeIsError
  Scenario Outline: rule BadSuperviseAttributeIsError — a bad @supervise attribute is an error
    Given a supervisor action with the attribute @supervise(<attribute>) over the child "a" of class W in a reactor with the initial mode M
    When the LF validator checks the program
    Then the validator reports an error that mentions "<problem>"

    Examples:
      | attribute                                 | problem            |
      | children = "nope"                         | unknown child nope |
      | children = "a", default = "explode"       | unknown directive  |
      | children = "a", scope = "one_for_some"    | unknown scope      |
      | children = "a", default = "reset(Gone)"   | unknown mode Gone  |
      | scope = "one_for_all"                     | children is missing |
      | children = "a", max_restarts = "x"        | max_restarts       |

  @obligation:rule-failure.BadSuperviseAttributeIsError.1 @obligation:rule-success.SuperviseBuildsSupervisor @obligation:rule-entity-creation.SuperviseBuildsSupervisor.1 @obligation:rule-success.BankElaborates
  Scenario: rule SuperviseBuildsSupervisor — a valid @supervise builds the supervisor and its strategy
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
    When the LF validator checks the program
    Then the validator reports no errors
    When the elaborator assembles the program
    Then the supervisor "sup" supervises "main.a, main.b[0], main.b[1]"
    And the supervisor "sup" watches "main.a.wd, main.b[0].wd, main.b[1].wd"
    And the supervisor "sup" has scope rest_for_one, restart delay 5 ms, at most 3 restarts within 1 sec
    And the supervisor "sup" resumes after a crash and switches mode after an expired watchdog
    And the elaborated program has one action "sup"

  @obligation:rule-failure.SuperviseBuildsSupervisor.1
  Scenario: rule SuperviseBuildsSupervisor — a bad @supervise builds no supervisor
    Given a supervisor action with the attribute @supervise(children = "a", scope = "one_for_some") over the child "a" of class W in a reactor with the initial mode M
    When the elaborator assembles the program
    Then elaboration fails with an error that mentions "unknown scope"

  @obligation:rule-success.MaxwaitNeedsEnclaveOrFederate @obligation:rule-entity-creation.MaxwaitNeedsEnclaveOrFederate.1
  Scenario: rule MaxwaitNeedsEnclaveOrFederate — @maxwait on a plain instance is an error
    Given the LF program for the tools:
      """
      target Scala
      reactor A { }
      main reactor { @maxwait(20 ms) a = new A() }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "@maxwait needs @enclave"

  @obligation:rule-failure.MaxwaitNeedsEnclaveOrFederate.1
  Scenario: rule MaxwaitNeedsEnclaveOrFederate — an instance without @maxwait needs nothing
    Given the LF program for the tools:
      """
      target Scala
      reactor A { }
      main reactor { a = new A() }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-failure.MaxwaitNeedsEnclaveOrFederate.2 @obligation:rule-success.InstanceElaborates @obligation:rule-entity-creation.InstanceElaborates.1 @obligation:rule-failure.InstanceElaborates.1
  Scenario: rule MaxwaitNeedsEnclaveOrFederate — @maxwait on an enclave (and on each bank member) is valid
    Given the LF program for the tools:
      """
      target Scala
      reactor A { timer t(0, 10 ms)  reaction(t) {= () =} }
      main reactor { @enclave @maxwait(20 ms) a = new A()  @enclave @maxwait(5 ms) b = new[2] A() }
      """
    When the LF validator checks the program
    Then the validator reports no errors
    When the elaborator assembles the program
    Then the elaborated reactors with a maxwait are "main.a = 20 ms, main.b[0] = 5 ms, main.b[1] = 5 ms"
    And reactor "main.a" is an enclave
    And there is no elaborated reactor "main.b"

  @obligation:rule-failure.MaxwaitNeedsEnclaveOrFederate.3
  Scenario: rule MaxwaitNeedsEnclaveOrFederate — @maxwait on a federate is valid
    Given the LF program for the tools:
      """
      target Scala
      reactor A { output out: int }
      reactor B { input in: int }
      federated reactor { @maxwait(10 ms) a = new A()  @maxwait(forever) b = new B()  a.out -> b.in }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-failure.BankElaborates.1
  Scenario: rule BankElaborates — @enclave marks every bank member; a plain instance is one reactor
    Given the LF program for the tools:
      """
      target Scala
      reactor S { output o: int  timer t  reaction(t) -> o {= =} }
      reactor K { input i: int  reaction(i) {= =} }
      main reactor {
        @enclave
        s = new S()
        @enclave
        k = new[2] K()
        s.o -> k.i after 1 ms
      }
      """
    When the elaborator assembles the program
    Then the elaborated program has 4 enclaves and 1 connection between enclaves
    And reactor "main.s" is an enclave
    And reactor "main.k[0]" is an enclave
    And reactor "main.k[1]" is an enclave
    And there is no elaborated reactor "main.k"

  @obligation:rule-success.DeadlineFaultMarksReaction
  Scenario: rule DeadlineFaultMarksReaction — @deadline_fault makes a missed deadline a fault
    Given the LF program for the tools:
      """
      target Scala
      reactor R {
        timer t
        @deadline_fault
        reaction(t) {= () =} deadline(3 ms)
      }
      main reactor { r = new R()  @supervise(children = "r") logical action sup: Vector<Fault> }
      """
    When the elaborator assembles the program
    Then reaction "main.r.reaction_1" turns a missed deadline into a fault

  @obligation:rule-failure.DeadlineFaultMarksReaction.1
  Scenario: rule DeadlineFaultMarksReaction — a deadline without the attribute is not a fault
    Given the LF program for the tools:
      """
      target Scala
      reactor R { timer t  reaction(t) {= () =} deadline(3 ms) {= =} }
      main reactor { r = new R() }
      """
    When the elaborator assembles the program
    Then reaction "main.r.reaction_1" does not turn a missed deadline into a fault

  @obligation:invariant.LoopVerdictAgreesWithDsl
  Scenario: invariant LoopVerdictAgreesWithDsl — for any network, the validator finds a loop exactly when the DSL does
    Then for any random network, the validator reports a causality loop exactly when the Scala DSL assembly does

  @obligation:invariant.ElaborationAgreesWithDsl
  Scenario: invariant ElaborationAgreesWithDsl — for any network, elaborated LF and the DSL give the same assembly
    Then for any random network, the elaborated LF and the Scala DSL have the same levels, precedence and connections
