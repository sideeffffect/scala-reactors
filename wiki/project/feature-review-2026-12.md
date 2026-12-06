# Feature Review 2026-12: Specs and Scenarios vs Literature

> Sources: Independent review by six read-only agents, 2026-12-06 (specs/, docs/features/, features/, step definitions, engine); LF checkout f98cfbe (2026-11-25): test/*/src, LFValidator.java, GeneratorUtils.java; reactor-c core/tag.c (GitHub main, 2026-12-06)
> Raw: [reactor-c schedule trigger](../../raw/lingua-franca/reactor-c-schedule-trigger.md); [RTI grants](../../raw/distributed/2026-12-06-reactor-c-rti-common-c-grants.md); [LF validator checks](../../raw/lingua-franca/2026-12-06-lfvalidator-java-checks.md); [lfc keepalive accommodation](../../raw/lingua-franca/2026-12-06-lfc-keepalive-accommodation.md)

## Overview

A review of all 28 features ([Allium Features](allium-features.md)) against the reactor papers,
the LF handbook, the LF test suite and reactor-c. Most semantics match. The open findings below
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
- 009: no `DeadlineZero.lf` scenario; no same-level slow reaction; `lf_update_deadline` missing and undocumented. **Fixed 2026-12-06**: deadline 0 is always violated (the engine missed it), `checkDeadline`, `updateDeadline`, virtual-time bodies; DeadlinePriority tests named as not ported. **Implemented 2026-12-06**: deadline priority, the four priority tests ported.
- 010: no self-transition with reset, `ModalAfter`, `ModalCycleBreaker`, modes × banks, modes × watchdog.
- 011: hierarchy, `after` on banks, `DualBanks`, `bank_index` in initializers, nested banks, channel iteration order (`Sparse.lf`).
- 015: no `~>` between enclaves; no test that a blocking enclave does not delay an independent one (`EnclaveBlockingReaction.lf`); CPU threshold of the no-spin test is too loose.
- 016: `absent_after` default is 0 upstream, the spec says null = forever; PTAG sent outside zero-delay cycles; physical federated links (`linkPhysical`) have no spec, doc or scenario; no federate-crash rule.
- 022: many upstream checks absent (main reactor ports, multiple drivers, width mismatch, reserved names, instantiation cycles); many code checks without spec or scenario (breaks 1:1:1).
- 028 doc is stale (still says `CrossFederationSuite` to port).

## Cross-cutting

- **Coverage gate counts tags, not exercise.** 171 of 571 obligations appear only in scenarios with 3+ tags; some scenarios carry 7–8. Failure obligations ride on success scenarios. Fix: a tag-count lint. **Done 2026-12-06** for 001–015 and 020–032: `ObligationTagLint` (at most 3 tags, failure tags only on the named rule's scenario, every scenario tagged; see [Allium Features](allium-features.md)); 016–019 on the allow-list until their branch merges.
- **Unreachable failure obligations** in 019: `requires` repeats the trigger.
- **Determinism tests are medium strength.** The engine commits each level sorted by reaction id, so worker-count tests cannot fail on data races; both families share one `Engine`. Fix: a test-only bad scheduler that must make the properties fail (mutation testing of the oracle), random body delays, random transport latency.
- **Concepts with no feature:** a determinism observer (trace equivalence) feature; inheritance semantics; import resolution failures; parameters and overrides; `lf_async`/`lf_await`; verification (Uclid, Lean swap lemma); tracing and scheduler target properties. Unrecorded in `specs/plan/out-of-scope.json`.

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

- [Allium Features](allium-features.md)
- [Action Collision Semantics](../reactors/action-collision-semantics.md)
- [Federation Implementation](federation-implementation.md)
- [LF Tools](lf-tools.md)
- [Research Plan](research-plan.md)
