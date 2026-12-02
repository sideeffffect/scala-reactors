# Reactor and Lingua Franca Papers (Annotated Bibliography)

> Sources: lf-lang.org "Publications and Presentations" page, collected 2026-12-02; the papers listed as read below
> Raw: [LF publications page](../../raw/papers/lf-lang-org-research-publications.md); [CyPhy 2019](../../raw/papers/2019-10-17-lohstroh-reactors-deterministic-model-cyphy.md); [FDL 2019](../../raw/papers/2019-09-02-lohstroh-lee-deterministic-actors-fdl.md); [DAC 2019](../../raw/papers/2019-06-02-lohstroh-actors-revisited-time-critical-dac.md); [FDL 2020](../../raw/papers/2020-09-15-lohstroh-language-deterministic-coordination-multiple-timelines-fdl.md); [PhD thesis](../../raw/papers/2020-12-21-lohstroh-phd-thesis-reactors.md); [TECS 2021](../../raw/papers/2021-05-01-lohstroh-toward-lingua-franca-deterministic-concurrent-systems-tecs.md); [Determinism](../../raw/papers/2021-05-01-lee-determinism-tecs.md); [Problem with Threads](../../raw/papers/2006-01-10-lee-problem-with-threads.md); [Lee & Zheng 2005](../../raw/papers/2005-03-09-lee-zheng-operational-semantics-hybrid-systems.md); [Generalizing LET](../../raw/papers/lee-lohstroh-generalizing-logical-execution-time.md); [Logical Time for Reactive Software](../../raw/papers/2023-05-09-lohstroh-lee-edwards-broman-logical-time-reactive-software.md); [LF Verifier](../../raw/papers/2023-09-09-lin-towards-building-verifiable-cps-lingua-franca.md); [Rossel VSTTE](../../raw/papers/2023-10-01-rossel-provable-determinism-software-cps-vstte.md); [TECS 2024](../../raw/papers/2024-08-01-lohstroh-deterministic-coordination-multiple-timelines-tecs.md); [Logical Time in Actor Systems](../../raw/papers/lee-logical-time-in-actor-systems.md)

## Overview

This is the reading list for the reactor model and Lingua Franca (LF). The authoritative list is
<https://www.lf-lang.org/research/> (snapshot in raw). Entries marked **[read]** have full text in
`raw/papers/` and are distilled in wiki articles. Other entries are not read: their one-line
summary comes from the title (and the abstract shown on the LF page, where there is one). Suggested reading order for this project: CyPhy 2019 →
TECS 2021 → thesis Ch. 1-3 → TECS 2024 → Rossel 2023 → Menard TACO 2023 → CAL papers.

## Foundations (pre-reactor)

