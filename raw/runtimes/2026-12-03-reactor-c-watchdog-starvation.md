# reactor-c: starvation check ignores armed watchdogs

> Source: https://github.com/lf-lang/reactor-c/blob/abbf0aaf468af55f298e1ae4816156e9f7552784/core/threaded/reactor_threaded.c (lines 278-320); upstream LF watchdog tests in https://github.com/lf-lang/lingua-franca/tree/f98cfbe/test/C/src/concurrent
> Collected: 2026-12-03
> Published: Unknown (repository HEAD)

Verbatim. License: BSD-2-Clause. `lf_watchdog_start` (see 2026-12-02-reactor-c-watchdog.md) only sets
`expiration` and signals the watchdog thread; it puts nothing on `event_q`.

## core/threaded/reactor_threaded.c, `_lf_next_locked`

```c
  // Check for starvation. If our next tag is FOREVER_TAG now. This means that
  // we have no events on our event queue and that the RTI has granted us a TAG
  // to advance to FOREVER. I.e. all upstream enclaves have terminated and sent
  // an LTC for FOREVER. We can, in this case, terminate the current enclave.
  if (!keepalive_specified && lf_tag_compare(next_tag, FOREVER_TAG) == 0) {
    lf_set_stop_tag(env, (tag_t){.time = env->current_tag.time, .microstep = env->current_tag.microstep + 1});
    next_tag = get_next_event_tag(env);
  }
#elif defined FEDERATED_CENTRALIZED
  // In case this is in a federation with centralized coordination, notify
  // the RTI of the next earliest tag at which this federate might produce
  // an event. This function may block until it is safe to advance the current
  // tag to the next tag. Specifically, it blocks if there are upstream
  // federates. If an action triggers during that wait, it will unblock
  // and return with a time (typically) less than the next_time.
  tag_t grant_tag = send_next_event_tag(env, next_tag, true); // true means this blocks.
  while (lf_tag_compare(grant_tag, next_tag) < 0) {
    next_tag = get_next_event_tag(env);
    grant_tag = send_next_event_tag(env, next_tag, true);
  }
  // Granted tag is greater than or equal to next event tag that we sent to the RTI.
  // Since send_next_event_tag releases the mutex lock internally, we need to check
  // again for what the next tag is (e.g., the stop time could have changed).
  next_tag = get_next_event_tag(env);

  // FIXME: Do starvation analysis for centralized coordination.
  // Specifically, if the event queue is empty on *all* federates, this
  // can become known to the RTI which can then stop execution.
  // Hence, it will no longer be necessary to force keepalive to be true
  // for all federated execution. With centralized coordination, we could
  // allow keepalive to be either true or false and could get the same
  // behavior with centralized coordination as with unfederated execution.

#else // not FEDERATED_CENTRALIZED nor LF_ENCLAVES
  if (pqueue_tag_peek(env->event_q) == NULL && !keepalive_specified) {
    // There is no event on the event queue and keepalive is false.
    // No event in the queue
    // keepalive is not set so we should stop.
    // Note that federated programs with decentralized coordination always have
    // keepalive = true
    lf_set_stop_tag(env, (tag_t){.time = env->current_tag.time, .microstep = env->current_tag.microstep + 1});

    // Stop tag has changed. Need to check next_tag again.
```

`grep -n -i watchdog core/threaded/reactor_threaded.c` at this commit matches only the include
(line 29), a comment (line 1262) and `_lf_initialize_watchdogs(env)` (line 1469).

## Upstream C watchdog tests: what keeps them alive

| Test | Keep-alive |
| --- | --- |
| concurrent/ModesWithWatchdog.lf | `keepalive: true, timeout: 1 s` |
| concurrent/failing/Watchdog.lf | `timeout: 11000 ms` plus a periodic timer |
| concurrent/failing/WatchdogAction.lf | `timeout: 11000 ms` plus a periodic timer |
| concurrent/failing/WatchdogBank.lf | `timer t(2 sec)` in main |
| concurrent/failing/WatchdogMutex.lf | `timer t(1 sec)` |
| concurrent/failing/WatchdogRestartTerminated.lf | `timer t(2 sec)` |
