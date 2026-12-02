# reactor-c PR #583: Change maxwait default to forever

> Source: https://github.com/lf-lang/reactor-c/pull/583
> Collected: 2026-12-02
> Published: 2026-06-06 (merged)

Author: edwardalee

This PR changes decentralized coordination so that the default `maxwait` is `forever`, not zero. This is not a backward-compatible change, but it means that switching from centralized to decentralized coordination is much more likely to yield the same behavior by default. I.e., it makes the default more deterministic.

When reviewing, note particularly the tests that had to change because of the new default for `maxwait`. In particular, the following change is sometimes needed for federated applications that use the decentralized coordinator:

* If no `maxwait` was previously given on instantiations (and no legacy `STP_offset` or `STA` parameter was given in the class definition), then the default of zero was previously used. Now the default is `forever`. If your application needs a `maxwait` of zero, then add the attribute `@maxwait(0)` just prior to the instantiation of the federate.

The default value for `absent_after` (legacy `STAA`) remains zero because any other value will have the same effect when the `maxwait` is forever.

Companion PR: https://github.com/lf-lang/lingua-franca/pull/2629

This addresses https://github.com/lf-lang/lingua-franca/issues/2626.
