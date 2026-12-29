Feature: Feature interplay
  Mutations, supervision, enclaves, watchdogs and federation compose. A mutation may run in an
  enclave, next to watchdogs and inside a federate; a reactor created by a mutation can be
  supervised; a restart restores the declared structure; a fault no supervisor handles stops the
  whole federation, or with FailFederate fails only its federate. Connections between enclaves and
  between federates stay static.
  Spec: specs/019-feature-interplay.allium. Document: docs/features/019-feature-interplay.md.

  The programs are described in docs/features/019-feature-interplay.md. Logged faults read
  "Crashed(reactor, reaction, error)". Fast-mode runs use 1 and 4 workers and must give one trace.

  # Mutations and watchdogs

  @obligation:rule-success.WatchdogSurvivesReassembly @obligation:rule-failure.WatchdogSurvivesReassembly.1
  Scenario: rule WatchdogSurvivesReassembly — a reassembly keeps armed watchdogs; created ones fire, deleted ones never
    When the interplay program "watchdog nursery" runs in fast mode with timeout 50 ms on 1 and 4 workers
    Then interplay port "main.out" has the values "25 ms: -1"
    And the nursery kids together output "5 ms: 0, 25 ms: 2, 45 ms: 4"

  @obligation:rule-success.WatchdogSurvivesReassembly
  Scenario: rule WatchdogSurvivesReassembly — real time gives the fast-mode tags across reassemblies
    When the interplay program "watchdog nursery" runs in real time with timeout 60 ms
    Then interplay port "main.out" has the values "25 ms: -1"
    And the nursery kids together output "5 ms: 0, 25 ms: 2, 45 ms: 4"

  @obligation:rule-success.WatchdogSurvivesReassembly
  Scenario: rule WatchdogSurvivesReassembly — a blocked watchdog timer thread neither loses nor moves expiries
    Given the watchdog timer thread is blocked for the whole run
    When the interplay program "watchdog nursery" runs in real time with timeout 60 ms
    Then interplay port "main.out" has the values "25 ms: -1"
    And the nursery kids together output "5 ms: 0, 25 ms: 2, 45 ms: 4"

  # Mutations and enclaves

  @obligation:invariant.CompositionEqualsTwin @obligation:rule-failure.BoundaryChangeRejected.1
  Scenario: invariant CompositionEqualsTwin, BoundaryChangeRejected — mutations inside an enclave give the trace of the program without enclaves
    When the interplay program "enclave bank" runs in fast mode with timeout 30 ms on 1 and 4 workers
    Then the trace equals the trace of the interplay program "bank without enclaves"
    And interplay port "main.sink.got" has the lists "2 ms: 0 | 4 ms: 6 | 5 ms: 2 4 | 5 ms microstep 1: 0 | 7 ms: 0 | 10 ms: 8"
    And a reaction of "main.spawner.w2" ran

  @obligation:rule-success.BoundaryChangeRejected
  Scenario: rule BoundaryChangeRejected — connections between enclaves are static
    Then running the interplay program "connect across enclaves" fails with "crosses enclaves"
    And running the interplay program "delete a reactor connected to an enclave" fails with "has a connection to another enclave"
    And running the interplay program "create a reactor that contains an enclave" fails with "contains enclave"

  # Mutations and supervision

  @obligation:rule-success.CreatedChildSupervised @obligation:rule-entity-creation.CreatedChildSupervised.1 @obligation:rule-failure.FailedMutationIsFault.1
  Scenario: rule CreatedChildSupervised, FailedMutationIsFault — a reactor created by a mutation can be supervised
    When the interplay program "supervised created child" runs in fast mode with timeout 45 ms on 1 and 4 workers
    Then interplay port "main.d.out" has the values "10 ms: 1, 20 ms: 2, 30 ms microstep 1: 1, 40 ms: 2"
    And interplay port "main.s0.out" has the values "0 ms: 1, 10 ms: 2, 20 ms: 3, 30 ms: 4, 40 ms: 5"
    And the supervisor log "main.log" is "30 ms microstep 1: Crashed(main.d, main.d.reaction_1, java.lang.IllegalStateException: boom)"

  @obligation:rule-success.RestartRestoresDeclared @obligation:rule-failure.RestForOneFollowsStartOrder.1
  Scenario: rule RestartRestoresDeclared, RestForOneFollowsStartOrder — one-for-all restarts dynamic children too, and the declared child started before the failing one
    When the interplay program "one-for-all with a dynamic child" runs in fast mode with timeout 45 ms on 1 and 4 workers
    Then interplay port "main.d.out" has the values "10 ms: 1, 20 ms: 2, 30 ms: 3, 30 ms microstep 1: 1, 40 ms: 2"
    And interplay port "main.s0.out" has the values "0 ms: 1, 10 ms: 2, 20 ms: 3, 30 ms microstep 1: 1, 40 ms: 2"

  @obligation:rule-failure.CreatedChildSupervised.1
  Scenario: rule CreatedChildSupervised — a deleted child is not restarted
    When the interplay program "one-for-all after deleting the dynamic child" runs in fast mode with timeout 45 ms on 1 and 4 workers
    Then interplay port "main.d.out" has the values "10 ms: 1, 20 ms: 2"
    And interplay port "main.s0.out" has the values "0 ms: 1, 10 ms: 2, 20 ms: 3, 30 ms: 4, 40 ms microstep 1: 1"

  @obligation:rule-failure.CreatedChildSupervised.1
  Scenario: rule CreatedChildSupervised — a deleted declared child stays deleted when the dynamic one restarts
    When the interplay program "one-for-all after deleting the declared child" runs in fast mode with timeout 45 ms on 1 and 4 workers
    Then interplay port "main.s0.out" has the values "0 ms: 1, 10 ms: 2, 20 ms: 3"
    And interplay port "main.d.out" has the values "10 ms: 1, 20 ms: 2, 30 ms microstep 1: 1, 40 ms: 2"

  @obligation:rule-success.FailedMutationIsFault
  Scenario: rule FailedMutationIsFault — an exception or a rejected change in a mutation is a fault
    When the interplay program "fickle host" runs in fast mode with timeout 45 ms on 1 and 4 workers
    Then the supervisor log "main.log" has faults at "20 ms microstep 1, 40 ms microstep 1"
    And fault 1 in the log "main.log" is a crash of "main.f" in "main.f.spawn" with an error containing "mutation boom"
    And fault 2 in the log "main.log" is a crash of "main.f" in "main.f.spawn" with an error containing "main.f already has a child w0"
    And interplay port "main.f.w0.out" has the values "0 ms: 0, 20 ms microstep 1: 0, 40 ms microstep 1: 0"
    And interplay port "main.f.w1.out" has the values "10 ms: 10, 30 ms: 10"

  @obligation:rule-failure.FailedMutationIsFault.2
  Scenario: rule FailedMutationIsFault — without a supervisor, an exception in a mutation fails the run
    Then running the interplay program "unsupervised fickle spawner" fails with "mutation boom"

  @obligation:rule-success.RestartRestoresDeclared
  Scenario: rule RestartRestoresDeclared — a restart brings back deleted declared children and drops dynamic ones without shutdown
    When the interplay program "pool host" runs in fast mode with timeout 45 ms on 1 and 4 workers
    Then the supervisor log "main.log" is "30 ms microstep 1: Crashed(main.pool, main.pool.reaction_2, java.lang.IllegalStateException: pool)"
    And interplay port "main.pool.fixed.out" has the values "0 ms: 70, 30 ms microstep 1: 70"
    And interplay port "main.pool.w0.out" has the values "0 ms: 0, 30 ms microstep 1: 0"
    And interplay port "main.pool.w1.out" has the values "10 ms: 10, 40 ms: 10"
    And interplay port "main.pool.w3.out" has the values "30 ms: 30"
    And the shutdown reactions run at "10 ms: main.pool.fixed, 40 ms: main.pool.fixed, 40 ms microstep 1: main.pool.w0, 40 ms microstep 1: main.pool.w1"

  @obligation:rule-success.RestForOneFollowsStartOrder @obligation:rule-failure.RestForOneFollowsStartOrder.2
  Scenario: rule RestForOneFollowsStartOrder — rest-for-one restarts declared children first, then dynamic ones
    When the interplay program "crew with b failing" runs in fast mode with timeout 45 ms on 1 and 4 workers
    Then interplay port "main.a.out" has the values "0 ms: 1, 10 ms: 2, 20 ms: 3, 30 ms: 4, 40 ms: 5"
    And interplay port "main.b.out" has the values "0 ms: 1, 10 ms: 2, 20 ms microstep 1: 1, 30 ms: 2, 40 ms: 3"
    And interplay port "main.d1.out" has the values "0 ms: 1, 10 ms: 2, 20 ms: 3, 20 ms microstep 1: 1, 30 ms: 2, 40 ms: 3"
    And interplay port "main.d2.out" has the values "0 ms: 1, 10 ms: 2, 20 ms: 3, 20 ms microstep 1: 1, 30 ms: 2, 40 ms: 3"

  @obligation:rule-success.RestForOneFollowsStartOrder @obligation:rule-failure.RestForOneFollowsStartOrder.2
  Scenario: rule RestForOneFollowsStartOrder — a failing dynamic child restarts only the children started after it
    When the interplay program "crew with d1 failing" runs in fast mode with timeout 45 ms on 1 and 4 workers
    Then interplay port "main.a.out" has the values "0 ms: 1, 10 ms: 2, 20 ms: 3, 30 ms: 4, 40 ms: 5"
    And interplay port "main.b.out" has the values "0 ms: 1, 10 ms: 2, 20 ms: 3, 30 ms: 4, 40 ms: 5"
    And interplay port "main.d1.out" has the values "0 ms: 1, 10 ms: 2, 20 ms microstep 1: 1, 30 ms: 2, 40 ms: 3"
    And interplay port "main.d2.out" has the values "0 ms: 1, 10 ms: 2, 20 ms: 3, 20 ms microstep 1: 1, 30 ms: 2, 40 ms: 3"

  @obligation:rule-success.RestartRestoresDeclared
  Scenario: rule RestartRestoresDeclared — a dynamic bank under a supervisor restarts empty after a bad request
    When the interplay program "supervised bank" runs in fast mode with timeout 10 ms on 1 and 4 workers
    Then the supervisor log "main.host.log" is "1 ms microstep 1: Crashed(main.host.bank.r1, main.host.bank.r1.reaction_1, java.lang.IllegalStateException: bad request 13)"
    And interplay port "main.sink.got" has the lists "4 ms: 4 2"

  # Mutations, supervision and federation

  @obligation:invariant.CompositionEqualsTwin @obligation:rule-failure.UnhandledFederateFaultStopsFederation.1
  Scenario Template: invariant CompositionEqualsTwin, UnhandledFederateFaultStopsFederation — mutations and supervision inside federates give the trace without federates (<coordination>, <transport>)
    When the federated supervised bank runs with <coordination> coordination <transport> in fast mode with timeout 20 ms
    Then the federation gives the trace and final tags of the supervised bank without federates
    And the bank's supervisor logs a fault

    Examples:
      | coordination  | transport |
      | decentralized | in memory |
      | centralized   | in memory |
      | decentralized | over TCP  |
      | centralized   | over TCP  |

  @obligation:rule-success.UnhandledFederateFaultStopsFederation
  Scenario Template: rule UnhandledFederateFaultStopsFederation — an escalation beyond a federate stops the federation (<coordination>, <transport>)
    When the escalating federation runs with <coordination> coordination <transport> in real time with timeout 500 ms
    Then every federate ends at one tag (t, 1) with t a multiple of 10 ms from 20 ms up to the physical time the run took
    And the federation reports one unhandled fault containing "Escalated(main.esc,main.esc.sup"
    And checking the federation result fails with "unsupervised fault at"

    Examples:
      | coordination  | transport |
      | decentralized | in memory |
      | centralized   | in memory |
      | decentralized | over TCP  |
      | centralized   | over TCP  |

  # The failing-relay federation: src sends 0, 1, 2, ... every 10 ms to sink, directly and through
  # relay, which forwards ten times the value; relay's reaction throws at 3 (30 ms), unsupervised.
  @obligation:rule-success.UnhandledFaultFailsOnlyItsFederate @obligation:rule-failure.UnhandledFederateFaultStopsFederation.2
  Scenario Template: rule UnhandledFaultFailsOnlyItsFederate, UnhandledFederateFaultStopsFederation — with FailFederate the faulty federate fails alone (reactor-c MSG_TYPE_FAILED); the others run to the timeout, its input absent after its last message (<coordination>, <transport>, <mode>)
    When the failing-relay federation with policy FailFederate runs with <coordination> coordination <transport> in <mode> with timeout 100 ms
    Then federate "relay" fails alone with an error containing "unsupervised fault at (30000000, 0): Crashed(main.relay"
    And the other federates end at (100 ms, 0)
    And federated port "main.sink.gotDirect" has the values "0 ms: 0, 10 ms: 1, 20 ms: 2, 30 ms: 3, 40 ms: 4, 50 ms: 5, 60 ms: 6, 70 ms: 7, 80 ms: 8, 90 ms: 9, 100 ms: 10"
    And federated port "main.sink.gotRelayed" has the values "0 ms: 0, 10 ms: 10, 20 ms: 20"
    And the federation reports no unhandled fault

    Examples:
      | coordination  | transport | mode      |
      | decentralized | in memory | fast mode |
      | centralized   | in memory | fast mode |
      | decentralized | over TCP  | fast mode |
      | centralized   | over TCP  | fast mode |
      | decentralized | in memory | real time |
      | centralized   | in memory | real time |

  @obligation:rule-success.UnhandledFederateFaultStopsFederation @obligation:rule-failure.UnhandledFaultFailsOnlyItsFederate.1
  @obligation:rule-failure.StopTagFollowsSourceProgress.1
  # Real time, physical by nature: relay fails at 30 ms; the stop round must end within 1 s - 30 ms (a 100 ms
  # timeout left 70 ms: a loaded cold JVM gave the timeout tag, 2026-12-29). Then relay and sink stop before it.
  Scenario Template: rule UnhandledFederateFaultStopsFederation, UnhandledFaultFailsOnlyItsFederate, StopTagFollowsSourceProgress — the same fault with the default policy stops the federation; no federate fails (<coordination>, real time)
    When the failing-relay federation with policy StopFederation runs with <coordination> coordination in memory in real time with timeout 1 sec
    Then federates "relay" and "sink" end at one tag before 1 sec
    And the federation reports one unhandled fault containing "flaky at 3"
    And checking the federation result fails with "unsupervised fault at (30000000, 0)"

    Examples:
      | coordination  |
      | decentralized |
      | centralized   |

  @obligation:rule-success.UnhandledFederateFaultStopsFederation @obligation:rule-failure.UnhandledFaultFailsOnlyItsFederate.1
  # Fast mode: src runs free. If it is still live at the timeout tag when the stop query reaches it,
  # it answers the timeout plus one microstep and the consensus tag is the timeout (spec 019
  # StopTagFollowsSourceProgress; the two scenarios below fix each case). Relay and sink still stop
  # at one tag, at the latest the timeout.
  Scenario Template: rule UnhandledFederateFaultStopsFederation, UnhandledFaultFailsOnlyItsFederate — in fast mode the federation stops at one tag no later than the timeout (<coordination>)
    When the failing-relay federation with policy StopFederation runs with <coordination> coordination in memory in fast mode with timeout 100 ms
    Then federates "relay" and "sink" end at one tag no later than 100 ms
    And the federation reports one unhandled fault containing "flaky at 3"
    And checking the federation result fails with "unsupervised fault at (30000000, 0)"

    Examples:
      | coordination  |
      | decentralized |
      | centralized   |

  @obligation:rule-success.StopTagFollowsSourceProgress
  # Costs of the platform: the body of relay at 20 ms takes 300 ms, so src (free in fast mode) has
  # begun its last tag (100 ms) before relay fails at 30 ms, unless src lags 300 ms; the body of src
  # at 100 ms takes 600 ms, so src is still live at the timeout tag when the stop query comes,
  # unless relay lags 300 ms. src answers (100 ms, 1), so relay and sink run to the timeout.
  Scenario Template: rule StopTagFollowsSourceProgress — in fast mode a source live at the timeout tag moves the stop tag to the timeout (<coordination>)
    Given the body of federate "relay" at 20 ms takes 300 ms
    And the body of federate "src" at 100 ms takes 600 ms
    When the failing-relay federation with policy StopFederation runs with <coordination> coordination in memory in fast mode with timeout 100 ms
    Then federates "relay" and "sink" end at 100 ms microstep 0
    And the federation reports one unhandled fault containing "flaky at 3"
    And checking the federation result fails with "unsupervised fault at (30000000, 0)"

    Examples:
      | coordination  |
      | decentralized |
      | centralized   |

  @obligation:rule-failure.StopTagFollowsSourceProgress.2
  # The body of relay at 20 ms takes 300 ms: src runs to the timeout and resigns before relay fails
  # at 30 ms, unless src lags 300 ms. The RTI does not ask src; relay and sink stop at one tag
  # before the timeout (the strict check of real time, in fast mode).
  Scenario Template: rule StopTagFollowsSourceProgress — in fast mode a source that has ended does not move the stop tag (<coordination>)
    Given the body of federate "relay" at 20 ms takes 300 ms
    When the failing-relay federation with policy StopFederation runs with <coordination> coordination in memory in fast mode with timeout 100 ms
    Then federates "relay" and "sink" end at one tag before 100 ms
    And the federation reports one unhandled fault containing "flaky at 3"
    And checking the federation result fails with "unsupervised fault at (30000000, 0)"

    Examples:
      | coordination  |
      | decentralized |
      | centralized   |

  @obligation:rule-success.UnhandledFederateFaultStopsFederation @obligation:rule-success.BoundaryChangeRejected
  Scenario: rule UnhandledFederateFaultStopsFederation — a connection across federates is rejected; the federation stops
    When the thief federation runs with decentralized coordination in memory in real time with timeout 500 ms
    Then every federate ends at one tag (t, 1) with t a multiple of 10 ms from 0 ms up to the physical time the run took
    And the federation reports one unhandled fault containing "crosses federates (main.src, main.thief)"

  # The sender's body for its only value (50 ms) takes 400 ms (a cost of the platform), so the value
  # leaves at 450 ms, when the sink (maxwait 0) has long passed 60 ms: tardy unless the sink lags its
  # clock by 340 ms; the step checks both physical times. The in-memory transport delivers it long
  # before the timeout (550 ms of slack). With 60 ms of latency and six values a sink that lagged
  # 60 ms behind its clock got every value on time (2026-12-07).
  @obligation:rule-success.TardyMessageIsFault
  Scenario: rule TardyMessageIsFault — a tardy link message is a Tardy fault of the supervised receiver
    When the slow guarded pipeline runs in memory in real time with timeout 1 sec
    Then the sender of the slow guarded pipeline sent after the sink had begun 60 ms
    And each tardy message at the guarded sink is one Tardy fault of "main.sink.s" at port "main.sink.s.in" with its intended tag

  @obligation:rule-failure.TardyMessageIsFault.1
  Scenario: rule TardyMessageIsFault — a message on time is no fault
    When the guarded pipeline runs in memory in fast mode with timeout 100 ms
    Then the guarded sink gets no tardy message and its supervisor logs no fault

  @obligation:rule-failure.TardyMessageIsFault.2
  Scenario: rule TardyMessageIsFault — an unsupervised receiver runs its tardy handler; there is no fault
    Given the federated pipeline with decentralized coordination
    And the relay-to-sink link has no after delay
    And the sink federate has maxwait 0 ms
    And every link message takes 300 ms on the in-memory transport
    When the federation runs in memory in real time with timeout 1 sec
    Then some messages are tardy at the sink, each delivered one microstep after a tag of the sink, intended for microstep 0 of a multiple of 10 ms
    And the federation reports no unhandled fault

  # All features together: the ResilientFederation example

  @obligation:rule-success.RestartRestoresDeclared @obligation:rule-success.WatchdogSurvivesReassembly
  Scenario: rule RestartRestoresDeclared — ResilientFederation: a crashed job restarts the bank; a hang switches to the backup
    When the example ResilientFederation runs with all federates in this process
    Then the example reports no unhandled fault
    And the example's port "main.pool.log" logs "5 ms microstep 1: Crashed(main.pool.bank.r1, main.pool.bank.r1.reaction_1, java.lang.IllegalArgumentException: bad request 13)"
    And the example's port "main.pool.out" has the values "5 ms: 6, 15 ms: 4, 20 ms: 2, 25 ms: 0, 30 ms: 8, 35 ms: 10, 40 ms: 12"
    And the example's port "main.ctl.log" logs "55 ms microstep 1: WatchdogExpired(main.ctl.p, main.ctl.p.alive)"
    And the example's port "main.ctl.applied" has the values "0 ms: 0, 10 ms: 12, 20 ms: 4, 30 ms: 16, 60 ms: 12, 70 ms: 12, 80 ms: 12, 90 ms: 12"

  @obligation:invariant.CompositionEqualsTwin
  Scenario: invariant CompositionEqualsTwin — ResilientFederation: the Scala DSL twin with the library DynamicBank gives the same trace
    When the example ResilientFederation runs with all federates in this process
    Then the Scala DSL twin of ResilientFederation gives the same trace, with the federates "src, pool, ctl"
