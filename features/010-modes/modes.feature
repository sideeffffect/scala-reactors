Feature: Modes
  A modal reactor has disjoint modes, and exactly one of them is active. A reaction requests a
  transition; the old mode stops at the end of the tag and the new one starts one microstep later.
  Timers and actions in a mode follow mode-local time.
  Spec: specs/010-modes.allium. Document: docs/features/010-modes.md.

  @obligation:rule-success.ModalReactorStarts @obligation:projection.ModalReactor.initial_modes
  Scenario: rule ModalReactorStarts — only the initial mode is active at start
    Given a modal reactor with the modes "one (initial), two"
    And mode "one" has a timer with offset 0 ms and period 10 ms
    And mode "two" has a timer with offset 0 ms and period 10 ms
    When the program runs in fast mode with timeout 25 ms
    Then the mode reactions of "main.m" run at
      | time  | microstep | reaction  |
      | 0 ms  | 0         | one_timer |
      | 10 ms | 0         | one_timer |
      | 20 ms | 0         | one_timer |

  @obligation:rule-failure.ModalReactorStarts.1
  Scenario: rule ModalReactorStarts — a modal reactor needs exactly one initial mode
    Given a modal reactor with the modes "one (initial), two (initial)"
    When the program runs in fast mode with timeout 10 ms
    Then the modal program is rejected with an error containing "must have exactly one initial mode, has 2"

  @obligation:rule-failure.ModalReactorStarts.1
  Scenario: rule ModalReactorStarts — a modal reactor without an initial mode is rejected
    Given a modal reactor with the modes "one, two"
    When the program runs in fast mode with timeout 10 ms
    Then the modal program is rejected with an error containing "must have exactly one initial mode, has 0"

  @obligation:rule-success.ReactionRequestsMode
  Scenario: rule ReactionRequestsMode — the last request of a tag wins, in reaction order
    Given a modal reactor with the modes "one (initial), two, three"
    And mode "two" has a timer with offset 0 ms and period 10 ms
    And mode "three" has a timer with offset 0 ms and period 10 ms
    And at 5 ms mode "one" switches to mode "two" with a reset transition
    And at 5 ms mode "one" switches to mode "three" with a reset transition
    When the program runs in fast mode with timeout 20 ms
    Then the mode reactions of "main.m" run at
      | time  | microstep | reaction    |
      | 5 ms  | 1         | three_timer |
      | 15 ms | 0         | three_timer |
    And reaction "two_timer" of the modal reactor never runs

  @obligation:rule-failure.ReactionRequestsMode.1
  Scenario: rule ReactionRequestsMode — a reaction cannot target a mode of another reactor
    Given a modal reactor whose reaction declares a mode of its child as a target
    When the program runs in fast mode with timeout 10 ms
    Then the modal program is rejected with an error containing "mode main.c.x does not belong to main"

  @obligation:rule-failure.ReactionRequestsMode.2
  Scenario: rule ReactionRequestsMode — a reaction must declare the transition as an effect
    Given a modal reactor with the modes "one (initial), two"
    And at 5 ms mode "one" switches to mode "two" without declaring the transition
    When the program runs in fast mode with timeout 10 ms
    Then the modal program is rejected with an error containing "without declaring it"

  @obligation:rule-success.ModeSwitchesAtEndOfTag @obligation:derived.Mode.is_active
  @obligation:invariant.InactiveModesAreSuspended
  Scenario: rule ModeSwitchesAtEndOfTag — the old mode reacts at the switch tag, the new one a microstep later
    Given a modal reactor with the modes "one (initial), two"
    And mode "one" has a timer with offset 0 ms and period 10 ms
    And mode "two" has a timer with offset 0 ms and period 10 ms
    And at 20 ms mode "one" switches to mode "two" with a reset transition
    When the program runs in fast mode with timeout 35 ms
    Then the mode reactions of "main.m" run at
      | time  | microstep | reaction  |
      | 0 ms  | 0         | one_timer |
      | 10 ms | 0         | one_timer |
      | 20 ms | 0         | one_timer |
      | 20 ms | 1         | two_timer |
      | 30 ms | 0         | two_timer |

  @obligation:rule-failure.ModeSwitchesAtEndOfTag.1
  Scenario: rule ModeSwitchesAtEndOfTag — without a request the mode does not change
    Given a modal reactor with the modes "one (initial), two"
    And mode "one" has a timer with offset 0 ms and period 10 ms
    And mode "two" has a timer with offset 0 ms and period 10 ms
    And at 15 ms mode "two" switches to mode "one" with a reset transition
    When the program runs in fast mode with timeout 30 ms
    Then reaction "one_timer" of the modal reactor runs at the times 0 ms, 10 ms, 20 ms, 30 ms
    And reaction "two_timer" of the modal reactor never runs

  @obligation:rule-success.ModeSwitchesAtEndOfTag
  Scenario: rule ModeSwitchesAtEndOfTag — for any network, the old mode stops at the switch and the new one starts fresh
    Then for any network, a copy in the old mode stops at the switch and a copy in the new mode starts fresh one microstep later

  @obligation:rule-success.ResetEntry @obligation:rule-failure.ResetEntry.1
  @obligation:rule-success.HistoryEntry
  Scenario: rule ResetEntry and rule HistoryEntry — history keeps local time and state, reset restarts timers and reset state
    Given a modal reactor with the modes "one (initial), two"
    And mode "one" has a timer with offset 0 ms and period 100 ms
    And mode "two" has a timer with offset 0 ms and period 100 ms
    And the counter of mode "two" is reset on entry
    And at 250 ms mode "one" switches to mode "two" with a reset transition
    And at 500 ms mode "two" switches to mode "one" with a history transition
    And at 750 ms mode "one" switches to mode "two" with a reset transition
    When the program runs in fast mode with timeout 800 ms
    Then the mode reactions of "main.m" run at
      | time   | microstep | reaction  | out |
      | 0 ms   | 0         | one_timer | 1   |
      | 100 ms | 0         | one_timer | 2   |
      | 200 ms | 0         | one_timer | 3   |
      | 250 ms | 1         | two_timer | 1   |
      | 350 ms | 0         | two_timer | 2   |
      | 450 ms | 0         | two_timer | 3   |
      | 550 ms | 0         | one_timer | 4   |
      | 650 ms | 0         | one_timer | 5   |
      | 750 ms | 0         | one_timer | 6   |
      | 750 ms | 1         | two_timer | 1   |
    And no tag has reactions of two modes of the modal reactor

  @obligation:rule-success.ResetEntry
  Scenario: rule ResetEntry — a state that is not marked for reset keeps its value on reset entry
    Given a modal reactor with the modes "one (initial), two"
    And mode "two" has a timer with offset 0 ms and period 100 ms
    And at 50 ms mode "one" switches to mode "two" with a reset transition
    And at 250 ms mode "two" switches to mode "one" with a reset transition
    And at 300 ms mode "one" switches to mode "two" with a reset transition
    When the program runs in fast mode with timeout 350 ms
    Then the mode reactions of "main.m" run at
      | time   | microstep | reaction  | out |
      | 50 ms  | 1         | two_timer | 1   |
      | 150 ms | 0         | two_timer | 2   |
      | 250 ms | 0         | two_timer | 3   |
      | 300 ms | 1         | two_timer | 4   |

  @obligation:rule-failure.HistoryEntry.1 @obligation:invariant.ModeEvent.SuspendedKeepsRemainingDelay
  Scenario: rule HistoryEntry — the handbook timing example: history resumes a suspended action, reset drops it
    Given a modal reactor with the modes "One (initial), Two"
    And mode "One" has a timer with offset 100 ms and period 750 ms that schedules a mode action with delay 500 ms
    And mode "Two" has a timer with offset 100 ms and period 750 ms that schedules a mode action with delay 500 ms
    And at 1000 ms mode "One" switches to mode "Two" with a reset transition
    And at 2000 ms mode "Two" switches to mode "One" with a history transition
    And at 3000 ms mode "One" switches to mode "Two" with a reset transition
    When the program runs in fast mode with timeout 4000 ms
    Then reaction "One_timer" of the modal reactor runs at the times 100 ms, 850 ms, 2600 ms
    And reaction "One_action" of the modal reactor runs at the times 600 ms, 2350 ms
    And reaction "Two_timer" of the modal reactor runs at the times 1100 ms, 1850 ms, 3100 ms, 3850 ms
    And reaction "Two_action" of the modal reactor runs at the times 1600 ms, 3600 ms

  @obligation:rule-success.HistoryEntry
  Scenario: rule HistoryEntry — for any network, history entry resumes the old mode with its local time frozen
    Then for any network, history entry resumes the old mode shifted by the time it was inactive

  @obligation:rule-failure.HistoryEntry.2
  Scenario: rule HistoryEntry — history entry into a mode that never ran starts it fresh, without reset reactions
    Given a modal reactor with the modes "one (initial), two"
    And mode "two" has a timer with offset 5 ms and period 10 ms
    And mode "two" has startup, reset and shutdown reactions
    And at 20 ms mode "one" switches to mode "two" with a history transition
    When the program runs in fast mode with timeout 40 ms
    Then the mode reactions of "main.m" run at
      | time  | microstep | reaction      |
      | 20 ms | 1         | two_startup   |
      | 25 ms | 0         | two_timer     |
      | 35 ms | 0         | two_timer     |
      | 35 ms | 1         | two_shutdown  |

  @obligation:rule-success.StartupOnFirstActivation @obligation:rule-failure.StartupOnFirstActivation.1
  @obligation:rule-success.ModeShutdown
  Scenario: rule StartupOnFirstActivation — startup runs once per mode, reset at each reset entry, shutdown for every mode that ran
    Given a modal reactor with the modes "a (initial), b, c"
    And mode "a" has startup, reset and shutdown reactions
    And mode "b" has startup, reset and shutdown reactions
    And mode "c" has startup, reset and shutdown reactions
    And mode "a" has a timer with offset 0 ms and period 10 ms
    And mode "b" has a timer with offset 0 ms and period 10 ms
    And at 10 ms mode "a" switches to mode "b" with a reset transition
    And at 20 ms mode "b" switches to mode "a" with a history transition
    And at 30 ms mode "a" switches to mode "b" with a reset transition
    When the program runs in fast mode with timeout 40 ms
    Then the mode reactions of "main.m" run at
      | time  | microstep | reaction   |
      | 0 ms  | 0         | a_timer    |
      | 0 ms  | 0         | a_startup  |
      | 10 ms | 0         | a_timer    |
      | 10 ms | 1         | b_timer    |
      | 10 ms | 1         | b_startup  |
      | 10 ms | 1         | b_reset    |
      | 20 ms | 0         | b_timer    |
      | 30 ms | 0         | a_timer    |
      | 30 ms | 1         | b_timer    |
      | 30 ms | 1         | b_reset    |
      | 40 ms | 0         | b_timer    |
      | 40 ms | 0         | a_shutdown |
      | 40 ms | 0         | b_shutdown |

  @obligation:rule-success.ResetEntry
  Scenario: rule ResetEntry — a reset entry resets a nested modal reactor to its initial mode
    Given an inner modal reactor in mode "b" of an outer modal reactor that re-enters "b" with a reset transition
    When the program runs in fast mode with timeout 35 ms
    Then the mode reactions of "main.outer.inner" run at
      | time  | microstep | reaction |
      | 5 ms  | 1         | x_timer  |
      | 12 ms | 1         | y_timer  |
      | 30 ms | 1         | x_timer  |

  @obligation:rule-success.HistoryEntry
  Scenario: rule HistoryEntry — a history entry keeps the mode of a nested modal reactor
    Given an inner modal reactor in mode "b" of an outer modal reactor that re-enters "b" with a history transition
    When the program runs in fast mode with timeout 35 ms
    Then the mode reactions of "main.outer.inner" run at
      | time  | microstep | reaction |
      | 5 ms  | 1         | x_timer  |
      | 12 ms | 1         | y_timer  |
      | 32 ms | 0         | y_timer  |

  # Ported from LF test/C/src/modal_models/MultipleOutputFeeder_2Connections.lf.
  @obligation:rule-success.ModalSourcesShareDestination
  Scenario: rule ModalSourcesShareDestination — connections in two modes feed one output (MultipleOutputFeeder_2Connections)
    Given the LF test program "MultipleOutputFeeder_2Connections"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port      | values                                                                                                                                                                           |
      | main.seen | 0 @ 0 ms; 1 @ 250 ms; 2 @ 500 ms; 0 @ 500 ms/1; 1 @ 600 ms; 2 @ 700 ms; 3 @ 800 ms; 4 @ 900 ms; 5 @ 1000 ms; 3 @ 1250 ms; 4 @ 1500 ms; 0 @ 1500 ms/1; 1 @ 1600 ms; 2 @ 1700 ms; 3 @ 1800 ms; 4 @ 1900 ms; 5 @ 2000 ms |

  # Ported from LF test/C/src/modal_models/MultipleOutputFeeder_ReactionConnections.lf.
  @obligation:rule-success.ModalSourcesShareDestination
  Scenario: rule ModalSourcesShareDestination — a connection in one mode and a reaction in another feed one output (MultipleOutputFeeder_ReactionConnections)
    Given the LF test program "MultipleOutputFeeder_ReactionConnections"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port      | values                                                                                                                                                                                       |
      | main.seen | 0 @ 0 ms; 1 @ 250 ms; 2 @ 500 ms; 0 @ 500 ms/1; 10 @ 600 ms; 20 @ 700 ms; 30 @ 800 ms; 40 @ 900 ms; 50 @ 1000 ms; 3 @ 1250 ms; 4 @ 1500 ms; 0 @ 1500 ms/1; 10 @ 1600 ms; 20 @ 1700 ms; 30 @ 1800 ms; 40 @ 1900 ms; 50 @ 2000 ms |
    And no modal reactor runs reactions of two of its modes at one tag

  @obligation:rule-failure.ModalSourcesShareDestination.1
  Scenario: rule ModalSourcesShareDestination — a source outside all modes clashes with a source in a mode
    Given the MultipleOutputFeeder program with a second connection source of "count" "outside"
    When the program runs in fast mode with timeout 10 ms
    Then the modal program is rejected with an error containing "port main.m.count has 2 sources"

  @obligation:rule-failure.ModalSourcesShareDestination.1
  Scenario: rule ModalSourcesShareDestination — a reaction outside all modes clashes with a connection in a mode
    Given the MultipleOutputFeeder program with a second reaction source of "count" "outside"
    When the program runs in fast mode with timeout 10 ms
    Then the modal program is rejected with an error containing "port main.m.count has 2 sources"

  @obligation:rule-failure.ModalSourcesShareDestination.2
  Scenario: rule ModalSourcesShareDestination — two sources in the same mode clash
    Given the MultipleOutputFeeder program with a second connection source of "count" "same mode"
    When the program runs in fast mode with timeout 10 ms
    Then the modal program is rejected with an error containing "port main.m.count has 2 sources"

  # Ported from LF test/C/src/modal_models/ModalMultiport.lf and ModalMultiportBank.lf.
  @obligation:rule-success.ModalSourcesShareDestination @obligation:rule-success.ModeSwitchesAtEndOfTag
  Scenario Outline: rule ModalSourcesShareDestination — multiports and banks in two modes feed one multiport (<program>)
    Given the LF test program "<program>"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port                   | values                         |
      | main.src.got           | <all> @ 0 ms; <all> @ 1 ms     |
      | <dst1>.rsp[0]          | 0 @ 0 ms                       |
      | <dst1>.rsp[1]          | 1 @ 0 ms                       |
      | <dst2>.rsp[0]          | 0 @ 1 ms                       |
      | <dst2>.rsp[1]          | 1 @ 1 ms                       |
    And no modal reactor runs reactions of two of its modes at one tag

    Examples:
      | program            | all        | dst1                   | dst2                   |
      | ModalMultiport     | 0, 1       | main.sel.dst1          | main.sel.dst2          |
      | ModalMultiportBank | 0, 1, 2, 3 | main.sel.dst1[0]       | main.sel.dst2[0]       |

  # Ported from LF test/C/src/modal_models/ModalStartupShutdown.lf.
  @obligation:rule-success.ResetEntry @obligation:rule-failure.StartupOnFirstActivation.1
  Scenario: rule ResetEntry, StartupOnFirstActivation — a mode that re-enters itself with reset reruns its reset reactions, not its startup (ModalStartupShutdown)
    Given the LF test program "ModalStartupShutdown"
    When the program runs with the options of its LF target
    Then the mode reactions of "main.m" run at
      | time    | microstep | reaction  |
      | 0 ms    | 0         | startup1  |
      | 500 ms  | 1         | startup2  |
      | 1500 ms | 1         | startup4  |
      | 1500 ms | 1         | reset4    |
      | 2000 ms | 1         | reset4    |
      | 2500 ms | 1         | reset4    |
      | 3000 ms | 0         | shutdown2 |
      | 3000 ms | 0         | shutdown3 |
      | 3000 ms | 0         | shutdown4 |

  @obligation:rule-success.ResetEntry
  Scenario: rule ResetEntry — a reset self-transition restarts the timers and resets the state of the mode
    Given a modal reactor with the modes "a (initial)"
    And mode "a" has a timer with offset 30 ms and period 100 ms
    And the counter of mode "a" is reset on entry
    And mode "a" has startup, reset and shutdown reactions
    And at 250 ms mode "a" switches to mode "a" with a reset transition
    When the program runs in fast mode with timeout 380 ms
    Then the mode reactions of "main.m" run at
      | time   | microstep | reaction   | out |
      | 0 ms   | 0         | a_startup  |     |
      | 30 ms  | 0         | a_timer    | 1   |
      | 130 ms | 0         | a_timer    | 2   |
      | 230 ms | 0         | a_timer    | 3   |
      | 250 ms | 1         | a_reset    |     |
      | 280 ms | 0         | a_timer    | 1   |
      | 380 ms | 0         | a_timer    | 2   |
      | 380 ms | 0         | a_shutdown |     |

  # Ported from LF test/C/src/modal_models/ModalAfter.lf.
  @obligation:rule-success.HistoryEntry @obligation:invariant.ModeEvent.SuspendedKeepsRemainingDelay
  Scenario: rule HistoryEntry — a delayed connection inside a mode follows mode-local time (ModalAfter)
    Given the LF test program "ModalAfter"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port                      | values                                                   |
      | main.m.producer1.product  | 1 @ 0 ms; 1 @ 750 ms; 1 @ 2500 ms                        |
      | main.m.consumer1.report   | 1 @ 500 ms; 1 @ 2250 ms; 1 @ 3000 ms                     |
      | main.m.producer2.product  | 1 @ 1000 ms/1; 1 @ 1750 ms; 1 @ 3000 ms/1; 1 @ 3750 ms   |
      | main.m.consumer2.report   | 1 @ 1500 ms; 1 @ 3500 ms                                 |

  # Ported from LF test/C/src/modal_models/ModalCycleBreaker.lf.
  @obligation:invariant.NoOrderAcrossModes
  Scenario: invariant NoOrderAcrossModes — reactions of different modes have no order, so a loop through them is no causality loop (ModalCycleBreaker)
    Given the LF test program "ModalCycleBreaker"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port      | values                                                                                         |
      | main.seen | 0 @ 0 ms; 1 @ 100 ms; 2 @ 200 ms; 3 @ 300 ms; 4 @ 400 ms; 6 @ 600 ms; 7 @ 700 ms; 8 @ 800 ms; 9 @ 900 ms |

  # Ported from LF test/C/src/modal_models/BanksModalStateReset.lf (ModalStateReset.lf, ModalStateResetAuto.lf).
  @obligation:rule-success.ResetEntry @obligation:rule-success.HistoryEntry
  Scenario: rule ResetEntry — banks of modal reactors reset their state by reaction(reset) or reset state (BanksModalStateReset)
    Given the LF test program "BanksModalStateReset"
    When the program runs with the options of its LF target
    Then the ports carry these values at these tags:
      | port                     | values                                                                                                                       |
      | main.reset{1,2}[0..1].count0 | 0 @ 1000 ms; 1 @ 2000 ms; 2 @ 3000 ms; 3 @ 4000 ms                                                                      |
      | main.reset{1,2}[0..1].count1 | 0 @ 0 ms; 1 @ 250 ms; 2 @ 500 ms; 3 @ 750 ms; 4 @ 1000 ms; 5 @ 2250 ms; 6 @ 2500 ms; 7 @ 2750 ms; 8 @ 3000 ms            |
      | main.reset{1,2}[0..1].count2 | -2 @ 1000 ms/1; -1 @ 1250 ms; 0 @ 1500 ms; 1 @ 1750 ms; 2 @ 2000 ms; -2 @ 3000 ms/1; -1 @ 3250 ms; 0 @ 3500 ms; 1 @ 3750 ms; 2 @ 4000 ms |
    And no modal reactor runs reactions of two of its modes at one tag

  # Ported from LF test/C/src/concurrent/ModesWithWatchdog.lf.
  @obligation:invariant.OnlyActiveModesReact
  Scenario: invariant OnlyActiveModesReact — a watchdog outside the modes triggers its reaction only while that mode is active (ModesWithWatchdog)
    Given the LF test program "ModesWithWatchdog"
    When the program runs with the options of its LF target
    # The expiry is at the logical tag start + timeout (feature 014), together with the timer.
    Then the mode reactions of "main.m" run at
      | time    | microstep | reaction        |
      | 0 ms    | 0         | primary_in1     |
      | 100 ms  | 0         | primary_in1     |
      | 100 ms  | 0         | primary_watcher |
      | 200 ms  | 0         | backup_in2      |
      | 300 ms  | 0         | backup_in2      |
      | 400 ms  | 0         | backup_in2      |
      | 500 ms  | 0         | backup_in2      |
      | 600 ms  | 0         | backup_in2      |
      | 700 ms  | 0         | backup_in2      |
      | 800 ms  | 0         | backup_in2      |
      | 900 ms  | 0         | backup_in2      |
      | 1000 ms | 0         | backup_in2      |
    And the ports carry these values at these tags:
      | port            | values     |
      | main.m.expired  | 1 @ 100 ms |
    And the run ends at the tag (1000 ms, 0)

  @obligation:invariant.OneActiveMode
  Scenario: invariant OneActiveMode — for any network in two modes, no modal reactor runs two modes at one tag
    Then for any network in two modes with random switches, no modal reactor runs two modes at one tag