| Year | Paper | Summary |
|------|-------|---------|
| 2005 | Lee, Zheng, "Operational Semantics of Hybrid Systems", HSCC, LNCS 3414. [PDF](https://ptolemy.berkeley.edu/publications/papers/05/OperationalSemantics/LeeZheng_HybridSystems.pdf) **[read]** | Signals `x : T × ℕ → V` (superdense time) to represent discontinuities; ideal-solver semantics; basis of tags with microsteps. → [Logical Time](logical-time.md) |
| 2006 | Lee, "The Problem with Threads", UCB/EECS-2006-1; IEEE Computer 39(5). [PDF](https://www2.eecs.berkeley.edu/Pubs/TechRpts/2006/EECS-2006-1.pdf) **[read]** | Threads destroy the theory of program equivalence; programmers "prune" nondeterminism; argues for deterministic coordination languages. → [Deterministic Concurrency](deterministic-concurrency.md) |
| 2021 | Lee, "Determinism", ACM TECS 20(5):38. [DOI](https://doi.org/10.1145/3453652), [PDF](https://par.nsf.gov/servlets/purl/10311564) **[read]** | Determinism is a property of models and observers; value and cost; determinism ≠ predictability; deterministic models are incomplete (billiard balls). → [Deterministic Concurrency](deterministic-concurrency.md) |

| 2015 | Matsikoudis, Lee, fixed-point theorem for generalized ultrametric spaces (Theorem 7.4 as cited in Lee's book draft). Not in `raw/` | Constructive (possibly transfinite) fixed-point procedure; basis of the 2026 determinism proof. → [Fixed-Point Semantics](fixed-point-semantics.md) |
| 2026 | Lee, "Deterministic Concurrency", book draft v0.09 and ICFP 2026 talk. [book excerpts](../../raw/determinism/2026-10-02-lee-deterministic-concurrency-book-excerpts.md), [talk](../../raw/talks/2026-09-22-lee-deterministic-concurrency-icfp26.md) **[read]** | Determinism as a property of models; fixed-point semantics of reactors without a non-Zeno assumption. → [Determinism as a Property of Models](determinism-as-model-property.md), [Fixed-Point Semantics](fixed-point-semantics.md) |

## Reactor model and Lingua Franca (core)

| Year | Paper | Summary |
|------|-------|---------|
| 2019 | Lohstroh, Schoeberl, Goens, Wasicek, Gill, Sirjani, Lee, "Invited: Actors Revisited for Time-Critical Systems", DAC. [PDF](https://ptolemy.berkeley.edu/publications/papers/19/LohstrohEtAl_Reactors_DAC_2019.pdf) **[read, skimmed]** | Short position paper: actor-oriented model with semantic time and DE coordination for time-critical systems. |
| 2019 | Lohstroh, Lee, "Deterministic Actors", FDL. [PDF](https://ptolemy.berkeley.edu/publications/papers/19/Lohstroh_Lee_DeterministicActors_FDL_2019.pdf) **[read]** | The `Relay` example; survey of KPN, dataflow, SR, DE; first presentation of reactors as deterministic actors without central control. |
| 2019 | Lohstroh, Íncer Romeo, Goens, Derler, Castrillon, Lee, Sangiovanni-Vincentelli, "Reactors: A Deterministic Model for Composable Reactive Systems", CyPhy (LNCS 11971, 2020). [PDF](https://par.nsf.gov/servlets/purl/10188807), [DOI](https://doi.org/10.1007/978-3-030-41131-2_4) **[read]** | First formal definition: reactor/reaction/mutation tuples, priorities, `set`/`schedule`/`next` algorithms, precedence graph, Ptides-based distribution. → [Reactor Formalization](reactor-formalization.md) |
| 2019 | Lohstroh, Lee, "Work-in-Progress: Real-Time Reactors in C", RTSS. [DOI](https://doi.org/10.1109/RTSS46320.2019.00067) | First C runtime for reactors. |
| 2019 | Lohstroh, Schoeberl, Jan, Wang, Lee, "WiP: Programs with Ironclad Timing Guarantees", EMSOFT. [PDF](https://ptolemy.berkeley.edu/publications/papers/19/LohstrohEtAl_IroncladTiming_EMSOFT_2019.pdf) | Reactor programs with guaranteed timing (work in progress). |
| 2020 | Lohstroh, Menard, Schulz-Rosengarten, Weber, Castrillon, Lee, "A Language for Deterministic Coordination Across Multiple Timelines", FDL. [PDF](https://cfaed.tu-dresden.de/files/Images/people/chair-cc/publications/2009_Lohstroh_FDL.pdf) **[read]** | Logical vs physical timelines; LF language overview; federated reactors. Superseded by TECS 2024. |
| 2020 | Lohstroh, PhD thesis "Reactors: A Deterministic Model of Concurrent Computation for Reactive Systems", UC Berkeley, UCB/EECS-2020-235. [PDF](https://www2.eecs.berkeley.edu/Pubs/TechRpts/2020/EECS-2020-235.pdf) **[read: Ch. 1, 2.5-2.6, 3.8, 6]** | The reference: full formalization (actions with min spacing, deadlines, mutations), dependency analysis, LF, determinism proof sketch, schedulers, Savina benchmarks, federation. → [Reactor Formalization](reactor-formalization.md), [talk summary](../reactors/deterministic-coordination-layer.md) |
| 2021 | Lohstroh, Menard, Bateni, Lee, "Toward a Lingua Franca for Deterministic Concurrent Systems", ACM TECS 20(4). [DOI](https://doi.org/10.1145/3448128) **[read]** | Journal overview of reactors + LF: logical time, timers, actions, deadlines, scheduling constraints, parallelism, semantics. → [Deterministic Concurrency](deterministic-concurrency.md) |
| 2021 | Lee, Lohstroh, "Time for All Programs, Not Just Real-Time Programs", ISoLA. [DOI](https://doi.org/10.1007/978-3-030-89159-6_15) | Argues for semantic time in all software, not only real-time code. (No open PDF found.) |
| 2023 | Lee, Lohstroh, "Generalizing Logical Execution Time", in Principles of Systems Design, LNCS 13660. [PDF](https://ptolemy.berkeley.edu/~eal/publications/LeeLohstroh_GeneralizingLET.pdf) **[read]** | LF realizes LET and generalizes it (zero logical execution time, event triggering). Year conflict: one raw copy says 2022 (volume date), the other and the [icyphy page](https://icyphy.github.io/publications/2023_LeeLohstroh/) say 2023; the wiki uses 2023. → [Logical Time](logical-time.md), [Logical Execution Time](../concurrency/logical-execution-time.md) |
| 2023 | Lohstroh, Lee, Edwards, Broman, "Logical Time for Reactive Software", CPS-IoT Week workshops. [PDF](https://www.cs.columbia.edu/~sedwards/papers/lohstroh2023logical.pdf) **[read]** | Precise definitions of physical time, tags, superdense time, consistency; survey of languages with logical time. → [Logical Time](logical-time.md) |
| 2024 | Lohstroh, Bateni, Menard, Schulz-Rosengarten, Castrillon, Lee, "Deterministic Coordination across Multiple Timelines", ACM TECS 23(5):77. [PDF](https://par.nsf.gov/servlets/purl/10554371) **[read]** | Journal version of FDL 2020: time intervals with saturation, tags, LET comparison, federated coordination, STP. → [Logical Time](logical-time.md) |
| 2024 | Menard, PhD thesis "Deterministic Reactive Programming for Cyber-physical Systems", TU Dresden. [URN](https://nbn-resolving.org/urn:nbn:de:bsz:14-qucosa2-916872) | reactor-cpp, AUTOSAR, performance; not read here. |
| 2025 | Lee, "Logical Time in Actor Systems", in Essays for Gul Agha, LNCS 16120. [PDF](https://eecs.berkeley.edu/~eal/publications/LeeTimeAghaFestschriftPreprint2025.pdf) **[read, skimmed]** | ATM/bank example: actor nondeterminism, timestamps, STA, transactions, CAL tradeoff, fault tolerance in LF. |

## Performance and runtimes (covered elsewhere)

| Year | Paper | Summary |
|------|-------|---------|
| 2020 | Menard, Goens, Lohstroh, Castrillon, "Achieving Determinism in Adaptive AUTOSAR", DATE. [DOI](https://doi.org/10.23919/DATE48585.2020.9116430) | Reactors (reactor-cpp) to make AUTOSAR AP communication deterministic. |
| 2021 | Fournier, "A Rust Backend for Lingua Franca", MSc thesis, TU Dresden. [PDF](https://cfaed.tu-dresden.de/files/Images/people/chair-cc/theses/2112_Fournier_DA.pdf) | reactor-rs. |
| 2023 | Menard et al., "High-Performance Deterministic Concurrency using Lingua Franca", ACM TACO. [DOI](https://doi.org/10.1145/3617687) | Savina benchmarks: LF vs Akka/CAF. Covered in [LF Performance](../scheduling/lf-performance.md). |
| 2023 | Jellum et al., "Beyond the Threaded Programming Model on Real-Time Operating Systems", NG-RES. [DOI](https://doi.org/10.4230/OASIcs.NG-RES.2023.3) | LF on RTOSes instead of threads. |
| 2024 | Robledo, Menard, Jellum, Lee, Castrillon, "Timing Enclaves for Performance in Lingua Franca", FDL. [DOI](https://doi.org/10.1109/FDL63219.2024.10673834) | Enclaves: decoupled local timelines inside one program. |
| 2024 | Jellum, Schoeberl, Lee, Orlandic, "Codesign of Reactor-Oriented Hardware and Software for CPS", ACM TRETS. [DOI](https://doi.org/10.1145/3672083) | Reactors on FPGA/hardware. |
| 2024 | Kwok, Lohstroh, Lee, "Efficient Parallel Reinforcement Learning Framework Using the Reactor Model", SPAA. [DOI](https://doi.org/10.1145/3626183.3659967) | Reactors as a parallel RL framework. |
| 2024 | Kwok, Li, Lohstroh, Lee, "HPRM: High-Performance Robotic Middleware", arXiv:2412.01799. [arXiv](https://arxiv.org/abs/2412.01799) | Reactor-based robotics middleware. |
| 2025 | Paladino, Jellum, Soyer, Lee, "Layered Scheduling: Toward Better Real-Time Lingua Franca", IEEE ESL 17(2). [DOI](https://doi.org/10.1109/LES.2024.3467992) | Real-time scheduling layers for LF. |
| 2025 | Lin et al., "Quasi-Static Scheduling for Deterministic Timed Concurrent Models on Multi-Core Hardware", EMSOFT/TECS. (DOI on the LF page points to a wrong paper) | Static schedules for LF on multicore. See [LF Schedulers](../scheduling/lf-schedulers.md). |
| 2026 | Khodadad, Pezzarossa, Schoeberl, "Lingua Franca on the Patmos Processor", IEEE ESL (to appear). [DOI](https://doi.org/10.1109/LES.2026.3731924) | LF on a time-predictable processor. |

## Distributed execution, consistency, CAL (covered elsewhere)

See [CAL Theorem](cal-theorem.md) and [Federated Execution](../scheduling/federated-execution.md).

| Year | Paper | Summary |
|------|-------|---------|
| 2021 | Lee, Bateni, Lin, Lohstroh, Menard, "Quantifying and Generalizing the CAP Theorem", arXiv:2109.07771. [arXiv](https://arxiv.org/abs/2109.07771) | CAL theorem: consistency, availability, latency. |
| 2023 | Lee, Bateni, Lin, Lohstroh, Menard, "Trading Off Consistency and Availability in Tiered Heterogeneous Distributed Systems", Intelligent Computing 2. [DOI](https://doi.org/10.34133/icomputing.0013) | CAL applied to tiered systems. |
| 2023 | Lee, Akella, Bateni, Lin, Lohstroh, Menard, "Consistency vs. Availability in Distributed Cyber-Physical Systems", EMSOFT/TECS. [DOI](https://doi.org/10.1145/3609119) | CAL for CPS; availability is real-time, consistency is logical. |
| 2023 | Bateni et al., "Risk and Mitigation of Nondeterminism in Distributed CPS", MEMOCODE. [DOI](https://doi.org/10.1145/3610579.3613219) | Risk and mitigation of nondeterminism in distributed CPS. |
| 2023 | Austad, Mathisen, "Bounding the End-to-End Execution Time in Distributed Real-Time Systems", CPS-IoT Week. [DOI](https://doi.org/10.1145/3576914.3587499) | Argues for deterministic networks in LF to bound end-to-end time. |
| 2024 | Donovan et al., "Strongly-Consistent Distributed Discrete-event Systems", arXiv:2405.12117. [arXiv](https://arxiv.org/abs/2405.12117) | Federated LF consistency; journal version: TOMACS 2025 "Zero-Delay Cycles in Distributed DE Systems using LF" [DOI](https://doi.org/10.1145/3767727). |
| 2024 | Jun, Lee, Lohstroh, Kim, "Efficient Coordination for Distributed Discrete-Event Systems", MEMOCODE. [DOI](https://doi.org/10.1109/MEMOCODE63347.2024.00019) | More efficient coordination of distributed DE systems. Follow-up: PADS 2025 [DOI](https://doi.org/10.1145/3726301.3728399). |
| 2025 | Jerad, Lee, "Toward Dynamism in Distributed Lingua Franca Programs", IEEE ESL 17(2). [DOI](https://doi.org/10.1109/LES.2024.3465408) | Dynamism (e.g. federates that join and leave). Follow-up: TCRS 2026 decentralized coordination [DOI](https://doi.org/10.1109/LES.2026.3729918). |
| 2025 | Li, Lee, "A Preliminary Model of Coordination-free Consistency", arXiv:2504.01141. [arXiv](https://arxiv.org/abs/2504.01141) | A model of consistency without coordination. |
| 2026 | Paladino, Li, Lee, "Maxwait: A Generalized Mechanism for Distributed Time-Sensitive Systems", arXiv:2601.21146. [arXiv](https://arxiv.org/abs/2601.21146) | A general waiting mechanism for distributed time-sensitive systems. |
| 2026 | Lee, Li, "Replacing Quorums with Time for Fault-Tolerant Distributed Systems", IEEE ESL (to appear). [DOI](https://doi.org/10.1109/LES.2026.3726683) | Use of time instead of quorums for fault tolerance. |

## Formal semantics and verification

See [Formal Verification of Reactors](formal-verification-of-reactors.md).

| Year | Paper | Summary |
|------|-------|---------|
| 2020 | Sirjani, Lee, Khamespanah, "Verification of Cyberphysical Systems", Mathematics 8(7):1068. [DOI](https://doi.org/10.3390/math8071068) | Verification of CPS with Timed Rebeca; discusses LF. |
| 2021 | Rossel, "Provable Determinism in Reactors", BSc thesis, TU Dresden. [PDF](https://cfaed.tu-dresden.de/files/Images/people/chair-cc/theses/2104_Rossel_BA.pdf) | First Lean formalization (precursor of VSTTE 2023). |
| 2023 | Hayeß, "Verifying the Rust Runtime of Lingua Franca", MSc thesis, TU Dresden. [PDF](https://cfaed.tu-dresden.de/files/Images/people/chair-cc/theses/2303_Hayess_MA.pdf) | Verification of reactor-rs. |
| 2023 | Lin, Manerkar, Lohstroh, Polgreen, Yu, Jerad, Lee, Seshia, "Towards Building Verifiable CPS using Lingua Franca", ACM TECS 22(5s). [PDF](https://par.nsf.gov/servlets/purl/10473651) **[read]** | LF Verifier: Safety MTL, UCLID5/Z3 BMC, completeness threshold; 21/22 benchmarks. |
| 2023 | Rossel, Lin, Lohstroh, Castrillon, Goens, "Provable Determinism for Software in Cyber-Physical Systems", VSTTE. [PDF](https://cfaed.tu-dresden.de/files/Images/people/chair-cc/publications/2310_Rossel_VSSTE.pdf) **[read]** | Lean small-step semantics; mechanized progress and determinism theorems. Code: [lf-lang/reactor-model](https://github.com/lf-lang/reactor-model). |
| 2025 | Lin, Lee, "Verify Engineering Models, not Scientific Models", LNCS 15560. [DOI](https://doi.org/10.1007/978-3-031-85134-6_9) | Position: verify deterministic engineering models. |
| 2025 | Sirjani et al., "Actors for Timing Analysis of Distributed Redundant Controllers", LNCS. [PDF](https://eecs.berkeley.edu/~eal/publications/SirjaniEtal_Gul_Fest_Final.pdf) | Timed Rebeca for redundant controllers. |
| 2026 | Lin, PhD thesis "Verifiable Cyber-Physical Systems", UC Berkeley, EECS-2026-211. [Page](https://www2.eecs.berkeley.edu/Pubs/TechRpts/2026/EECS-2026-211.html) | Follow-up to the LF Verifier. |

## Language features and applications (selection)

| Year | Paper | Summary |
|------|-------|---------|
| 2023 | Schulz-Rosengarten et al., "Polyglot Modal Models through Lingua Franca", CPS-IoT Week. [DOI](https://doi.org/10.1145/3576914.3587498) | Modes (state machines) in LF. |
| 2024 | Asch, Jellum, Lohstroh, Lee, "Software-Defined Watchdog Timers for CPS", IEEE ESL. [DOI](https://doi.org/10.1109/LES.2024.3467332) | Watchdogs in LF. |
| 2024 | Schulz-Rosengarten et al., "Behavior Trees with Dataflow", ICSE Companion. [DOI](https://doi.org/10.1145/3639478.3643093) | Behavior trees on reactors. |
| 2025 | Huang et al., "Software-Defined Vehicles ... Using Lingua Franca", IEEE ESL. [DOI](https://doi.org/10.1109/LES.2025.3596675) | Mixed-criticality automotive services. |
| 2026 | Barbuto, Savaglio, Lee, Fortino, "Engineering Opportunistic Digital Twins with Lingua Franca", FGCS 178. [DOI](https://doi.org/10.1016/j.future.2025.108262) | Digital twins. |

## Talks with slides or video (from the LF page)

- Lee, "Time for All Programs, Not Just Real-Time Programs", ISoLA 2021: [video](https://youtu.be/WlQ8oXG1K8c).
- Lohstroh, "Deterministic Reactive Software for Embedded, Edge, and Cloud Systems", KTH 2021: [video](https://www.youtube.com/watch?v=vMIrJgZz4G8).
- Lohstroh, "Making Mainstream Programming Languages Deterministic Again", Synchron 2020: [video](https://www.youtube.com/watch?v=6YBtnBO7wdg).
- Lee, guest lecture "Reactors and Lingua Franca", 2020: [video](https://youtu.be/Bk0ST1ckAsI).
- LF tutorial at EMSOFT 2021 (4 h): [videos](https://github.com/lf-lang/lingua-franca/wiki/Tutorial).

## Access notes

- `dl.acm.org` blocks curl and headless Chrome (Cloudflare). Headed Chrome under `xvfb-run`
  via Playwright worked. Prefer NSF PAR (`par.nsf.gov/servlets/purl/<id>`) or the authors'
  pages first; NSF PAR sometimes returns an error page, so retry.
- `people.eecs.berkeley.edu/~marten/pdf/...` returned an HTML page, not the PDF (2026-12-02).
- The CyPhy 2019 PDF from NSF PAR has a broken xref; page 15 is missing from text extraction.

## See Also

- [Logical Time](logical-time.md)
- [Deterministic Concurrency](deterministic-concurrency.md)
- [Reactor Formalization](reactor-formalization.md)
- [Formal Verification of Reactors](formal-verification-of-reactors.md)
- [Determinism as a Property of Models](determinism-as-model-property.md)
- [CAL Theorem](cal-theorem.md)
- [PTIDES and Spanner](../scheduling/ptides.md)
- [Reactor Model](../reactors/reactor-model.md)
- [LF Performance](../scheduling/lf-performance.md)
