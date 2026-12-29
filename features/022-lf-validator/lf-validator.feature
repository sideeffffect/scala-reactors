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
      reactor Src { output out: int  reaction(startup) -> out {= (s, _) => (s, out := 1) =} }
      reactor Dst { input in: int  reaction(in) {= (s, _) => (s, Effects.none) =} }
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
      reactor P { input in: int  output out: int  reaction(in) -> out {= (s, v) => (s, out := v.get(in)) =} }
      main reactor { a = new P()  b = new P()  a.out -> b.in  b.out -> a.in }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "causality loop"

  @obligation:rule-failure.CausalityLoopIsError.1
  Scenario: rule CausalityLoopIsError — an after delay on the cycle breaks the loop
    Given the LF program for the tools:
      """
      target Scala
      reactor P { input in: int  output out: int  reaction(in) -> out {= (s, v) => (s, out := v.get(in)) =} }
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
    And the validator reports an error that mentions "invalid time unit"

  @obligation:rule-failure.BadTimeUnitIsError.1 @obligation:config-default.time_units
  Scenario: rule BadTimeUnitIsError — every LF time unit of upstream TimeUnit.java is valid
    Then each of these LF time units is valid in a timer, an after delay and a deadline:
      | nsec, nsecs, ns                          |
      | usec, usecs, us                          |
      | msec, msecs, ms                          |
      | sec, secs, s, second, seconds            |
      | min, mins, minute, minutes               |
      | hour, hours, h                           |
      | day, days, d                             |
      | week, wk, weeks                          |

  @obligation:rule-success.InitialModeCountIsChecked @obligation:rule-entity-creation.InitialModeCountIsChecked.1
  Scenario: rule InitialModeCountIsChecked — two initial modes are an error
    Given the LF program for the tools:
      """
      target Scala
      main reactor {
        initial mode A { reaction(startup) {= (s, _) => (s, Effects.none) =} }
        initial mode B { reaction(startup) {= (s, _) => (s, Effects.none) =} }
      }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "A modal reactor can only have one initial mode."

  @obligation:rule-success.InitialModeCountIsChecked
  Scenario: rule InitialModeCountIsChecked — modes without an initial mode are an error
    Given the LF program for the tools:
      """
      target Scala
      main reactor {
        mode A { reaction(startup) {= (s, _) => (s, Effects.none) =} }
        mode B { reaction(startup) {= (s, _) => (s, Effects.none) =} }
      }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Every modal reactor requires one initial mode."

  @obligation:rule-failure.InitialModeCountIsChecked.1
  Scenario: rule InitialModeCountIsChecked — a reactor without modes needs no initial mode
    Given the LF program for the tools:
      """
      target Scala
      main reactor { reaction(startup) {= (s, _) => (s, Effects.none) =} }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-failure.InitialModeCountIsChecked.2
  Scenario: rule InitialModeCountIsChecked — one initial mode is valid
    Given the LF program for the tools:
      """
      target Scala
      main reactor {
        initial mode A { reaction(startup) -> reset(B) {= (s, _) => (s, Effects.none) =} }
        mode B { reaction(startup) {= (s, _) => (s, Effects.none) =} }
      }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.WatchdogEffectMustBeAction @obligation:rule-entity-creation.WatchdogEffectMustBeAction.1
  Scenario: rule WatchdogEffectMustBeAction — a watchdog handler that sets an output is an error
    Given the LF program for the tools:
      """
      target Scala
      reactor R { output o: int  watchdog w(1 ms) -> o {= =} }
      main reactor { r = new R() }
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
        reaction(startup) -> w {= (s, _) => (s, w.started()) =}
        reaction(w) {= (s, _) => (s, Effects.none) =}
        reaction(a) {= (s, _) => (s, Effects.none) =}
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

  @obligation:rule-failure.BadSuperviseAttributeIsError.1 @obligation:rule-success.SuperviseBuildsSupervisor @obligation:rule-entity-creation.SuperviseBuildsSupervisor.1
  Scenario: rule SuperviseBuildsSupervisor, BadSuperviseAttributeIsError — a valid @supervise builds the supervisor and its strategy
    Given the LF program for the tools:
      """
      target Scala
      reactor W { timer t(0, 10 ms)  watchdog wd(20 ms) {= =}  reaction(t) -> wd {= (s, _) => (s, wd.started()) =} }
      main reactor {
        a = new W()
        b = new[2] W()
        initial mode Up { }
        mode Down { }
        @supervise(children = "a, b", scope = "rest_for_one", restart_after = 5 ms, max_restarts = 3,
          within = 1 sec, watch = "a.wd, b.wd", on_watchdog_expired = "reset(Down)", on_crashed = "resume")
        logical action sup: Vector<Fault>
        reaction(sup) {= (s, _) => (s, Effects.none) =}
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

  @obligation:rule-failure.MaxwaitNeedsEnclaveOrFederate.2
  Scenario: rule MaxwaitNeedsEnclaveOrFederate — @maxwait on an enclave (and on each bank member) is valid
    Given the LF program for the tools:
      """
      target Scala
      reactor A { timer t(0, 10 ms)  reaction(t) {= (s, _) => (s, Effects.none) =} }
      main reactor { @enclave @maxwait(20 ms) a = new A()  @enclave @maxwait(5 ms) b = new[2] A() }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.InstanceElaborates @obligation:rule-entity-creation.InstanceElaborates.1 @obligation:rule-failure.InstanceElaborates.1
  Scenario: rule InstanceElaborates — an enclave instance is one reactor with its maxwait; a bank is not one reactor
    Given the LF program for the tools:
      """
      target Scala
      reactor A { timer t(0, 10 ms)  reaction(t) {= (s, _) => (s, Effects.none) =} }
      main reactor { @enclave @maxwait(20 ms) a = new A()  @enclave @maxwait(5 ms) b = new[2] A() }
      """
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

  @obligation:rule-success.UnhandledFaultPolicyNeedsFederate @obligation:rule-entity-creation.UnhandledFaultPolicyNeedsFederate.1 @obligation:rule-failure.UnknownUnhandledFaultPolicyIsError.1
  Scenario: rule UnhandledFaultPolicyNeedsFederate, UnknownUnhandledFaultPolicyIsError — @on_unhandled_fault on a plain instance is an error, whatever its value
    Given the LF program for the tools:
      """
      target Scala
      reactor A { }
      main reactor { @on_unhandled_fault("bogus") a = new A() }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "@on_unhandled_fault needs a federate"
    And the validator reports no error that mentions "unknown policy"

  @obligation:rule-failure.UnhandledFaultPolicyNeedsFederate.1
  Scenario: rule UnhandledFaultPolicyNeedsFederate — an instance without @on_unhandled_fault needs nothing
    Given the LF program for the tools:
      """
      target Scala
      reactor A { }
      main reactor { a = new A() }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-failure.UnhandledFaultPolicyNeedsFederate.2 @obligation:rule-failure.UnknownUnhandledFaultPolicyIsError.2 @obligation:config-default.unhandled_fault_policies
  Scenario: rule UnhandledFaultPolicyNeedsFederate, UnknownUnhandledFaultPolicyIsError — each policy is valid on a federate
    Then each of these unhandled fault policies is valid on a federate: stop_federation, fail_federate

  @obligation:rule-success.UnknownUnhandledFaultPolicyIsError @obligation:rule-entity-creation.UnknownUnhandledFaultPolicyIsError.1
  Scenario: rule UnknownUnhandledFaultPolicyIsError — an unknown policy on a federate is an error
    Given the LF program for the tools:
      """
      target Scala
      reactor A { output out: int }
      reactor B { input in: int }
      federated reactor { @on_unhandled_fault("fail") a = new A()  b = new B()  a.out -> b.in }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "@on_unhandled_fault: unknown policy "fail"; expected "fail_federate" or "stop_federation""

  @obligation:rule-success.UnknownUnhandledFaultPolicyIsError
  Scenario: rule UnknownUnhandledFaultPolicyIsError — a value that is not one string is an unknown policy
    Given the LF program for the tools:
      """
      target Scala
      reactor A { output out: int }
      reactor B { input in: int }
      federated reactor { @on_unhandled_fault(10 ms) a = new A()  b = new B()  a.out -> b.in }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "@on_unhandled_fault: unknown policy (it needs one string)"

  @obligation:rule-success.BankElaborates @obligation:rule-failure.BankElaborates.1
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
        @allow("width-mismatch")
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
        reaction(t) {= (s, _) => (s, Effects.none) =} deadline(3 ms)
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
      reactor R { timer t  reaction(t) {= (s, _) => (s, Effects.none) =} deadline(3 ms) {= =} }
      main reactor { r = new R() }
      """
    When the elaborator assembles the program
    Then reaction "main.r.reaction_1" does not turn a missed deadline into a fault

  @obligation:invariant.LoopVerdictAgreesWithDsl
  Scenario: invariant LoopVerdictAgreesWithDsl — for any network, the validator finds a loop exactly when the DSL does and the precedence graph has a cycle
    Then for any random network, the validator reports a causality loop exactly when the Scala DSL assembly does, and exactly when the precedence graph of the network has a cycle

  @obligation:invariant.LevelsFollowDataPath
  Scenario: invariant LevelsFollowDataPath — for any network, every undelayed data dependency goes to a higher level
    Then for any random network, every undelayed data dependency of the elaborated LF goes to a higher level

  @obligation:invariant.ElaborationAgreesWithDsl
  Scenario: invariant ElaborationAgreesWithDsl — for any network, elaborated LF and the DSL give the same assembly
    Then for any random network, the elaborated LF and the Scala DSL have the same levels, precedence and connections

  # ---- Upstream LFValidator checks: file and classes

  @obligation:rule-success.MissingTargetIsError @obligation:rule-entity-creation.MissingTargetIsError.1
  Scenario: rule MissingTargetIsError — a file without a target declaration is an error
    Given the LF program for the tools:
      """
      main reactor { reaction(startup) {= (s, _) => (s, Effects.none) =} }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Target declaration is required in .lf files."

  @obligation:rule-failure.MissingTargetIsError.1
  Scenario: rule MissingTargetIsError — a file with a target declaration has no target error
    Given the LF program for the tools:
      """
      target Scala
      main reactor { reaction(startup) {= (s, _) => (s, Effects.none) =} }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.UnknownTargetIsError @obligation:rule-entity-creation.UnknownTargetIsError.1
  Scenario: rule UnknownTargetIsError — an unknown target is an error
    Given the LF program for the tools:
      """
      target Fortran
      main reactor { reaction(startup) {= (s, _) => (s, Effects.none) =} }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Unrecognized target: Fortran"

  @obligation:rule-failure.UnknownTargetIsError.1 @obligation:config-default.targets
  Scenario: rule UnknownTargetIsError — every target of upstream Target.java and Scala is known
    Then each of these targets is known: C, CCpp, Cpp, Python, TypeScript, Rust, uC, Polyglot, Scala

  @obligation:rule-success.MultipleMainReactorsIsError @obligation:rule-entity-creation.MultipleMainReactorsIsError.1
  Scenario: rule MultipleMainReactorsIsError — a main and a federated reactor in one file are an error
    Given the LF program for the tools:
      """
      target Scala
      main reactor A { reaction(startup) {= (s, _) => (s, Effects.none) =} }
      federated reactor B { }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Multiple definitions of main or federated reactor."

  @obligation:rule-failure.MultipleMainReactorsIsError.1
  Scenario: rule MultipleMainReactorsIsError — one main reactor and plain classes are valid
    Given the LF program for the tools:
      """
      target Scala
      reactor A { }
      reactor B { }
      main reactor { a = new A()  b = new B() }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.DuplicateReactorClassIsError @obligation:rule-entity-creation.DuplicateReactorClassIsError.1
  Scenario: rule DuplicateReactorClassIsError — two classes with one name are an error
    Given the LF program for the tools:
      """
      target Scala
      reactor A { }
      reactor A { timer t }
      main reactor { a = new A() }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Duplicate Reactor 'A'"

  @obligation:rule-failure.DuplicateReactorClassIsError.1 @obligation:rule-failure.UnnamedReactorIsError.1
  Scenario: rule DuplicateReactorClassIsError, UnnamedReactorIsError — distinct class names and an unnamed main reactor are valid
    Given the LF program for the tools:
      """
      target Scala
      reactor A { }
      reactor B { }
      main reactor { a = new A()  b = new B() }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.UnnamedReactorIsError @obligation:rule-entity-creation.UnnamedReactorIsError.1
  Scenario: rule UnnamedReactorIsError — a plain reactor needs a name
    Given the LF program for the tools:
      """
      target Scala
      reactor { timer t }
      main reactor { reaction(startup) {= (s, _) => (s, Effects.none) =} }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Reactor must be named."

  @obligation:rule-success.MainReactorHasNoPorts @obligation:rule-entity-creation.MainReactorHasNoPorts.1
  Scenario Outline: rule MainReactorHasNoPorts — a main or federated reactor has no ports
    Given the LF program for the tools:
      """
      target Scala
      <kind> reactor Top { <port> }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "<message>"

    Examples:
      | kind      | port           | message                          |
      | main      | input i: Int   | Main reactor cannot have inputs.  |
      | main      | output o: Int  | Main reactor cannot have outputs. |
      | federated | input i: Int   | Main reactor cannot have inputs.  |

  @obligation:rule-failure.MainReactorHasNoPorts.1
  Scenario: rule MainReactorHasNoPorts — a plain reactor has ports
    Given the LF program for the tools:
      """
      target Scala
      reactor R { input i: Int  output o: Int  i -> o }
      main reactor { r = new R() }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  # ---- Names

  @obligation:rule-success.DuplicateNameIsError @obligation:rule-entity-creation.DuplicateNameIsError.1
  Scenario Outline: rule DuplicateNameIsError — two declarations of a class with one name are an error
    Given the LF program for the tools:
      """
      target Scala
      <classes>
      main reactor { r = new R() }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "<message>"

    Examples:
      | classes                                                                              | message                                                                                           |
      | reactor R { input x: Int  output x: Int }                                            | Duplicate Variable 'x' in Reactor 'R'                                                             |
      | reactor R(p: Int = 1) { state p: Int = 0 }                                           | Duplicate StateVar 'p' in Reactor 'R'                                                             |
      | reactor R { timer w  watchdog w(1 ms) {= =} }                                        | Duplicate Watchdog 'w' in Reactor 'R'                                                             |
      | reactor R { method m(): Int {= 1 =}  method m(): Int {= 2 =} }                       | Duplicate Method 'm' in Reactor 'R'                                                               |
      | reactor R { initial mode A { state s: Int = 0 }  mode B { state s: Int = 0 } }       | Duplicate state variable 's'. (State variables are currently scoped on reactor level not modes) |
      | reactor R { timer t  initial mode A { timer t } }                                    | Duplicate Timer 't'. (Timers are currently scoped on reactor level not modes)                    |
      | reactor R { logical action a  initial mode A { logical action a } }                  | Duplicate Action 'a'. (Actions are currently scoped on reactor level not modes)                  |
      | reactor W { } reactor R { initial mode A { w = new W() }  mode B { w = new W() } }   | Duplicate Instantiation 'w'. (Instantiations are currently scoped on reactor level not modes)    |
      | reactor B { input x: Int } reactor R extends B { output x: Int }                     | Cannot extend B due to the following conflicts: x.                                                |

  @obligation:rule-failure.DuplicateNameIsError.1
  Scenario: rule DuplicateNameIsError — the same name in two classes is valid
    Given the LF program for the tools:
      """
      target Scala
      reactor A { input x: Int  state s: Int = 0  reaction(x) {= (s, _) => (s, Effects.none) =} }
      reactor B { output x: Int  state s: Int = 0 }
      main reactor { a = new A()  b = new B()  b.x -> a.x }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.ReservedNameIsError @obligation:rule-entity-creation.ReservedNameIsError.1
  Scenario Outline: rule ReservedNameIsError — a name with "__" or a reserved word of the target is an error
    Given the LF program for the tools:
      """
      target Scala
      reactor R { <declaration> }
      main reactor { r = new R() }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "<message>: <name>"

    Examples:
      | declaration         | name   | message                                                                                                                                                          |
      | state __s: Int = 0  | __s    | Names of objects (inputs, outputs, actions, timers, parameters, state, reactor definitions, and reactor instantiation) may not start with "__"                    |
      | input parent: Int   | parent | Reserved words in the target language are not allowed for objects (inputs, outputs, actions, timers, parameters, state, reactor definitions, and reactor instantiation) |
      | state name: Int = 0 | name   | Reserved words in the target language are not allowed for objects (inputs, outputs, actions, timers, parameters, state, reactor definitions, and reactor instantiation) |

  @obligation:rule-failure.ReservedNameIsError.1
  Scenario: rule ReservedNameIsError — a Scala member name is not reserved for another target
    Given the LF program for the tools:
      """
      target C
      reactor R { input parent: int  reaction(parent) {= =} }
      main reactor { r = new R() }
      """
    When the LF validator checks the program
    Then the validator reports no error that mentions "Reserved words"
    And the validator reports no errors

  # ---- Parameters and instantiations

  @obligation:rule-success.ParameterNeedsDefault @obligation:rule-entity-creation.ParameterNeedsDefault.1
  Scenario: rule ParameterNeedsDefault — a parameter without a default is an error
    Given the LF program for the tools:
      """
      target Scala
      reactor R(p: Int) { }
      main reactor { r = new R(p = 1) }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Parameter must have a default value: p"

  @obligation:rule-success.ParameterDefaultIsNotParameter @obligation:rule-entity-creation.ParameterDefaultIsNotParameter.1
  Scenario: rule ParameterDefaultIsNotParameter — a default that names a parameter is an error
    Given the LF program for the tools:
      """
      target Scala
      reactor R(a: Int = 1, b: Int = a) { }
      main reactor { r = new R() }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Parameter cannot be initialized using parameter: b"

  @obligation:rule-failure.ParameterNeedsDefault.1 @obligation:rule-failure.ParameterDefaultIsNotParameter.1
  Scenario: rule ParameterNeedsDefault, ParameterDefaultIsNotParameter — parameters with literal defaults are valid
    Given the LF program for the tools:
      """
      target Scala
      reactor R(a: Int = 1, b: Int = 2) { }
      main reactor { r = new R(b = 3) }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.UnknownReactorClassIsError @obligation:rule-entity-creation.UnknownReactorClassIsError.1
  Scenario: rule UnknownReactorClassIsError — an instance of an unknown class is an error
    Given the LF program for the tools:
      """
      target Scala
      main reactor { a = new Nope() }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "unknown reactor class Nope"

  @obligation:rule-success.UnknownArgumentIsError
  Scenario: rule UnknownArgumentIsError — an argument that is not a parameter is an error
    Given the LF program for the tools:
      """
      target Scala
      reactor A(p: Int = 1) { }
      main reactor { a = new A(q = 2) }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "A has no parameter q"

  @obligation:rule-failure.UnknownReactorClassIsError.1 @obligation:rule-failure.UnknownArgumentIsError.1 @obligation:rule-failure.MainReactorCannotBeInstantiated.1
  Scenario: rule UnknownReactorClassIsError, UnknownArgumentIsError, MainReactorCannotBeInstantiated — an instance of a known plain class with known arguments is valid
    Given the LF program for the tools:
      """
      target Scala
      reactor A(p: Int = 1) { }
      main reactor { a = new A(p = 2) }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.MainReactorCannotBeInstantiated @obligation:rule-entity-creation.MainReactorCannotBeInstantiated.1
  Scenario: rule MainReactorCannotBeInstantiated — an imported main reactor cannot be instantiated
    Given the LF file "Lib.lf" for the tools:
      """
      target Scala
      main reactor Lib { reaction(startup) {= (s, _) => (s, Effects.none) =} }
      """
    And the LF file "Top.lf" for the tools:
      """
      target Scala
      import Lib from "Lib.lf"
      main reactor Top { l = new Lib() }
      """
    When the LF validator checks the file "Top.lf"
    Then the validator reports an error that mentions "Cannot instantiate a main (or federated) reactor: Lib"

  @obligation:rule-success.InstantiationCycleIsError @obligation:rule-entity-creation.InstantiationCycleIsError.1
  Scenario Outline: rule InstantiationCycleIsError — a class that contains itself is an error
    Given the LF program for the tools:
      """
      target Scala
      <classes>
      main reactor { x = new A() }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "<message>"

    Examples:
      | classes                                          | message                                   |
      | reactor A { a = new A() }                        | Instantiation is part of a cycle: A.      |
      | reactor A { b = new B() } reactor B { a = new A() } | Instantiation is part of a cycle: A, B. |

  @obligation:rule-failure.InstantiationCycleIsError.1
  Scenario: rule InstantiationCycleIsError — a class used twice on two paths is no cycle
    Given the LF program for the tools:
      """
      target Scala
      reactor C { }
      reactor B { c = new C() }
      reactor A { b = new B()  c = new C() }
      main reactor { a = new A()  b = new B() }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  # ---- Imports

  @obligation:rule-success.ImportedCycleIsError @obligation:rule-entity-creation.ImportedCycleIsError.1
  Scenario: rule ImportedCycleIsError — an imported class with an instantiation cycle is an error
    Given the LF file "Lib.lf" for the tools:
      """
      target Scala
      reactor A { b = new B() }
      reactor B { a = new A() }
      """
    And the LF file "Top.lf" for the tools:
      """
      target Scala
      import A from "Lib.lf"
      main reactor Top { a = new A() }
      """
    When the LF validator checks the file "Top.lf"
    Then the validator reports an error that mentions "Imported reactor 'A' has cyclic instantiation in it."

  @obligation:rule-failure.ImportedCycleIsError.1 @obligation:rule-failure.UnusedImportedClassIsWarning.1
  Scenario: rule ImportedCycleIsError, UnusedImportedClassIsWarning — an imported class without a cycle, used, is valid
    Given the LF file "Lib.lf" for the tools:
      """
      target Scala
      reactor A { b = new B() }
      reactor B { }
      """
    And the LF file "Top.lf" for the tools:
      """
      target Scala
      import A, B from "Lib.lf"
      main reactor Top { a = new A()  b = new B() }
      """
    When the LF validator checks the file "Top.lf"
    Then the validator reports no errors
    And the validator reports no warning that mentions "Unused"

  @obligation:rule-success.UnusedImportedClassIsWarning @obligation:rule-entity-creation.UnusedImportedClassIsWarning.1 @obligation:rule-failure.UnusedImportIsWarning.1
  Scenario: rule UnusedImportedClassIsWarning, UnusedImportIsWarning — an imported class that nothing uses is a warning
    Given the LF file "Lib.lf" for the tools:
      """
      target Scala
      reactor A { }
      reactor B { }
      """
    And the LF file "Top.lf" for the tools:
      """
      target Scala
      import A, B from "Lib.lf"
      main reactor Top { a = new A() }
      """
    When the LF validator checks the file "Top.lf"
    Then the validator reports a warning that mentions "Unused reactor class: B"
    And the validator reports no warning that mentions "Unused import."

  @obligation:rule-success.UnusedImportIsWarning @obligation:rule-entity-creation.UnusedImportIsWarning.1
  Scenario: rule UnusedImportIsWarning — an import whose classes are all unused is a warning
    Given the LF file "Lib.lf" for the tools:
      """
      target Scala
      reactor A { }
      """
    And the LF file "Top.lf" for the tools:
      """
      target Scala
      import A from "Lib.lf"
      main reactor Top { reaction(startup) {= (s, _) => (s, Effects.none) =} }
      """
    When the LF validator checks the file "Top.lf"
    Then the validator reports a warning that mentions "Unused import."

  # ---- Times

  @obligation:rule-success.TimeNeedsUnit @obligation:rule-entity-creation.TimeNeedsUnit.1
  Scenario: rule TimeNeedsUnit — a non-zero integer time without a unit is an error
    Given the LF program for the tools:
      """
      target Scala
      main reactor { timer t(0, 10)  reaction(t) {= (s, _) => (s, Effects.none) =} }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Missing time unit"

  @obligation:rule-failure.TimeNeedsUnit.1
  Scenario: rule TimeNeedsUnit — zero needs no unit, other times have one
    Given the LF program for the tools:
      """
      target Scala
      main reactor { timer t(0, 10 ms)  reaction(t) {= (s, _) => (s, Effects.none) =} deadline(0) {= (s, _) => (s, Effects.none) =} }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.UnknownTimeParameterIsError @obligation:rule-entity-creation.UnknownTimeParameterIsError.1
  Scenario: rule UnknownTimeParameterIsError — a time that names an unknown parameter is an error
    Given the LF program for the tools:
      """
      target Scala
      main reactor { timer t(0, period)  reaction(t) {= (s, _) => (s, Effects.none) =} }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "unknown parameter period"

  @obligation:rule-success.TimeParameterMustBeTime @obligation:rule-entity-creation.TimeParameterMustBeTime.1
  Scenario: rule TimeParameterMustBeTime — a time that names a parameter of another type is an error
    Given the LF program for the tools:
      """
      target Scala
      main reactor(period: Int = 10) { timer t(0, period)  reaction(t) {= (s, _) => (s, Effects.none) =} }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Referenced parameter is not of time type: period"

  @obligation:rule-failure.UnknownTimeParameterIsError.1 @obligation:rule-failure.TimeParameterMustBeTime.1
  Scenario: rule TimeParameterMustBeTime, UnknownTimeParameterIsError — a time parameter is a valid time
    Given the LF program for the tools:
      """
      target Scala
      main reactor(period: time = 10 ms) { timer t(0, period)  reaction(t) {= (s, _) => (s, Effects.none) =} }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.InvalidTimeValueIsError @obligation:rule-entity-creation.InvalidTimeValueIsError.1
  Scenario: rule InvalidTimeValueIsError — a string is not a time
    Given the LF program for the tools:
      """
      target Scala
      main reactor { timer t(0, "soon")  reaction(t) {= (s, _) => (s, Effects.none) =} }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Invalid time value"

  @obligation:rule-failure.InvalidTimeValueIsError.1
  Scenario: rule InvalidTimeValueIsError — target code as a time is not an invalid time value (elaboration rejects it, UnevaluatedTimeIsError)
    Given the LF program for the tools:
      """
      target Scala
      main reactor { timer t(0, {= 10.ms =})  reaction(t) {= (s, _) => (s, Effects.none) =} }
      """
    When the LF validator checks the program
    Then the validator reports no error that mentions "Invalid time value"

  @obligation:rule-success.AfterDelayNeedsTimeOrParameter @obligation:rule-entity-creation.AfterDelayNeedsTimeOrParameter.1
  Scenario: rule AfterDelayNeedsTimeOrParameter — target code as an after delay is an error
    Given the LF program for the tools:
      """
      target Scala
      reactor A { output o: Int }
      reactor B { input i: Int  reaction(i) {= (s, _) => (s, Effects.none) =} }
      main reactor { a = new A()  b = new B()  a.o -> b.i after {= 1.ms =} }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "After delays can only be given by time literals or parameters."

  @obligation:rule-success.UnknownSerializerIsError @obligation:rule-entity-creation.UnknownSerializerIsError.1
  Scenario: rule UnknownSerializerIsError — an unknown serializer is an error
    Given the LF program for the tools:
      """
      target Scala
      reactor A { output o: Int }
      reactor B { input i: Int  reaction(i) {= (s, _) => (s, Effects.none) =} }
      main reactor { a = new A()  b = new B()  a.o -> b.i serializer "json" }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Serializer can be [NATIVE, ROS2, PROTO, CUSTOM]"

  @obligation:rule-failure.UnknownSerializerIsError.1 @obligation:config-default.serializers
  Scenario: rule UnknownSerializerIsError — the upstream serializers, in any case, and any name for Python
    Then each of these serializers is valid: native, ros2, proto, custom, NATIVE, Proto
    And with target Python the serializer "json" is valid

  @obligation:rule-failure.AfterDelayNeedsTimeOrParameter.1
  Scenario: rule AfterDelayNeedsTimeOrParameter — a time or a parameter as an after delay is valid
    Given the LF program for the tools:
      """
      target Scala
      reactor A { output o: Int }
      reactor B { input i: Int  reaction(i) {= (s, _) => (s, Effects.none) =} }
      main reactor(d: time = 2 ms) { a = new A()  b = new B()  c = new B()  a.o -> b.i after 1 ms  a.o -> c.i after d }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.UnevaluatedTimeIsError @obligation:rule-entity-creation.UnevaluatedTimeIsError.1
  Scenario: rule UnevaluatedTimeIsError — a timer offset in target code is an error (elaboration cannot evaluate it)
    Given the LF program for the tools:
      """
      target Scala
      main reactor { timer t({= 1.sec =})  reaction(t) {= (s, _) => (s, Effects.none) =} }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "cannot evaluate `1.sec` as a time"
    And the validator reports no warning that mentions "evaluate"

  @obligation:rule-failure.UnevaluatedTimeIsError.1
  Scenario: rule UnevaluatedTimeIsError — a time literal and a time parameter evaluate
    Given the LF program for the tools:
      """
      target Scala
      main reactor(p: time = 2 sec) { timer t(1 sec, p)  reaction(t) {= (s, _) => (s, Effects.none) =} }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  # ---- Actions and state

  @obligation:rule-success.ActionNeedsOrigin @obligation:rule-entity-creation.ActionNeedsOrigin.1
  Scenario: rule ActionNeedsOrigin — an action without logical or physical is an error
    Given the LF program for the tools:
      """
      target Scala
      main reactor { action a  reaction(a) {= (s, _) => (s, Effects.none) =} }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Action must have modifier `logical` or `physical`."

  @obligation:rule-failure.ActionNeedsOrigin.1
  Scenario: rule ActionNeedsOrigin — logical and physical actions are valid
    Given the LF program for the tools:
      """
      target Scala
      main reactor { logical action a  physical action p  reaction(a, p) {= (s, _) => (s, Effects.none) =} }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.UnknownSpacingPolicyIsError @obligation:rule-entity-creation.UnknownSpacingPolicyIsError.1
  Scenario: rule UnknownSpacingPolicyIsError — an unknown min_spacing policy is an error
    Given the LF program for the tools:
      """
      target Scala
      main reactor { logical action a(0, 10 ms, "skip")  reaction(a) {= (s, _) => (s, Effects.none) =} }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Unrecognized spacing violation policy: skip. Available policies are: defer, drop, replace, update."

  @obligation:rule-failure.UnknownSpacingPolicyIsError.1 @obligation:config-default.spacing_policies
  Scenario: rule UnknownSpacingPolicyIsError — each upstream policy is valid
    Then each of these spacing policies is valid: defer, drop, replace, update

  @obligation:rule-success.ResetStateNeedsInitialValue @obligation:rule-entity-creation.ResetStateNeedsInitialValue.1
  Scenario: rule ResetStateNeedsInitialValue — a reset state variable needs an initial value
    Given the LF program for the tools:
      """
      target Scala
      main reactor { initial mode M { reset state s: Int  reaction(startup) {= (s, _) => (s, Effects.none) =} } }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "The state variable can not be automatically reset without an initial value."

  @obligation:rule-failure.ResetStateNeedsInitialValue.1
  Scenario: rule ResetStateNeedsInitialValue — a reset state variable with an initial value is valid
    Given the LF program for the tools:
      """
      target Scala
      main reactor { initial mode M { reset state s: Int = 0  reaction(startup) {= (s, _) => (s, Effects.none) =} } }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  # ---- Reactions

  @obligation:rule-success.ReactionWithoutTriggerIsWarning @obligation:rule-entity-creation.ReactionWithoutTriggerIsWarning.1
  Scenario: rule ReactionWithoutTriggerIsWarning — a reaction without a trigger is a warning
    Given the LF program for the tools:
      """
      target Scala
      main reactor { reaction() {= (s, _) => (s, Effects.none) =} }
      """
    When the LF validator checks the program
    Then the validator reports a warning that mentions "Reaction has no trigger."
    And the validator reports no errors

  @obligation:rule-failure.ReactionWithoutTriggerIsWarning.1
  Scenario: rule ReactionWithoutTriggerIsWarning — a reaction with a trigger has no such warning
    Given the LF program for the tools:
      """
      target Scala
      main reactor { reaction(startup) {= (s, _) => (s, Effects.none) =} }
      """
    When the LF validator checks the program
    Then the validator reports no warning that mentions "no trigger"

  @obligation:rule-success.ResetTriggerOutsideModeIsWarning @obligation:rule-entity-creation.ResetTriggerOutsideModeIsWarning.1
  Scenario: rule ResetTriggerOutsideModeIsWarning — reaction(reset) outside modes is a warning
    Given the LF program for the tools:
      """
      target Scala
      main reactor { reaction(reset) {= (s, _) => (s, Effects.none) =} }
      """
    When the LF validator checks the program
    Then the validator reports a warning that mentions "reset trigger outside a modal context"

  @obligation:rule-failure.ResetTriggerOutsideModeIsWarning.1
  Scenario: rule ResetTriggerOutsideModeIsWarning — reaction(reset) of a class instantiated in a mode is valid
    Given the LF program for the tools:
      """
      target Scala
      reactor R { state n: Int = 0  reaction(reset) {= (s, _) => (s.withN(0), Effects.none) =} }
      main reactor { initial mode M { r = new R() } }
      """
    When the LF validator checks the program
    Then the validator reports no warning that mentions "modal context"
    And the validator reports no errors

  @obligation:rule-success.MutationTargetIsWarning @obligation:rule-entity-creation.MutationTargetIsWarning.1
  Scenario: rule MutationTargetIsWarning — a mutation on the C target is a warning
    Given the LF program for the tools:
      """
      target C
      main reactor { mutation(startup) {= =} }
      """
    When the LF validator checks the program
    Then the validator reports a warning that mentions "mutations are only supported by the TypeScript and Scala targets"

  @obligation:rule-failure.MutationTargetIsWarning.1 @obligation:config-default.mutation_targets
  Scenario Outline: rule MutationTargetIsWarning — mutations on TypeScript and Scala are valid
    Given the LF program for the tools:
      """
      target <target>
      main reactor { mutation(startup) {= =} }
      """
    When the LF validator checks the program
    Then the validator reports no warning that mentions "mutations"

    Examples:
      | target     |
      | TypeScript |
      | Scala      |

  @obligation:rule-success.UnknownReactionRefIsError @obligation:rule-entity-creation.UnknownReactionRefIsError.1
  Scenario Outline: rule UnknownReactionRefIsError — a trigger, source or effect that names nothing is an error
    Given the LF program for the tools:
      """
      target Scala
      main reactor { initial mode M { } <reaction> }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "<message>"

    Examples:
      | reaction                                  | message            |
      | reaction(nope) {= (s, _) => (s, Effects.none) =}                   | unknown trigger nope |
      | reaction(startup) nope {= (s, _) => (s, Effects.none) =}           | unknown source nope |
      | reaction(startup) -> nope {= (s, _) => (s, Effects.none) =}        | unknown effect nope |
      | reaction(startup) -> reset(Gone) {= (s, _) => (s, Effects.none) =} | unknown mode Gone  |

  @obligation:rule-failure.UnknownReactionRefIsError.1 @obligation:rule-failure.ReactionRefKindIsChecked.1
  Scenario: rule ReactionRefKindIsChecked, UnknownReactionRefIsError — every allowed kind of trigger, source and effect is valid
    Given the LF program for the tools:
      """
      target Scala
      reactor C { input i: Int  output o: Int  i -> o }
      reactor R {
        input i: Int
        input j: Int
        output o: Int
        timer t
        logical action a
        c = new C()
        d = new C()
        e = new C()
        initial mode M { }
        mode N { }
        reaction(i, d.o, t, a) j, c.o -> o, e.i, a, reset(N) {= (s, _) => (s, Effects.none) =}
      }
      main reactor { r = new R() }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.ReactionRefKindIsChecked @obligation:rule-entity-creation.ReactionRefKindIsChecked.1
  Scenario Outline: rule ReactionRefKindIsChecked — a trigger, source or effect of the wrong kind is an error
    Given the LF program for the tools:
      """
      target Scala
      reactor C { input i: Int  output o: Int  i -> o }
      reactor R { input i: Int  output o: Int  timer t  c = new C()  <reaction> }
      main reactor { r = new R() }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "<message>"

    Examples:
      | reaction                         | message                                                        |
      | reaction(o) {= (s, _) => (s, Effects.none) =}             | Cannot have an output of this reactor as a trigger: o          |
      | reaction(c.i) {= (s, _) => (s, Effects.none) =}           | Cannot have an input of a contained reactor as a trigger: c.i  |
      | reaction(i) o {= (s, _) => (s, Effects.none) =}           | Cannot have an output of this reactor as a source: o           |
      | reaction(i) c.i {= (s, _) => (s, Effects.none) =}         | Cannot have an input of a contained reactor as a source: c.i   |
      | reaction(i) t {= (s, _) => (s, Effects.none) =}           | t (timer) cannot be a source                                   |
      | reaction(t) -> i {= (s, _) => (s, Effects.none) =}        | Cannot have an input of this reactor as an effect: i           |
      | reaction(t) -> c.o {= (s, _) => (s, Effects.none) =}      | Cannot have an output of a contained reactor as an effect: c.o |
      | reaction(i) -> t {= (s, _) => (s, Effects.none) =}        | t (timer) cannot be an effect                                  |

  @obligation:rule-success.SourceAlreadyTriggerIsError @obligation:rule-entity-creation.SourceAlreadyTriggerIsError.1
  Scenario: rule SourceAlreadyTriggerIsError — a source that is also a trigger is an error
    Given the LF program for the tools:
      """
      target Scala
      reactor R { input i: Int  reaction(i) i {= (s, _) => (s, Effects.none) =} }
      main reactor { r = new R() }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Source is already listed as a trigger: i"

  @obligation:rule-failure.SourceAlreadyTriggerIsError.1
  Scenario: rule SourceAlreadyTriggerIsError — a source that is not a trigger is valid
    Given the LF program for the tools:
      """
      target Scala
      reactor R { input i: Int  input j: Int  reaction(i) j {= (s, _) => (s, Effects.none) =} }
      main reactor { r = new R() }
      """
    When the LF validator checks the program
    Then the validator reports no errors

  @obligation:rule-success.UnspecifiedTransitionIsWarning @obligation:rule-entity-creation.UnspecifiedTransitionIsWarning.1
  Scenario: rule UnspecifiedTransitionIsWarning — a transition without reset or history to a mode with state is a warning
    Given the LF program for the tools:
      """
      target Scala
      main reactor {
        initial mode IM { reaction(startup) -> M {= (s, _) => (s, Effects.none) =} }
        mode M { reset state s: Int = 0 }
      }
      """
    When the LF validator checks the program
    Then the validator reports a warning that mentions "You should specify a transition type!"
    And the validator reports no errors

  @obligation:rule-failure.UnspecifiedTransitionIsWarning.1
  Scenario: rule UnspecifiedTransitionIsWarning — an explicit reset transition is valid
    Given the LF program for the tools:
      """
      target Scala
      main reactor {
        initial mode IM { reaction(startup) -> reset(M) {= (s, _) => (s, Effects.none) =} }
        mode M { reset state s: Int = 0 }
      }
      """
    When the LF validator checks the program
    Then the validator reports no warning that mentions "transition type"
    And the validator reports no errors

  # ---- Connections

  @obligation:rule-success.WidthMismatchIsWarning @obligation:rule-entity-creation.WidthMismatchIsWarning.1
  Scenario: rule WidthMismatchIsWarning — sides of different widths are a warning
    Given the LF program for the tools:
      """
      target Scala
      reactor A { output[2] o: Int }
      reactor B { input[3] i: Int  reaction(i) {= (s, _) => (s, Effects.none) =} }
      main reactor { a = new A()  b = new B()  a.o -> b.i }
      """
    When the LF validator checks the program
    Then the validator reports a warning that mentions "Left width 2 does not match right width 3"
    And the validator reports no errors

  @obligation:rule-failure.WidthMismatchIsWarning.1
  Scenario: rule WidthMismatchIsWarning — an argument that sets a width counts
    Given the LF program for the tools:
      """
      target Scala
      reactor A(w: Int = 2) { output[w] o: Int }
      reactor B { input[3] i: Int  reaction(i) {= (s, _) => (s, Effects.none) =} }
      main reactor { a = new A(w = 3)  b = new B()  a.o -> b.i }
      """
    When the LF validator checks the program
    Then the validator reports no warning that mentions "width"
    And the validator reports no errors

  @obligation:rule-success.IteratedWidthMustDivide @obligation:rule-entity-creation.IteratedWidthMustDivide.1
  Scenario: rule IteratedWidthMustDivide — an iterated side that does not divide the other is a warning
    Given the LF program for the tools:
      """
      target Scala
      reactor A { output[2] o: Int }
      reactor B { input[3] i: Int  reaction(i) {= (s, _) => (s, Effects.none) =} }
      main reactor { a = new A()  b = new B()  (a.o)+ -> b.i }
      """
    When the LF validator checks the program
    Then the validator reports a warning that mentions "Left width 2 does not divide right width 3"

  @obligation:rule-failure.IteratedWidthMustDivide.1
  Scenario: rule IteratedWidthMustDivide — an iterated side that divides the other is valid
    Given the LF program for the tools:
      """
      target Scala
      reactor A { output o: Int }
      reactor B { input[3] i: Int  reaction(i) {= (s, _) => (s, Effects.none) =} }
      main reactor { a = new A()  b = new B()  (a.o)+ -> b.i }
      """
    When the LF validator checks the program
    Then the validator reports no warning that mentions "width"
    And the validator reports no errors

  @obligation:rule-success.PortAlreadyEffectIsError @obligation:rule-entity-creation.PortAlreadyEffectIsError.1
  Scenario: rule PortAlreadyEffectIsError — a port driven by a connection and a reaction is an error
    Given the LF program for the tools:
      """
      target Scala
      reactor Foo { output out: Int }
      reactor Bar { output out: Int  x = new Foo()  x.out -> out  reaction(startup) -> out {= (s, _) => (s, Effects.none) =} }
      main reactor { b = new Bar() }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Cannot connect: Port named 'out' is already effect of a reaction."

  @obligation:rule-failure.PortAlreadyEffectIsError.1
  Scenario: rule PortAlreadyEffectIsError — a connection and a reaction in different modes may drive one port
    Given the LF program for the tools:
      """
      target Scala
      reactor Foo { output out: Int }
      reactor Bar {
        output out: Int
        x = new Foo()
        initial mode A { x.out -> out  reaction(startup) -> reset(B) {= (s, _) => (s, Effects.none) =} }
        mode B { reaction(reset) -> out {= (s, _) => (s, Effects.none) =} }
      }
      main reactor { b = new Bar() }
      """
    When the LF validator checks the program
    Then the validator reports no error that mentions "Cannot connect"

  @obligation:rule-success.PortDrivenTwiceIsError @obligation:rule-entity-creation.PortDrivenTwiceIsError.1
  Scenario: rule PortDrivenTwiceIsError — two connections into one port are an error
    Given the LF program for the tools:
      """
      target Scala
      reactor Source { output out: Int }
      reactor Sink { input in: Int  reaction(in) {= (s, _) => (s, Effects.none) =} }
      reactor Box { input in: Int  src = new Source()  sink = new Sink()  in -> sink.in  src.out -> sink.in }
      main reactor { b = new Box() }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "Cannot connect: Port named 'in' may only appear once on the right side of a connection."

  @obligation:rule-failure.PortDrivenTwiceIsError.1
  Scenario: rule PortDrivenTwiceIsError — two connections into one port from different modes are valid
    Given the LF program for the tools:
      """
      target Scala
      reactor Source { output out: Int }
      reactor Sink { input in: Int  reaction(in) {= (s, _) => (s, Effects.none) =} }
      reactor Box {
        input in: Int
        src = new Source()
        sink = new Sink()
        initial mode A { in -> sink.in  reaction(startup) -> reset(B) {= (s, _) => (s, Effects.none) =} }
        mode B { src.out -> sink.in }
      }
      main reactor { b = new Box() }
      """
    When the LF validator checks the program
    Then the validator reports no error that mentions "Cannot connect"

  @obligation:invariant.WidthWarningReportedOnce
  Scenario: invariant WidthWarningReportedOnce — the width check and assembly (of the class and of main) report one mismatch once
    Given the LF program for the tools:
      """
      target Scala
      reactor A { output[2] o: Int }
      reactor B { input[3] i: Int  reaction(i) {= (s, _) => (s, Effects.none) =} }
      reactor Inner { a = new A()  b = new B()  a.o -> b.i }
      main reactor { x = new Inner() }
      """
    When the LF validator checks the program
    Then the validator reports 1 warning of kind "width-mismatch"
    And the validator reports a warning that mentions "Left width 2 does not match right width 3"

  # ---- Modes

  @obligation:rule-success.StateNotResetIsError @obligation:rule-entity-creation.StateNotResetIsError.1
  Scenario: rule StateNotResetIsError — state of a mode entered with reset must be reset
    Given the LF program for the tools:
      """
      target Scala
      main reactor {
        initial mode IM { reaction(startup) -> reset(M) {= (s, _) => (s, Effects.none) =} }
        mode M { state s: Int = 0 }
      }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "State variable is not reset upon mode entry: s. It is neither marked for automatic reset nor is there a reset reaction."

  @obligation:rule-failure.StateNotResetIsError.1
  Scenario Outline: rule StateNotResetIsError — reset state, a reset reaction or a history entry is valid
    Given the LF program for the tools:
      """
      target Scala
      main reactor {
        initial mode IM { reaction(startup) -> <transition> {= (s, _) => (s, Effects.none) =} }
        mode M { <state> }
      }
      """
    When the LF validator checks the program
    Then the validator reports no errors

    Examples:
      | transition | state                                                  |
      | reset(M)   | reset state s: Int = 0                                 |
      | reset(M)   | state s: Int = 0  reaction(reset) {= (st, _) => (st.withS(0), Effects.none) =}       |
      | history(M) | state s: Int = 0                                       |

  @obligation:rule-success.ContainedStateNotResetIsError @obligation:rule-entity-creation.ContainedStateNotResetIsError.1
  Scenario: rule ContainedStateNotResetIsError — an instance with unreset state in a mode entered with reset is an error
    Given the LF program for the tools:
      """
      target Scala
      reactor R { state s: Int = 0 }
      main reactor {
        initial mode IM { reaction(startup) -> reset(M) {= (s, _) => (s, Effects.none) =} }
        mode M { r = new R() }
      }
      """
    When the LF validator checks the program
    Then the validator reports an error that mentions "This reactor contains state variables that are not reset upon mode entry: s in R."

  @obligation:rule-failure.ContainedStateNotResetIsError.1
  Scenario: rule ContainedStateNotResetIsError — an instance whose class resets its state is valid
    Given the LF program for the tools:
      """
      target Scala
      reactor R { state s: Int = 0  reaction(reset) {= (st, _) => (st.withS(0), Effects.none) =} }
      main reactor {
        initial mode IM { reaction(startup) -> reset(M) {= (s, _) => (s, Effects.none) =} }
        mode M { r = new R() }
      }
      """
    When the LF validator checks the program
    Then the validator reports no errors
