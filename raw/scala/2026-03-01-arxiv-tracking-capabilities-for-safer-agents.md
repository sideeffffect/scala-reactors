# Tracking Capabilities for Safer Agents (Odersky, Zhao, Xu, Bračevac, Pham), arXiv:2603.00991

> Source: https://arxiv.org/abs/2603.00991
> Collected: 2026-12-07
> Published: 2026-03-01 (v1); v2 2026-05-07; ACM CAIS 2026 (https://dl.acm.org/doi/10.1145/3786335.3813127), Best Paper Award per TACIT README

## Title

Title:Tracking Capabilities for Safer Agents

## Authors

Authors:Martin Odersky, Yaoyu Zhao, Yichen Xu, Oliver Bračevac, Cao Nguyen Pham

## Abstract

Abstract:AI agents that interact with the real world through tool calls pose fundamental safety challenges: agents might leak private information, cause unintended side effects, or be manipulated through prompt injection. To address these challenges, we propose to put the agent in a programming-language-based "safety harness": instead of calling tools directly, agents express their intentions as code in a capability-safe language: Scala 3 with capture checking. Capabilities are program variables that regulate access to effects and resources of interest. Scala's type system tracks capabilities statically, providing fine-grained control over what an agent can do. In particular, it enables local purity, the ability to enforce that sub-computations are side-effect-free, preventing information leakage when agents process classified data. We demonstrate that extensible agent safety harnesses can be built by leveraging a strong type system with tracked capabilities. Our experiments show that agents can generate capability-safe code with no significant loss in task performance, while the type system reliably prevents unsafe behaviors such as information leakage and malicious side effects.

## History

Submission history From: Yichen Xu [view email] [v1] Sun, 1 Mar 2026 08:39:37 UTC (4,774 KB) [v2] Thu, 7 May 2026 14:09:04 UTC (4,781 KB)

