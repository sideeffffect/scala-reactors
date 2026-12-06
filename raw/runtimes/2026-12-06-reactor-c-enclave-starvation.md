# reactor-c and lfc: starvation with and without enclaves (`_lf_next_locked`, `get_next_event_tag`, `LF_ENCLAVES`)

> Source: https://github.com/lf-lang/reactor-c (branch main, commit cce628a82ddcb5d249f80e8bc19400070c5726c9): core/threaded/reactor_threaded.c; https://github.com/lf-lang/lingua-franca (commit f98cfbed83cb1b994aaadc414884198110c1b34a): core/src/main/java/org/lflang/generator/c/CGenerator.java
> Collected: 2026-12-06
> Published: Unknown (repository HEAD)

Verbatim excerpts. License: BSD-2-Clause. For feature 015 (enclave starvation with a timeout).

## lfc CGenerator.java (lines 599-603): LF_ENCLAVES only with more than one enclave (main counts)

```java
      if (enclaveGenerator.numEnclaves() > 1) {
        targetConfig
            .get(CompileDefinitionsProperty.INSTANCE)
            .put("LF_ENCLAVES", Integer.toString(enclaveGenerator.numEnclaves()));
      }
```

## reactor-c core/threaded/reactor_threaded.c: get_next_event_tag (lines 213-238)

```c
tag_t get_next_event_tag(environment_t* env) {
  assert(env != GLOBAL_ENVIRONMENT);

  // Peek at the earliest event in the event queue.
  event_t* event = (event_t*)pqueue_tag_peek(env->event_q);
  tag_t next_tag = FOREVER_TAG;
  if (event != NULL) {
    // There is an event in the event queue.
    if (lf_tag_compare(event->base.tag, env->current_tag) < 0) {
      lf_print_error_and_exit("get_next_event_tag(): Earliest event on the event queue " PRINTF_TAG " is "
                              "earlier than the current tag " PRINTF_TAG ".",
                              event->base.tag.time - start_time, event->base.tag.microstep,
                              env->current_tag.time - start_time, env->current_tag.microstep);
    }

    next_tag = event->base.tag;
  }

  // If a timeout tag was given, adjust the next_tag from the
  // event tag to that timeout tag.
  if (lf_is_tag_after_stop_tag(env, next_tag)) {
    next_tag = env->stop_tag;
  }
  LF_PRINT_LOG("Earliest event on the event queue (or stop time if empty) is " PRINTF_TAG ". Event queue has size %zu.",
               next_tag.time - start_time, next_tag.microstep, pqueue_tag_size(env->event_q));
  return next_tag;
```

## reactor-c core/threaded/reactor_threaded.c: _lf_next_locked, starvation branches (lines 254-324)

```c
void _lf_next_locked(environment_t* env) {
  assert(env != GLOBAL_ENVIRONMENT);

#ifdef MODAL_REACTORS
  // Perform mode transitions
  _lf_handle_mode_changes(env);
#endif

  // Get the tag of the next event on the event queue.
  tag_t next_tag = get_next_event_tag(env);

#if defined LF_ENCLAVES
  // Request permission to advance time. This call might block.
  tag_t grant_tag = rti_next_event_tag_locked(env->enclave_info, next_tag);

  // If we received are granted a tag which is less than the requested tag
  // then we return and re-do the next function. We might have gotten a new
  // event on the event queue.
  if (lf_tag_compare(grant_tag, next_tag) < 0)
    return;

  // Next event might have changed while waiting for the TAG
  next_tag = get_next_event_tag(env);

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
    next_tag = get_next_event_tag(env);
  }
#endif

```
