Feature: The example and conformance programs
  The LF programs in modules/examples-common/lf/ show the features of the runtime. The
  conformance programs in lf/conformance/ are LF tests of the C target, ported to target Scala;
  each checks its own results. Each library family generates all of them at build time and runs
  them on its own runtime.
  Spec: specs/027-examples.allium. Document: docs/features/027-examples.md.

  @obligation:rule-success.ExampleRuns
  Scenario: rule ExampleRuns — HelloWorld greets once per second up to the timeout
    When the example "HelloWorld" runs
    Then the example port "main.g.greeting" carries the values:
      | Hello World #1 at 0   |
      | Hello World #2 at 1 s |
      | Hello World #3 at 2 s |
      | Hello World #4 at 3 s |

  @obligation:rule-success.ExampleRuns
  Scenario: rule ExampleRuns — Pipeline: Count every 100 ms, after 10 ms, scaled by 3
    When the example "Pipeline" runs
    Then the example port "main.p.log" carries 10 values
    And the first value of the example port "main.p.log" is "(10000000, 0) 3"

  @obligation:rule-success.ExampleRuns
  Scenario: rule ExampleRuns — Modes: reset enters mode Two afresh, history resumes mode One
    When the example "Modes" runs
    Then the example port "main.m.out" carries, at tags in ms and microsteps:
      | 0   | 0 | one |
      | 100 | 0 | one |
      | 200 | 0 | one |
      | 250 | 1 | two |
      | 350 | 0 | two |
      | 450 | 0 | two |
      | 550 | 0 | one |
      | 650 | 0 | one |
      | 750 | 0 | one |
      | 750 | 1 | two |

  @obligation:rule-success.ExampleRuns
  Scenario: rule ExampleRuns — BankMesh: an interleaved mesh of a bank, a broadcast and a pure reaction
    When the example "BankMesh" runs
    Then the example port "main.nodes[0].got" carries the values:
      | 0,10,20 |
    And the example port "main.nodes[2].got" carries the values:
      | 2,12,22 |
    And the example port "main.sum.total" carries the values:
      | 21 |

  @obligation:rule-success.ExampleRuns
  Scenario: rule ExampleRuns — Spacing: min_spacing defers events; shutdown at starvation
    When the example "Spacing" runs
    Then the example port "main.s.out" carries, at tags in ms and microsteps:
      | 100 | 0 | 1 |
      | 110 | 0 | 2 |
      | 120 | 0 | 3 |
    And the example port "main.s.late" carries the values:
      | done at 120 ms |

  @obligation:rule-success.ExampleRuns
  Scenario: rule ExampleRuns — Sieve: a filter per prime, created at run time
    When the example "Sieve" runs
    Then the example port "main.found.out" carries 26 values
    And the first 10 values of the example port "main.found.out" are "2, 3, 5, 7, 11, 13, 17, 19, 23, 29"
    And the example reaction "main.f97.reaction_1" ran

  @obligation:rule-success.ExampleRuns
  Scenario: rule ExampleRuns — ActorCreation: one actor per tick, each answers once, then the sink stops
    When the example "ActorCreation" runs
    Then the example port "main.sink.total" carries the values:
      | 45 |
    And for each i from 0 to 9, the example port "main.a<i>.out" carries only i

  @obligation:rule-success.ExampleRuns
  Scenario: rule ExampleRuns — PrimaryBackup: restart after a crash, switch to the backup after a hang
    When the example "PrimaryBackup" runs
    Then the example port "main.act.applied" carries, at times in ms:
      | 0   | 2  |
      | 10  | 4  |
      | 20  | 6  |
      | 30  | 8  |
      | 50  | 12 |
      | 60  | 14 |
      | 70  | 16 |
      | 80  | 18 |
      | 90  | 20 |
      | 100 | 22 |
      | 110 | 24 |
      | 140 | 15 |
      | 150 | 16 |
      | 160 | 17 |
      | 170 | 18 |
      | 180 | 19 |
      | 190 | 20 |
      | 200 | 21 |
    And the example port "main.log.line" carries, at tags in ms and microsteps:
      | 40  | 1 | Crashed(main.p,main.p.reaction_1,java.lang.IllegalArgumentException: bad reading -1) |
      | 135 | 1 | WatchdogExpired(main.p,main.p.alive)                                                 |

  @obligation:rule-failure.ExampleRuns.1
  Scenario: rule ExampleRuns — Count has no main reactor: it is a library that Pipeline imports
    Then the example file "Count.lf" has no main reactor and no generated program
    And the example file "Pipeline.lf" imports "Count.lf"

  @obligation:rule-failure.ExampleRuns.2 @obligation:rule-success.FederatedExampleRuns @obligation:invariant.FederatedExamplesHaveMain
  Scenario: rule FederatedExampleRuns, ExampleRuns — FederatedPipeline: federates at hosts, @maxwait, @absent_after, after
    Then the generated program of the example "FederatedPipeline" is a federation with the federates:
      | src   | 127.0.0.1:15201 |         |
      | scale | 127.0.0.1:15202 | 10 ms   |
      | sink  | 127.0.0.1:15203 |         |
    And the RTI of the example "FederatedPipeline" is at "127.0.0.1:15200"
    And the links of the example "FederatedPipeline" have absent_after 0 ms, 2 ms
    When the example "FederatedPipeline" runs
    Then the example port "main.sink.seen" carries, at times in ms:
      | 5  | 3  |
      | 15 | 6  |
      | 25 | 9  |
      | 35 | 12 |
      | 45 | 15 |
      | 55 | 18 |
      | 65 | 21 |
      | 75 | 24 |
      | 85 | 27 |
      | 95 | 30 |
    And the example port "main.sink.late" carries no value

  @obligation:rule-success.FederatedExampleRuns
  Scenario: rule FederatedExampleRuns — ResilientFederation: a crashed job restarts the bank; a hang switches to the backup
    When the example "ResilientFederation" runs
    Then the example run has no unhandled fault
    And the example port "main.pool.log" carries, at tags in ms and microsteps:
      | 5 | 1 | Crashed(main.pool.bank.r1,main.pool.bank.r1.reaction_1,java.lang.IllegalArgumentException: bad request 13) |
    And the example port "main.pool.out" carries, at times in ms:
      | 5  | 6  |
      | 15 | 4  |
      | 20 | 2  |
      | 25 | 0  |
      | 30 | 8  |
      | 35 | 10 |
      | 40 | 12 |
    And the example port "main.ctl.log" carries, at tags in ms and microsteps:
      | 55 | 1 | WatchdogExpired(main.ctl.p,main.ctl.p.alive) |
    And the example port "main.ctl.applied" carries, at times in ms:
      | 0  | 0  |
      | 10 | 12 |
      | 20 | 4  |
      | 30 | 16 |
      | 60 | 12 |
      | 70 | 12 |
      | 80 | 12 |
      | 90 | 12 |

  @obligation:rule-failure.FederatedExampleRuns.1
  Scenario: rule FederatedExampleRuns — an example with a main reactor is not a federation
    Then the generated program of the example "HelloWorld" is not a federation

  @obligation:rule-success.DslTwinAgrees
  Scenario: rule DslTwinAgrees — the Scala DSL twin of ResilientFederation, with the library DynamicBank, gives the same trace
    Then the Scala DSL twin of ResilientFederation has the federates "src, pool, ctl"
    And the Scala DSL twin of ResilientFederation gives the trace of the generated program

  @obligation:rule-success.ExampleFormatRoundTrip
  Scenario: rule ExampleFormatRoundTrip — every example, formatted and parsed again, is the same program
    Then each example, formatted and parsed again by the family's parser, gives the same classes and target

  @obligation:rule-success.ExampleExportRoundTrip
  Scenario: rule ExampleExportRoundTrip — every generated example, exported to LF, gives the whole model of the source
    Then each generated example, exported to LF and parsed by the family's parser, gives the whole model of its source

  @obligation:rule-failure.ExampleExportRoundTrip.1
  Scenario: rule ExampleExportRoundTrip — a library file without a main reactor has no program to export
    Then the example file "Count.lf" has no main reactor and no generated program

  @obligation:rule-success.ConformanceProgramPasses
  Scenario: rule ConformanceProgramPasses — every conformance program runs in fast mode without error
    Then every conformance program runs in fast mode on this family without error

  @obligation:rule-failure.ConformanceProgramPasses.1
  Scenario: rule ConformanceProgramPasses — the library files in conformance/lib are not programs
    Then no file in "conformance/lib" has a main reactor

  @obligation:invariant.CorporaComplete @obligation:config-default.min_lf_files @obligation:config-default.min_conformance_programs
  Scenario: invariant CorporaComplete — no LF file is lost
    Then there are at least 90 example LF files and at least 80 conformance programs

  @obligation:invariant.EveryLfFileValidates
  Scenario: invariant EveryLfFileValidates — all LF files validate, with no warning
    Then every example LF file validates without error or warning
