# Feature Review 2026-12: Specs and Scenarios vs Literature

> Sources: Independent review by six read-only agents, 2026-12-06 (specs/, docs/features/, features/, step definitions, engine); LF checkout f98cfbe (2026-11-25): test/*/src, LFValidator.java, GeneratorUtils.java; reactor-c core/tag.c (GitHub main, 2026-12-06)
> Raw: [reactor-c schedule trigger](../../raw/lingua-franca/reactor-c-schedule-trigger.md); [RTI grants](../../raw/distributed/2026-12-06-reactor-c-rti-common-c-grants.md); [LF validator checks](../../raw/lingua-franca/2026-12-06-lfvalidator-java-checks.md); [lfc keepalive accommodation](../../raw/lingua-franca/2026-12-06-lfc-keepalive-accommodation.md)

## Overview

A review of all 28 features ([Allium Features](allium-features.md)) against the reactor papers,
the LF handbook, the LF test suite and reactor-c. Most semantics match. **All findings below are
resolved (fixed or rebutted with a source) as of 2026-12-06; see [Resolution status](#resolution-status-2026-12-06).** The findings below
are the HIGH and MEDIUM ones. Each is a claim from code reading; it was not run. Findings marked
"checked" were confirmed in the source by a second reader.

## HIGH: semantics or tests that are wrong

| # | Feature | Finding | Fix |
|---|---|---|---|
| 1 | 001 | Tag and duration addition wrap on overflow (`Time.scala` `Duration.+`, `Tag.delay`). reactor-c `lf_delay_tag` and `lf_time_add` saturate to FOREVER / NEVER. Generators avoid overflow, so no test can fail. Checked. | Saturate; add NEVER to the spec; overflow scenarios |
| 2 | 003 | Physical-connection scenarios assert only `tag > (0,0)`; a logical-time runtime also passes. | Assert `arrival.time >= physical_send + d` |
| 3 | 006, 007 | `DeferMovesEvent` / `ReplaceDefersWhenGone` drop the thesis clamp `max((L.t+ms,0), L+(0,1))`; the engine has it. The property model in `LogicalActionSteps` has the same gap (rare flaky failure). Checked. | Clamp after the policy rules, in spec and model. **Fixed 2026-12-06**: rules TagAfterCurrent/TagMovedAfterCurrent, model + edge cases |
| 4 | 010 | `Assembly` counts sources of a port across mutually exclusive modes. LF allows one connection per mode (`MultipleOutputFeeder_2Connections.lf`). Checked. | Skip edges and writers of other modes of one reactor |
| 5 | 013 | `TardyMessageIsFault` scenario accepts tardy, on time or dropped. | Force lateness with the virtual clock |
| 6 | 016, 017 | Specs compare `.time` where upstream (and `Rti.scala`) compare whole tags (TAG/PTAG, LTC, tardy delivery). `TardyMessageDeliveredLate` misses the `+1 microstep`. | Use tag order |
| 7 | 017, 018, 019 | Decentralized stop-consensus checks pass when the stop is ignored (all federates end at the timeout). | Require the exact twin stop tag; port `DistributedStopZero` |
| 8 | 022 | Validator differs from `LFValidator.java` without a deviation: missing target only warns; duplicate names in modes are allowed; watchdogs, parameters, methods skip the name check. | Match upstream or document |
| 9 | 023, 024 | Generator drops `after` on physical links, serializers, `STP` values; `ExportRoundTrips` checks only `generate(...).isRight`, not validation. | Error or document; also run `Validator` |

## MEDIUM: missing coverage or undocumented deviations

- 004: `~>` breaks loops (`Assembly.isDelayed`) but the spec says only `after` and actions. No hierarchical networks in `RandomNetworks.genNet`.
- 002/003: no scenario for one reaction with two present triggers (`DoubleTrigger.lf`); `after` tested for one message only (`AfterOverlapped.lf`); no pass-through connections across hierarchy levels.
- 007/008 keepalive: the doc says reactor-c stops on an empty queue. But lfc turns `keepalive` on with a warning when a program has a physical action (`GeneratorUtils.accommodatePhysicalActionsIfPresent`, C/Python/TS; not Cpp/Rust). This resolves the open question in [log 2026-12-06](../log.md). Physical actions scheduled from a reaction read physical time after the reaction (deviation, undocumented). **Fixed 2026-12-06**: the generator follows lfc (023), the DSL stays explicit; a reaction's physical schedule reads physical time at the call.
- 009: no `DeadlineZero.lf` scenario; no same-level slow reaction; `lf_update_deadline` missing and undocumented. **Fixed 2026-12-06**: deadline 0 is always violated (the engine missed it), `checkDeadline` (now `View.deadlineMissed`), `updateDeadline` (now `Effects.updateDeadline`), virtual-time bodies; DeadlinePriority tests named as not ported. **Implemented 2026-12-06**: deadline priority, the four priority tests ported.
- 010: no self-transition with reset, `ModalAfter`, `ModalCycleBreaker`, modes × banks, modes × watchdog.
- 011: hierarchy, `after` on banks, `DualBanks`, `bank_index` in initializers, nested banks, channel iteration order (`Sparse.lf`).
- 015: no `~>` between enclaves; no test that a blocking enclave does not delay an independent one (`EnclaveBlockingReaction.lf`); CPU threshold of the no-spin test is too loose.
- 016: `absent_after` default is 0 upstream, the spec says null = forever; PTAG sent outside zero-delay cycles; physical federated links (`linkPhysical`) have no spec, doc or scenario; no federate-crash rule.
- 022: many upstream checks absent (main reactor ports, multiple drivers, width mismatch, reserved names, instantiation cycles); many code checks without spec or scenario (breaks 1:1:1).
- 028 doc is stale (still says `CrossFederationSuite` to port).

## Cross-cutting

- **Coverage gate counts tags, not exercise.** 171 of 571 obligations appear only in scenarios with 3+ tags; some scenarios carry 7–8. Failure obligations ride on success scenarios. Fix: a tag-count lint. **Done 2026-12-06** for 001–015 and 020–032: `ObligationTagLint` (at most 3 tags, failure tags only on the named rule's scenario, every scenario tagged; see [Allium Features](allium-features.md)); 016–019 followed with the federation parity merge; `ObligationTagLint.allowList` is empty.
- **Unreachable failure obligations** in 019: `requires` repeats the trigger.
- **016–019 tags checked 2026-12-06.** At most 3 obligations per scenario; each `rule-failure.N` sits on a scenario whose run makes the N-th `requires` false (019 `RestForOneFollowsStartOrder.1` moved to the one-for-all scenario). The other `rule-failure` tags in 016–019 were already on exercising scenarios.
- **Real-time margins under machine load.** 014 `ExpiryAtLogicalExpiration` (a 50 ms margin: restart at 200 ms vs expiry at 250 ms) and "in real time the expiry is at the tag of fast mode" fail under heavy CPU load on main too: with 16 busy loops on 16 CPUs, base 0417b92 failed 3 of 28 runs of `features/014-watchdogs`, the federation branch 4 of 28; without the extra load, base 0 of 20 and the branch 1 of 34 (the machine had other builds running). A lone scenario on a cold JVM fails nearly always (first restart late: expiry at 150 ms); so does 023 "run: a physical link after 100 ms" on Typelevel (value 327–393 or none, base too). Run timing scenarios in a warm suite, and do not judge a change by one loaded run. **Resolved 2026-12-06**: latches or derived margins in 003, 007, 013, 014, 015, 023 ([Skill: Deflake Real-Time Scenarios](../skills/deflake-real-time-scenarios.md)); 016/019 by the federation parity branch (stop-bound oracle; Typelevel real-time bodies on `IO.blocking`, later own threads per enclave). 017 `StpViolation` cold-start lag: fixed 2026-12-06 (hello after the build, start delay as `DELAY_START`; [Federation Implementation](federation-implementation.md)).
- **Determinism tests are medium strength.** The engine commits each level sorted by reaction id, so worker-count tests cannot fail on data races; both families share one `Engine`. Fix: a test-only bad scheduler that must make the properties fail (mutation testing of the oracle), random body delays, random transport latency.
- **Concepts with no feature:** a determinism observer (trace equivalence) feature; inheritance semantics; import resolution failures; parameters and overrides; `lf_async`/`lf_await`; verification (Uclid, Lean swap lemma); tracing and scheduler target properties. Unrecorded in `specs/plan/out-of-scope.json` (since 2026-12-30 `features/out-of-scope.json`).

## Resolution status (2026-12-06)

| Finding | Resolution |
|---|---|
| HIGH 1 (001 overflow) | Fixed: time and tag arithmetic saturate as `lf_time_add` / `lf_delay_tag`; NEVER in the spec; overflow scenarios |
| HIGH 2 (003 `~>`) | Fixed: scenarios separate physical from logical time (busy sender) |
| HIGH 3 (006/007 clamp) | Fixed (see row) |
| HIGH 4 (010 modes) | Fixed: one writer per port per mode; edges of exclusive modes dropped as lfc |
| HIGH 5 (013 tardy) | Fixed: exactly one tardy message, forced by latches |
| HIGH 6, 7 (016–019) | Fixed: whole-tag order, tardy at +1 microstep, exact stop tags, `DistributedStop(Zero)` ported |
| HIGH 8, 9 (022–024) | Fixed (see 020–028 section) |
| MEDIUM 002–004 | Fixed: `DoubleTrigger`, `AfterOverlapped`, pass-through, `~>` in the 004 spec, nested random networks |
| MEDIUM 007–009 | Fixed: keepalive follows lfc (generator), deadline 0, `updateDeadline`, deadline priority |
| MEDIUM 010–015 | Fixed or rebutted: modal and bank scenarios added; lfc gives no keepalive for enclave links; lfc chains reactions across modes (deviation documented) |
| MEDIUM 016 | Fixed: `absent_after` default, PTAG only in zero-delay cycles, physical links, crash and `MSG_TYPE_FAILED`, lost RTI, TAG value and NET bound as reactor-c |
| Cross-cutting | Tag lint (all features); 019 rules use event triggers; determinism feature 029 with an oracle test (bad scheduler); features 030–032; the rest in "Not covered" |

Kept deviations are in each feature document's "Deviations from upstream" section. DSL federations
without `keepalive` could starve (016 deviation). **Fixed 2026-12-06**: every federate keeps alive
as lfc (016 rule `FederateKeepsAlive`, [Federation Implementation](federation-implementation.md)).

## Resolution of the 020–028 findings (2026-12-06)

All verified as real, all fixed (branch `fix/lf-validator-generator-review-findings`):

- Row 8 and the 022 bullet: the validator follows `LFValidator.java` with its messages (missing
  target is an error, names in modes, watchdog/parameter/method names, main ports, parameter
  defaults, reserved names, imports, instantiation cycles, kinds, widths, one writer per port
  per mode, unreset mode state as an error, serializers); every check has a rule and a scenario.
- Row 9: physical links keep `after`; `@absent_after` on `~>` and `proto`/`ros2` are errors;
  STP/STAA handlers are tardy handlers and their value is the `absent_after` fallback
  (`findMaxSTAA`); generated programs run in 023 scenarios. `ExportRoundTrips` validates and reads
  every export back to its model; `ExampleExportRoundTrip` compares the whole model.
- 020: parsers need `reactors+` and the terminal `widthof(`; `SameResultAsReference` checks each
  family against the other family's column; `@lf-corpus` skips visibly.
- 025: Mermaid undelayed labels, `ReactionLevelIsLabelled`, random-network properties.
- 028: the doc describes `@cross`; a missing reference fails (`MissingReferenceFails`).

## Verified correct

Tag order, `after 0` = next microstep, declaration order, levels as longest path, min_spacing
policies (matches `DelayedActionDuplicate.lf`), `request_stop` at current + 1 microstep, deadline
strictness and bodyless deadlines, mode reset/history arithmetic, watchdog expiry, mutation timing
(thesis Algorithms 4–6), maxwait default forever (PR 583), parser coverage of the full
`LinguaFranca.xtext`, formatter round trip.

## See Also

- [Reactor Theory: Gaps, Inconsistencies and Contradictions](../determinism/reactor-theory-gaps.md)
- [Allium Features](allium-features.md)
- [Action Collision Semantics](../reactors/action-collision-semantics.md)
- [Federation Implementation](federation-implementation.md)
- [LF Tools](lf-tools.md)
- [Research Plan](research-plan.md)
