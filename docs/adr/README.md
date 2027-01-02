# Architecture Decision Records

An ADR records **one** decision and why we made it. The feature documents
(`features/NNN-name/NNN-name.md`) say how things work now. ADRs say why they are so.

| ADR | Decided | Status |
|---|---|---|
| [0001 Use Mill as the build tool](0001-use-mill.md) | 2026-12-02 | accepted |
| [0002 One engine, two library families](0002-one-engine-two-library-families.md) | 2026-12-02 | accepted |
| [0003 Supervise faults as logical events](0003-supervise-faults-as-logical-events.md) | 2026-12-06 | accepted |
| [0004 Define reactors as immutable values](0004-define-reactors-as-immutable-values.md) | 2026-12-22 | accepted |
| [0005 Check reactions with capture checking on a pinned nightly](0005-check-reactions-with-capture-checking.md) | 2026-12-29 | accepted |
| [0006 Run reactions with separate footprints in parallel](0006-run-separate-footprints-in-parallel.md) | 2026-12-29 | accepted |
| [0007 Let the resource own running work, and expose only its end](0007-let-the-resource-own-running-work.md) | 2027-01-02 | accepted |

## When to write one

Write an ADR when at least one of these is true:

- the decision has a measurable effect on the architecture or on a quality of the whole system;
- it is costly to reverse;
- it is a large deviation from Lingua Franca that changes the model.

Do not write one for a detail of one feature. Example: "a microstep is a `Long`" belongs in
"Deviations from upstream" of the feature document.

## Rules

1. One decision per file, `NNNN-imperative-title.md`, about one page. Start from
   [template.md](template.md). Numbers go up and are not used again.
2. Status is `proposed`, `accepted` or `superseded by [NNNN](...)`.
3. Do not change the content of an accepted ADR. Write a new one that supersedes it. In the old
   one, change only the status. Fixes of links and typos are allowed.
4. The ADR owns the reason. Feature documents and wiki articles link to it. A feature document
   keeps a short argument in "Deviations from upstream".
5. State recorded facts only. If the reason is not known, write that.
6. Add the ADR to the table above.

Background: [Architecture Decision Records](../../wiki/project/architecture-decision-records.md)
in the wiki.
