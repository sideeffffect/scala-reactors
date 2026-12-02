# Enclaves: reactor-c lf_request_stop and LF C enclave tests

> Source: https://github.com/lf-lang/reactor-c/blob/main/core/threaded/reactor_threaded.c (main at abbf0aaf468a, 2026-12-02); https://github.com/lf-lang/lingua-franca/tree/main/test/C/src/enclave (local checkout at f98cfbed83cb)
> Collected: 2026-12-02
> Published: Unknown (repository HEAD)

Verbatim. License: BSD-2-Clause.

## core/threaded/reactor_threaded.c: lf_request_stop (lines 422-480)

```c
void lf_request_stop(void) {
  // If a requested stop is pending, return without doing anything.
  LF_PRINT_LOG("lf_request_stop() has been called.");
  LF_MUTEX_LOCK(&global_mutex);
  if (lf_stop_requested) {
    LF_MUTEX_UNLOCK(&global_mutex);
    LF_PRINT_LOG("Ignoring redundant lf_request_stop() call.");
    return;
  }
  lf_stop_requested = true;
  LF_MUTEX_UNLOCK(&global_mutex);

  // Iterate over scheduling enclaves to find their maximum current tag
  // and set a barrier for tag advancement for each enclave.
  tag_t max_current_tag = NEVER_TAG;
  environment_t* env;
  int num_environments = _lf_get_environments(&env);
  for (int i = 0; i < num_environments; i++) {
    LF_MUTEX_LOCK(&env[i].mutex);
    if (lf_tag_compare(env[i].current_tag, max_current_tag) > 0) {
      max_current_tag = env[i].current_tag;
    }
    // Set a barrier to prevent the enclave from advancing past the so-far maximum current tag.
    _lf_increment_tag_barrier_locked(&env[i], max_current_tag);
    LF_MUTEX_UNLOCK(&env[i].mutex);
  }

#ifdef FEDERATED
  // In the federated case, the RTI might grant a
  // later stop tag than the current tag. The above code has raised
  // a barrier no greater than max_current_tag.
  if (lf_send_stop_request_to_rti(max_current_tag) != 0) {
    // Message was not sent to the RTI.
    // Decrement the barriers to reverse our previous increment.
    for (int i = 0; i < num_environments; i++) {
      LF_MUTEX_LOCK(&env[i].mutex);
      _lf_decrement_tag_barrier_locked(&env[i]);
      LF_MUTEX_UNLOCK(&env[i].mutex);
    }
  }
#else
  // In a non-federated program, the stop_tag will be the next microstep after max_current_tag.
  // Iterate over environments to set their stop tag and release their barrier.
  for (int i = 0; i < num_environments; i++) {
    LF_MUTEX_LOCK(&env[i].mutex);
    lf_set_stop_tag(&env[i], (tag_t){.time = max_current_tag.time, .microstep = max_current_tag.microstep + 1});
    // Release the barrier on tag advancement.
    _lf_decrement_tag_barrier_locked(&env[i]);

    // We signal instead of broadcast under the assumption that only
    // one worker thread can call wait_until at a given time because
    // the call to wait_until is protected by a mutex lock
    lf_cond_signal(&env->event_q_changed);
    LF_MUTEX_UNLOCK(&env[i].mutex);
  }
#endif
}

void _lf_trigger_reaction(environment_t* env, reaction_t* reaction, int worker_number) {
```

## test/C/src/enclave/ConnectionNoDelay.lf

```lf
target C

preamble {=
  #include "platform.h"
=}

reactor Src {
  output out: int

  timer t(1 msec)

  reaction(t) -> out {=
    tag_t tag = lf_tag();
    lf_print("Source writing to port at tag: " PRINTF_TAG, lf_time_logical_elapsed(), tag.microstep);
    lf_set(out, 42);
  =}
}

reactor Sink {
  input in: int

  state check: bool = false

  reaction(in) {=
    LF_TEST(in->value == 42, "Expected 42");
    tag_t tag = lf_tag();
    lf_print("Sink received value at tag: " PRINTF_TAG, lf_time_logical_elapsed(), tag.microstep);
    LF_TEST(tag.microstep == 0, "Expected microstep 0");
    self->check=true;
  =}

  reaction(shutdown) {=
    LF_TEST(self->check, "Test did not run properly");
  =}
}

main reactor {
  @enclave
  src = new Src()

  sink = new Sink()

  src.out -> sink.in
}
```

## test/C/src/enclave/EnclaveRequestStop.lf

```lf
/** Test that enclaves all stop at the time requested by the first enclave to request a stop. */
target C {
  timeout: 1 sec
}

reactor Stop(stop_time: time = 500 msec) {
  preamble {=
    #include "platform.h" // Defines PRINTF_TIME
  =}
  timer t(stop_time)

  reaction(t) {=
    lf_request_stop();
  =}

  reaction(shutdown) {=
    lf_print("Stopped at tag (" PRINTF_TIME ", %d)", lf_time_logical_elapsed(), lf_tag().microstep);
    if (lf_time_logical_elapsed() != 50000000LL || lf_tag().microstep != 1) {
        lf_print_error_and_exit("Expected stop tag to be (50ms, 1).");
    }
  =}
}

main reactor {
  @enclave
  s1 = new Stop()
  @enclave
  s2 = new Stop(stop_time = 50 ms)
}
```
