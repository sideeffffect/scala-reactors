Feature: Supervision
  A fault (an exception, a missed deadline fault, a watched watchdog expiry, a tardy message) is a
  logical event. The nearest supervisor gets it one microstep later and resumes, restarts, stops,
  escalates or switches to a fallback mode, at defined tags. An extension: LF has no supervision.
  Spec: specs/013-supervision.allium. Document: docs/features/013-supervision.md.

  @obligation:rule-success.BodyCrashes @obligation:rule-success.FaultDelivered
  @obligation:rule-entity-creation.FaultDelivered.1
  Scenario: rule BodyCrashes, FaultDelivered — an exception is a fault one microstep later; the failed reaction has no effects
    Given a team of counting workers "a", "b", "c" under a supervisor with strategy "one-for-one, default resume"
    And worker "a" of the team throws at 20 ms
    When the program runs in fast mode with timeout 45 ms
    Then the team supervisor receives only a crash of worker "a" at "20 ms microstep 1"
    And the failed reaction of worker "a" at 20 ms recorded only the fault

  @obligation:rule-success.ResumeChild @obligation:invariant.FaultOneMicrostepLater
  @obligation:rule-failure.StopChildren.1
  Scenario: rule ResumeChild, StopChildren — resume keeps the failed child running with its state; it is not stopped
    Given a team of counting workers "a", "b", "c" under a supervisor with strategy "one-for-one, default resume"
    And worker "a" of the team throws at 20 ms
    When the program runs in fast mode with timeout 45 ms
    Then the team supervisor receives only a crash of worker "a" at "20 ms microstep 1"
    And worker "a" outputs the counts "1 at 0 ms; 2 at 10 ms; 3 at 30 ms; 4 at 40 ms"

  @obligation:rule-failure.UnsupervisedFaultFailsRun.1
  Scenario: rule UnsupervisedFaultFailsRun — the fault of a supervised child does not fail the run
    Given a team of counting workers "a", "b", "c" under a supervisor with strategy "one-for-one, default resume"
    And worker "a" of the team throws at 20 ms
    When the program runs in fast mode with timeout 45 ms
    Then the run succeeds
    And the team supervisor receives only a crash of worker "a" at "20 ms microstep 1"

  @obligation:rule-failure.SwitchToFallbackMode.1
  Scenario: rule SwitchToFallbackMode — a watchdog expiry with directive resume does not switch to the fallback mode
    Given the same controller whose supervisor resumes the primary on a watchdog expiry
    When the program runs in fast mode with timeout 70 ms
    Then the controller supervisor receives only a watchdog expiry of the primary at "45 ms microstep 1"
    And the controller outputs "1 at 0 ms; 1 at 10 ms; 1 at 20 ms"

  @obligation:rule-success.RestartChildren @obligation:rule-entity-creation.RestartChildren.1
  @obligation:config-default.default_restart_delay
  Scenario: rule RestartChildren — a restart resets state and timers one microstep after the fault
    Given a team of counting workers "a", "b", "c" under a supervisor with strategy "one-for-one"
    And worker "a" of the team throws at 20 ms
    When the program runs in fast mode with timeout 45 ms
    Then worker "a" outputs the counts "1 at 0 ms; 2 at 10 ms; 1 at 20 ms microstep 1; 2 at 30 ms; 3 at 40 ms"
    And worker "b" outputs the values "1, 2, 3, 4, 5"

  @obligation:rule-failure.ResumeChild.1
  Scenario: rule ResumeChild — with directive restart the failed child does not keep its state
    Given a team of counting workers "a", "b", "c" under a supervisor with strategy "one-for-one"
    And worker "a" of the team throws at 20 ms
    When the program runs in fast mode with timeout 45 ms
    Then worker "a" outputs the counts "1 at 0 ms; 2 at 10 ms; 1 at 20 ms microstep 1; 2 at 30 ms; 3 at 40 ms"

  @obligation:rule-failure.RestartIntensityExceeded.2
  Scenario: rule RestartIntensityExceeded — a restart within the limit does not escalate
    # The default strategy allows one restart within 5 s; an escalation from the team would fail the run.
    Given a team of counting workers "a", "b", "c" under a supervisor with strategy "one-for-one"
    And worker "a" of the team throws at 20 ms
    When the program runs in fast mode with timeout 45 ms
    Then the run succeeds
    And worker "a" outputs the counts "1 at 0 ms; 2 at 10 ms; 1 at 20 ms microstep 1; 2 at 30 ms; 3 at 40 ms"

  @obligation:rule-success.RestartChildren
  Scenario: rule RestartChildren — one-for-all restarts all children; siblings restart one microstep after they ran
    Given a team of counting workers "a", "b", "c" under a supervisor with strategy "one-for-all"
    And worker "b" of the team throws at 20 ms
    When the program runs in fast mode with timeout 45 ms
    Then worker "b" outputs the counts "1 at 0 ms; 2 at 10 ms; 1 at 20 ms microstep 1; 2 at 30 ms; 3 at 40 ms"
    And worker "a" outputs the counts "1 at 0 ms; 2 at 10 ms; 3 at 20 ms; 1 at 20 ms microstep 1; 2 at 30 ms; 3 at 40 ms"
    And worker "c" outputs the counts "1 at 0 ms; 2 at 10 ms; 3 at 20 ms; 1 at 20 ms microstep 1; 2 at 30 ms; 3 at 40 ms"

  @obligation:rule-success.RestartChildren
  Scenario: rule RestartChildren — rest-for-one restarts the failed child and the children after it
    Given a team of counting workers "a", "b", "c" under a supervisor with strategy "rest-for-one"
    And worker "b" of the team throws at 20 ms
    When the program runs in fast mode with timeout 45 ms
    Then worker "a" outputs the counts "1 at 0 ms; 2 at 10 ms; 3 at 20 ms; 4 at 30 ms; 5 at 40 ms"
    And worker "b" outputs the counts "1 at 0 ms; 2 at 10 ms; 1 at 20 ms microstep 1; 2 at 30 ms; 3 at 40 ms"
    And worker "c" outputs the counts "1 at 0 ms; 2 at 10 ms; 3 at 20 ms; 1 at 20 ms microstep 1; 2 at 30 ms; 3 at 40 ms"

  @obligation:rule-success.RestartChildren
  Scenario: rule RestartChildren — one-for-one restarts only the failed child
    Given a team of counting workers "a", "b", "c" under a supervisor with strategy "one-for-one"
    And worker "b" of the team throws at 20 ms
    When the program runs in fast mode with timeout 45 ms
    Then worker "a" outputs the counts "1 at 0 ms; 2 at 10 ms; 3 at 20 ms; 4 at 30 ms; 5 at 40 ms"
    And worker "b" outputs the counts "1 at 0 ms; 2 at 10 ms; 1 at 20 ms microstep 1; 2 at 30 ms; 3 at 40 ms"
    And worker "c" outputs the counts "1 at 0 ms; 2 at 10 ms; 3 at 20 ms; 4 at 30 ms; 5 at 40 ms"

  @obligation:rule-success.RestartChildren @obligation:rule-success.ChildStopsReacting
  @obligation:rule-success.ChildStartsFresh
  Scenario: rule RestartChildren, ChildStopsReacting, ChildStartsFresh — with a restart delay the child stays stopped until fault time + delay
    Given a team of counting workers "a", "b", "c" under a supervisor with strategy "one-for-one, restart after 15 ms"
    And worker "a" of the team throws at 20 ms
    When the program runs in fast mode with timeout 45 ms
    Then worker "a" outputs the counts "1 at 0 ms; 2 at 10 ms; 1 at 35 ms; 2 at 45 ms"

  @obligation:rule-success.StopChildren @obligation:rule-failure.RestartChildren.1
  Scenario: rule StopChildren, RestartChildren — stop ends a child for good; the others go on
    Given a team of counting workers "a", "b", "c" under a supervisor with strategy "one-for-one, default stop"
    And worker "a" of the team throws at 20 ms
    When the program runs in fast mode with timeout 45 ms
    Then worker "a" outputs the counts "1 at 0 ms; 2 at 10 ms"
    And worker "b" outputs the values "1, 2, 3, 4, 5"

  @obligation:rule-failure.RestartIntensityExceeded.1 @obligation:rule-failure.EscalateFault.1
  Scenario: rule RestartIntensityExceeded, EscalateFault — with directive stop no fault goes up from the team
    # The team has no supervisor: a fault raised on it (too many restarts, escalated) would fail the run.
    Given a team of counting workers "a", "b", "c" under a supervisor with strategy "one-for-one, default stop"
    And worker "a" of the team throws at 20 ms
    When the program runs in fast mode with timeout 45 ms
    Then the run succeeds
    And the team supervisor receives only a crash of worker "a" at "20 ms microstep 1"

  @obligation:rule-success.RestartIntensityExceeded @obligation:rule-failure.RestartChildren.2
  Scenario: rule RestartIntensityExceeded, RestartChildren — too many restarts in logical time escalate TooManyRestarts
    Given a team of counting workers "a", "b", "c" under a supervisor with strategy "one-for-one, at most 2 restarts within 100 ms"
    And worker "a" of the team throws at 20 ms, 40 ms, 60 ms
    And the team is supervised by an outer supervisor with strategy "one-for-one"
    When the program runs in fast mode with timeout 75 ms
    # The third fault's event at (60 ms, 1) is lost: the outer supervisor restarts the team there.
    Then the team supervisor receives faults at the tags "20 ms microstep 1; 40 ms microstep 1"
    And the outer supervisor receives only "too many restarts" of the team at "60 ms microstep 1", with limit 2 within 100 ms, after a crash of worker "a"
    And the last counts of worker "b" are "1 at 60 ms microstep 1; 2 at 70 ms"

  @obligation:config-default.default_max_restarts @obligation:config-default.default_within
  Scenario: config — the default strategy allows one restart within 5 s
    Given a team of counting workers "a", "b", "c" under a supervisor with strategy "one-for-one"
    And worker "a" of the team throws at 20 ms, 40 ms
    And the team is supervised by an outer supervisor with strategy "one-for-one"
    When the program runs in fast mode with timeout 45 ms
    Then the outer supervisor receives only "too many restarts" of the team at "40 ms microstep 1", with limit 1 within 5 s, after a crash of worker "a"

  @obligation:rule-success.EscalateFault
  Scenario: rule EscalateFault — escalate passes the fault to the supervisor of the owner
    Given a team of counting workers "a", "b", "c" under a supervisor with strategy "one-for-one, default escalate"
    And worker "a" of the team throws at 20 ms
    And the team is supervised by an outer supervisor with strategy "one-for-one"
    When the program runs in fast mode with timeout 45 ms
    Then the outer supervisor receives only an escalation from the team supervisor at "20 ms microstep 1", of a crash of worker "a"

  @obligation:rule-success.UnsupervisedFaultFailsRun @obligation:rule-failure.FaultDelivered.1
  Scenario: rule UnsupervisedFaultFailsRun, FaultDelivered — an escalation with no supervisor above fails the run
    Given a team of counting workers "a", "b", "c" under a supervisor with strategy "one-for-one, default escalate"
    And worker "a" of the team throws at 20 ms
    When the program runs in fast mode with timeout 45 ms
    Then the run fails because of an unhandled fault that mentions "unsupervised fault"

  @obligation:rule-success.UnsupervisedFaultFailsRun
  Scenario: rule UnsupervisedFaultFailsRun — an exception in a reactor without a supervisor fails the run
    Given a counting worker "a" without a supervisor that throws at 20 ms
    When the program runs in fast mode with timeout 45 ms
    Then the run fails because of an unhandled fault that mentions "boom"

  @obligation:rule-success.WatchedWatchdogExpiryIsFault @obligation:rule-success.SwitchToFallbackMode
  Scenario: rule SwitchToFallbackMode — a watched watchdog expiry switches to the fallback mode
    Given a controller whose primary kicks a watched 25 ms watchdog every 10 ms until 30 ms, with a backup as fallback mode
    When the program runs in fast mode with timeout 70 ms
    Then the controller supervisor receives only a watchdog expiry of the primary at "45 ms microstep 1"
    And the controller outputs "1 at 0 ms; 1 at 10 ms; 1 at 20 ms; 2 at 50 ms; 2 at 60 ms; 2 at 70 ms"

  @obligation:rule-success.WatchedWatchdogExpiryIsFault
  Scenario: rule SwitchToFallbackMode — in real time a watchdog expiry also switches to the fallback mode
    # Physical expiry: a wide margin (80 ms watchdog, 10 ms kicks) against CPU load.
    Given a controller whose primary kicks a watched 80 ms watchdog every 10 ms until 30 ms and records its lag, with a backup as fallback mode
    When the program runs in real time with timeout 250 ms
    Then the controller supervisor receives only watchdog expiries of the primary, exactly one unless a kick lagged more than 70 ms
    And the controller ends on the backup

  @obligation:rule-failure.WatchedWatchdogExpiryIsFault.2
  Scenario: rule WatchedWatchdogExpiryIsFault — the expiry of a watchdog the supervisor does not watch is no fault
    Given the same controller whose primary's watchdog is not watched by the supervisor
    When the program runs in fast mode with timeout 70 ms
    Then no fault is reported and the controller never switches to the backup

  @obligation:rule-failure.WatchedWatchdogExpiryIsFault.1
  Scenario: rule WatchedWatchdogExpiryIsFault — the expiry of a watchdog without a supervisor is no fault
    Given the same controller without a supervisor
    When the program runs in fast mode with timeout 70 ms
    Then the run succeeds
    And no fault is reported and the controller never switches to the backup

  @obligation:rule-success.BodyCrashes
  Scenario: rule BodyCrashes — a failing watchdog handler is a fault; its state writes are lost
    Given a supervised reactor whose watchdog handler writes state, then throws
    When the program runs in fast mode with timeout 45 ms
    Then the supervisor receives only a crash of the watchdog handler at "5 ms microstep 1"
    And the watchdog's reaction outputs "0 at 5 ms"

  @obligation:rule-success.DeadlineMissIsFault
  Scenario: rule DeadlineMissIsFault — a missed deadline fault is a fault and the body does not run
    # "Blocks d": under a virtual clock the sender's reaction at 50 ms has a cost of d; a pure body
    # cannot sleep.
    Given a sender that blocks 25 ms at 50 ms and a supervised receiver with a 10 ms deadline fault
    When the program runs under a virtual clock in real time with timeout 160 ms
    Then the miss at 50 ms is a deadline fault at 50 ms microstep 1, the body did not run then, and each tick either ran or missed

  @obligation:rule-failure.DeadlineMissIsFault.1
  Scenario: rule DeadlineMissIsFault — a plain deadline runs its handler; no fault
    Given a sender that blocks 25 ms at 50 ms and a supervised receiver with a plain 10 ms deadline
    When the program runs under a virtual clock in real time with timeout 160 ms
    Then the deadline handler ran at 50 ms and no fault is reported

  @obligation:rule-success.TardyMessageIsFault
  Scenario: rule TardyMessageIsFault — with maxwait a late message is a Tardy fault at the tag of its late delivery
    # The sender sends only at 50 ms; its body takes 300 ms of virtual time, so the message leaves
    # at 350 ms, after maxwait let the receiver begin 50 ms (at 70 ms; the virtual clock sees the
    # maxwait wake). The receiver is then at 300 ms: the message comes one microstep later. The step
    # checks both physical times. The message is delivered long before the last tag (1 s).
    Given a sender enclave that sends only at 50 ms, in a body that takes 300 ms, and a receiver enclave with maxwait 20 ms; the sink is supervised
    When the program runs under a virtual clock in real time with timeout 1 sec
    Then the message of 50 ms is a tardy fault of the sink at the tag of its late delivery, where the sink processes it
    And the tardy fault of the sink is at "300 ms microstep 1"

  @obligation:rule-failure.TardyMessageIsFault.1
  Scenario: rule TardyMessageIsFault — a late message to an unsupervised sink is no fault and no error
    # The sender sends every 50 ms; its body at 50 ms takes 80 ms of virtual time. Maxwait lets the
    # receiver begin 50 ms at 70 ms and 100 ms at 120 ms; the messages of 50 ms and 100 ms leave at
    # 130 ms, both late, and come at 100 ms microsteps 1 and 2.
    Given a sender enclave that blocks 80 ms at 50 ms and a receiver enclave with maxwait 20 ms whose sink is not supervised
    When the program runs under a virtual clock in real time with timeout 200 ms
    Then the messages of 50 ms and 100 ms reach the unsupervised sink late, at "100 ms microstep 1; 100 ms microstep 2", and no fault is raised
    And the unsupervised sink counts every value it gets, in order, and nothing fails

  @obligation:rule-success.ChildStartsFresh
  Scenario: rule ChildStartsFresh — a restart restores the declared structure
    Given a pool that creates a worker every 10 ms, deletes its declared child at 10 ms and throws at 30 ms
    When the program runs in fast mode with timeout 45 ms
    Then the pool supervisor receives only a crash of the pool's second reaction at "30 ms microstep 1"
    # The deleted declared child comes back; the dynamic ones are dropped without shutdown.
    And pool child "fixed" outputs "70 at 0 ms; 70 at 30 ms microstep 1"
    And pool child "w0" outputs "0 at 0 ms; 0 at 30 ms microstep 1"
    And pool child "w1" outputs "10 at 10 ms; 10 at 40 ms"
    And pool child "w3" outputs "30 at 30 ms"
    # Nothing is left before the 45 ms timeout: the run ends one microstep after 40 ms.
    And the pool shuts down "fixed at 10 ms; fixed at 40 ms; w0 at 40 ms microstep 1; w1 at 40 ms microstep 1"

  @obligation:invariant.TraceIndependentOfWorkers
  Scenario: invariant TraceIndependentOfWorkers — supervision traces do not depend on the worker count
    Then for every deterministic supervision program, 4 workers give the trace of 1 worker

  @obligation:invariant.SupervisedAreOwnChildren @obligation:invariant.OneSupervisorPerChild
  Scenario: invariant OneSupervisorPerChild — assembly rejects bad supervisors
    Given a reactor that supervises one child twice and supervises a grandchild
    When the program runs in fast mode with timeout 45 ms
    Then assembly fails with "two supervisors" and "is not a child of"

  # Typed faults (E6): `.throws[X]` declares checked exceptions; `onCrash[X](d)` decides by type.

  @obligation:rule-success.CrashRuleDecides @obligation:rule-success.BodyThrowsCheckedException
  Scenario: rule CrashRuleDecides, BodyThrowsCheckedException — a crash rule chooses the directive by the type of the exception
    # The strategy is built in safe code: Strategy.oneForOne.otherwise(Directive.Stop).onCrash[DeviceError](Directive.Resume).
    # The worker's body declares the checked exception: .throws[DeviceError].
    Given a team of counting workers "a", "b", "c" whose supervisor stops by default and resumes on a DeviceError, where worker "a" throws a "reactors.features.steps.DeviceError" at 20 ms
    When the program runs in fast mode with timeout 45 ms
    Then worker "a" outputs the counts "1 at 0 ms; 2 at 10 ms; 3 at 30 ms; 4 at 40 ms"

  @obligation:rule-success.CrashRuleDecides
  Scenario: rule CrashRuleDecides — a rule for a class matches its subclasses; the crash carries the type names of the exception
    Given a team of counting workers "a", "b", "c" whose supervisor stops by default and resumes on a DeviceError, where worker "a" throws a "reactors.features.steps.DeviceTimeout" at 20 ms
    When the program runs in fast mode with timeout 45 ms
    Then the team supervisor receives only a crash of worker "a" at "20 ms microstep 1", with the exception types "reactors.features.steps.DeviceTimeout, reactors.features.steps.DeviceError, java.lang.Exception, java.lang.Throwable"
    And worker "a" outputs the counts "1 at 0 ms; 2 at 10 ms; 3 at 30 ms; 4 at 40 ms"

  @obligation:rule-success.CrashRuleDecides
  Scenario Outline: rule CrashRuleDecides — the rule of the nearest type wins, whatever the order of the rules, before the kind rule
    Given a team of counting workers "a", "b", "c" under a supervisor with strategy "<strategy>", where worker "a" throws a "reactors.features.steps.DeviceTimeout" at 20 ms
    When the program runs in fast mode with timeout 45 ms
    Then worker "a" outputs the counts "1 at 0 ms; 2 at 10 ms; 3 at 30 ms; 4 at 40 ms"

    Examples:
      | strategy                                                                                                             |
      | one-for-one, on crash reactors.features.steps.DeviceError stop, on crash reactors.features.steps.DeviceTimeout resume |
      | one-for-one, on crash reactors.features.steps.DeviceTimeout resume, on crash reactors.features.steps.DeviceError stop |
      | one-for-one, default stop, on crashed stop, on crash java.lang.Exception resume                                      |

  @obligation:rule-failure.CrashRuleDecides.2
  Scenario: rule CrashRuleDecides — without a crash rule for a type of the exception, the default decides
    Given a team of counting workers "a", "b", "c" whose supervisor stops by default and resumes on a DeviceError, where worker "a" throws a "java.lang.IllegalStateException" at 20 ms
    When the program runs in fast mode with timeout 45 ms
    Then worker "a" outputs the counts "1 at 0 ms; 2 at 10 ms"

  @obligation:rule-failure.CrashRuleDecides.2
  Scenario: rule CrashRuleDecides — without a crash rule for a type of the exception, the rule for the kind crashed decides
    Given a team of counting workers "a", "b", "c" under a supervisor with strategy "one-for-one, default stop, on crashed restart, on crash reactors.features.steps.DeviceError resume", where worker "a" throws a "java.lang.IllegalStateException" at 20 ms
    When the program runs in fast mode with timeout 45 ms
    Then worker "a" outputs the counts "1 at 0 ms; 2 at 10 ms; 1 at 20 ms microstep 1; 2 at 30 ms; 3 at 40 ms"

  @obligation:rule-failure.CrashRuleDecides.1
  Scenario: rule CrashRuleDecides — crash rules do not decide a fault of another kind, such as an escalated crash
    Given a team of counting workers "a", "b", "c" under a supervisor with strategy "one-for-one, default escalate"
    And worker "a" of the team throws at 20 ms
    And the team is supervised by an outer supervisor with strategy "one-for-one, default stop, on crash java.lang.Throwable restart"
    When the program runs in fast mode with timeout 45 ms
    Then the outer supervisor receives only an escalation from the team supervisor at "20 ms microstep 1", of a crash of worker "a"
    And worker "b" outputs the values "1, 2, 3"

  @obligation:rule-failure.BodyThrowsCheckedException.1
  Scenario: rule BodyThrowsCheckedException — a body that throws a checked exception it does not declare does not compile
    Given a reaction that throws a checked exception it does not declare with throws
    Then the program does not compile, with an error that contains "The capability to throw exception Overheated is missing"
