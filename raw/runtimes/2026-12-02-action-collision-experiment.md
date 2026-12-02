# Same-tag action collision experiment across LF targets (programs and raw output)

> Source: own experiment in this project, 2026-12-02. lfc 0.13.0 release (C, Python, C++, TypeScript, Rust targets); reactor-uc a189629 with its `ulf` compiler built from source (`./gradlew assemble`, `REACTOR_UC_PATH` set).
> Collected: 2026-12-02
> Published: 2026-12-02

- Note: primary data. Every action is scheduled twice (F: three times) from the startup
  reaction; each reaction prints value and tag. Program text for C below; other targets use the
  same actions and calls in their own syntax (`gen.py` in the scratch directory).
- C++: lfc rejects min_spacing on logical actions ("minSpacing and spacing violation policies are
  not yet supported for logical actions in reactor-ccp!"), so only cases A and I ran.
- The C binary below was built before case J was added; Python (also reactor-c) shows J.

## Program (C target, src/Spacing.lf)

```
target C { fast: true, timeout: 1 s, single-threaded: true }
main reactor {
  logical action A_default: int
  logical action B_ms0_defer(0, 0, "defer"): int
  logical action C_ms0_drop(0, 0, "drop"): int
  logical action D_ms0_replace(0, 0, "replace"): int
  logical action E_ms10_defer(0, 10 ms, "defer"): int
  logical action F_ms10_update(0, 10 ms, "update"): int
  logical action G_ms0_update(0, 0, "update"): int
  logical action H_ms0_defer_zero(0, 0, "defer"): int
  logical action I_default_zero: int
  reaction(startup) -> A_default, B_ms0_defer, C_ms0_drop, D_ms0_replace, E_ms10_defer, F_ms10_update, G_ms0_update, H_ms0_defer_zero, I_default_zero {=
    lf_schedule_int(A_default, MSEC(100), 0);
    lf_schedule_int(A_default, MSEC(100), 1);
    lf_schedule_int(B_ms0_defer, MSEC(100), 0);
    lf_schedule_int(B_ms0_defer, MSEC(100), 1);
    lf_schedule_int(C_ms0_drop, MSEC(100), 0);
    lf_schedule_int(C_ms0_drop, MSEC(100), 1);
    lf_schedule_int(D_ms0_replace, MSEC(100), 0);
    lf_schedule_int(D_ms0_replace, MSEC(100), 1);
    lf_schedule_int(E_ms10_defer, MSEC(100), 0);
    lf_schedule_int(E_ms10_defer, MSEC(100), 1);
    lf_schedule_int(F_ms10_update, MSEC(20), 0);
    lf_schedule_int(F_ms10_update, MSEC(50), 1);
    lf_schedule_int(F_ms10_update, MSEC(20), 2);
    lf_schedule_int(G_ms0_update, MSEC(100), 0);
    lf_schedule_int(G_ms0_update, MSEC(100), 1);
    lf_schedule_int(H_ms0_defer_zero, MSEC(0), 0);
    lf_schedule_int(H_ms0_defer_zero, MSEC(0), 1);
    lf_schedule_int(I_default_zero, MSEC(0), 0);
    lf_schedule_int(I_default_zero, MSEC(0), 1);
  =}
  reaction(A_default) {= lf_print("A_default value=%d tag=(%lld ms, %u)", A_default->value, (long long)(lf_time_logical_elapsed()/1000000LL), lf_tag().microstep); =}
  reaction(B_ms0_defer) {= lf_print("B_ms0_defer value=%d tag=(%lld ms, %u)", B_ms0_defer->value, (long long)(lf_time_logical_elapsed()/1000000LL), lf_tag().microstep); =}
  reaction(C_ms0_drop) {= lf_print("C_ms0_drop value=%d tag=(%lld ms, %u)", C_ms0_drop->value, (long long)(lf_time_logical_elapsed()/1000000LL), lf_tag().microstep); =}
  reaction(D_ms0_replace) {= lf_print("D_ms0_replace value=%d tag=(%lld ms, %u)", D_ms0_replace->value, (long long)(lf_time_logical_elapsed()/1000000LL), lf_tag().microstep); =}
  reaction(E_ms10_defer) {= lf_print("E_ms10_defer value=%d tag=(%lld ms, %u)", E_ms10_defer->value, (long long)(lf_time_logical_elapsed()/1000000LL), lf_tag().microstep); =}
  reaction(F_ms10_update) {= lf_print("F_ms10_update value=%d tag=(%lld ms, %u)", F_ms10_update->value, (long long)(lf_time_logical_elapsed()/1000000LL), lf_tag().microstep); =}
  reaction(G_ms0_update) {= lf_print("G_ms0_update value=%d tag=(%lld ms, %u)", G_ms0_update->value, (long long)(lf_time_logical_elapsed()/1000000LL), lf_tag().microstep); =}
  reaction(H_ms0_defer_zero) {= lf_print("H_ms0_defer_zero value=%d tag=(%lld ms, %u)", H_ms0_defer_zero->value, (long long)(lf_time_logical_elapsed()/1000000LL), lf_tag().microstep); =}
  reaction(I_default_zero) {= lf_print("I_default_zero value=%d tag=(%lld ms, %u)", I_default_zero->value, (long long)(lf_time_logical_elapsed()/1000000LL), lf_tag().microstep); =}
}
```

## Program (uC target, src/SpacinguC.ulf), header

```
@platform("native")
@fast(true)
@timeout(1s)
main reactor {
  @max_pending_events(10)
  logical action A_default: int
  @max_pending_events(10)
  logical action B_ms0_defer(0, 0, "defer"): int
  @max_pending_events(10)
  logical action C_ms0_drop(0, 0, "drop"): int
  @max_pending_events(10)
  logical action D_ms0_replace(0, 0, "replace"): int
  @max_pending_events(10)
  logical action E_ms10_defer(0, 10 ms, "defer"): int
  @max_pending_events(10)
  logical action F_ms10_update(0, 10 ms, "update"): int
  @max_pending_events(10)
  logical action G_ms0_update(0, 0, "update"): int
  @max_pending_events(10)
  logical action H_ms0_defer_zero(0, 0, "defer"): int
  @max_pending_events(10)
  logical action I_default_zero: int
  @max_pending_events(10)
  logical action J_ms10_nopolicy(0, 10 ms): int
  reaction(startup) -> A_default, B_ms0_defer, C_ms0_drop, D_ms0_replace, E_ms10_defer, F_ms10_update, G_ms0_update, H_ms0_defer_zero, I_default_zero, J_ms10_nopolicy {=
    lf_schedule(A_default, MSEC(100), 0);
    lf_schedule(A_default, MSEC(100), 1);
    lf_schedule(B_ms0_defer, MSEC(100), 0);
    lf_schedule(B_ms0_defer, MSEC(100), 1);
    lf_schedule(C_ms0_drop, MSEC(100), 0);
```

## Output (lines with "value", per target)

```
== C
H_ms0_defer_zero value=1 tag=(0 ms, 1)
I_default_zero value=0 tag=(0 ms, 1)
I_default_zero value=1 tag=(0 ms, 2)
F_ms10_update value=0 tag=(20 ms, 0)
A_default value=0 tag=(100 ms, 0)
B_ms0_defer value=0 tag=(100 ms, 0)
C_ms0_drop value=0 tag=(100 ms, 0)
D_ms0_replace value=1 tag=(100 ms, 0)
E_ms10_defer value=0 tag=(100 ms, 0)
G_ms0_update value=1 tag=(100 ms, 0)
A_default value=1 tag=(100 ms, 1)
E_ms10_defer value=1 tag=(110 ms, 0)
== Python
H_ms0_defer_zero value=1 tag=(0 ms, 1)
I_default_zero value=0 tag=(0 ms, 1)
I_default_zero value=1 tag=(0 ms, 2)
F_ms10_update value=0 tag=(20 ms, 0)
A_default value=0 tag=(100 ms, 0)
B_ms0_defer value=0 tag=(100 ms, 0)
C_ms0_drop value=0 tag=(100 ms, 0)
D_ms0_replace value=1 tag=(100 ms, 0)
E_ms10_defer value=0 tag=(100 ms, 0)
G_ms0_update value=1 tag=(100 ms, 0)
J_ms10_nopolicy value=0 tag=(100 ms, 0)
A_default value=1 tag=(100 ms, 1)
E_ms10_defer value=1 tag=(110 ms, 0)
J_ms10_nopolicy value=1 tag=(110 ms, 0)
== TypeScript
H_ms0_defer_zero value=1 tag=(0 ms, 1)
I_default_zero value=1 tag=(0 ms, 1)
F_ms10_update value=2 tag=(20 ms, 0)
F_ms10_update value=1 tag=(50 ms, 0)
A_default value=1 tag=(100 ms, 0)
B_ms0_defer value=1 tag=(100 ms, 0)
C_ms0_drop value=1 tag=(100 ms, 0)
D_ms0_replace value=1 tag=(100 ms, 0)
E_ms10_defer value=1 tag=(100 ms, 0)
G_ms0_update value=1 tag=(100 ms, 0)
J_ms10_nopolicy value=1 tag=(100 ms, 0)
== Rust
H_ms0_defer_zero value=1 tag=(0 ms, 1)
I_default_zero value=1 tag=(0 ms, 1)
F_ms10_update value=2 tag=(20 ms, 0)
F_ms10_update value=1 tag=(50 ms, 0)
A_default value=1 tag=(100 ms, 0)
B_ms0_defer value=1 tag=(100 ms, 0)
C_ms0_drop value=1 tag=(100 ms, 0)
D_ms0_replace value=1 tag=(100 ms, 0)
E_ms10_defer value=1 tag=(100 ms, 0)
G_ms0_update value=1 tag=(100 ms, 0)
J_ms10_nopolicy value=1 tag=(100 ms, 0)
== Cpp
I_default_zero value=1 tag=(0 ms, 1)
A_default value=1 tag=(100 ms, 0)
== uC
[33m(31636) [WARN] [TRIG] Action 0x5672eb8f8c40 is already present at this tag. Its value was overwritten[0m
[33m(32378) [WARN] [TRIG] Action 0x5672eb8f8de0 is already present at this tag. Its value was overwritten[0m
[33m(33745) [WARN] [TRIG] Action 0x5672eb8f8900 is already present at this tag. Its value was overwritten[0m
[33m(34619) [WARN] [TRIG] Action 0x5672eb8f80e0 is already present at this tag. Its value was overwritten[0m
[33m(35313) [WARN] [TRIG] Action 0x5672eb8f8280 is already present at this tag. Its value was overwritten[0m
A_default value=0 tag=(100 ms, 0)
B_ms0_defer value=0 tag=(100 ms, 0)
C_ms0_drop value=0 tag=(100 ms, 0)
D_ms0_replace value=1 tag=(100 ms, 0)
E_ms10_defer value=0 tag=(100 ms, 0)
E_ms10_defer value=1 tag=(110 ms, 0)
F_ms10_update value=0 tag=(20 ms, 0)
G_ms0_update value=1 tag=(100 ms, 0)
H_ms0_defer_zero value=1 tag=(0 ms, 1)
I_default_zero value=1 tag=(0 ms, 1)
J_ms10_nopolicy value=0 tag=(100 ms, 0)
J_ms10_nopolicy value=1 tag=(110 ms, 0)
== uC warnings
(28200) [WARN] [TRIG] Dropping event on action 0x5672eb8f8420 scheduled at time (100006121, 0).
(31636) [WARN] [TRIG] Action 0x5672eb8f8c40 is already present at this tag. Its value was overwritten
(32378) [WARN] [TRIG] Action 0x5672eb8f8de0 is already present at this tag. Its value was overwritten
(33745) [WARN] [TRIG] Action 0x5672eb8f8900 is already present at this tag. Its value was overwritten
(34619) [WARN] [TRIG] Action 0x5672eb8f80e0 is already present at this tag. Its value was overwritten
(35313) [WARN] [TRIG] Action 0x5672eb8f8280 is already present at this tag. Its value was overwritten
```

## Output of this project's Scala runtime (temporary munit suite, same calls, fast mode)

```
CASE A 0@(100,0) 1@(100,1)
CASE B 0@(100,0) 1@(100,1)
CASE C 0@(100,0)
CASE D 1@(100,0)
CASE E 0@(100,0) 1@(110,0)
CASE F 0@(20,0) 2@(20,1)
CASE G 1@(100,0)
CASE H 0@(0,1) 1@(0,2)
CASE I 0@(0,1) 1@(0,2)
```
