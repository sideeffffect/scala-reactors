# reactor-c lost and failed nodes: MSG_TYPE_FAILED, a lost RTI, RTI termination (excerpts)

> Source: https://github.com/lf-lang/reactor-c/blob/cce628a82ddcb5d249f80e8bc19400070c5726c9/core/federated/federate.c, https://github.com/lf-lang/reactor-c/blob/cce628a82ddcb5d249f80e8bc19400070c5726c9/core/federated/RTI/rti_remote.c, https://github.com/lf-lang/reactor-c/blob/cce628a82ddcb5d249f80e8bc19400070c5726c9/core/federated/RTI/main.c
> Collected: 2026-12-06
> Published: Unknown (source files at reactor-c commit cce628a82ddcb5d249f80e8bc19400070c5726c9)

_Note: verbatim excerpts: a federate sends `MSG_TYPE_FAILED` on abnormal termination (`lf_terminate_execution`, `send_failed_signal`); its RTI listener treats EOF, a read error and `MSG_TYPE_FAILED` alike (`listen_to_rti_net` → `handle_rti_failed_message`: last TAG forever, stop tag current + 1 microstep); the RTI handles a federate's `MSG_TYPE_FAILED` (`handle_federate_failed`) and sends `MSG_TYPE_FAILED` to every connected federate when it exits abnormally (`termination`)._

## core/federated/federate.c

```c
/**
 * Send a failed signal to the RTI.
 */
static void send_failed_signal() {
  size_t bytes_to_write = 1;
  unsigned char buffer[bytes_to_write];
  buffer[0] = MSG_TYPE_FAILED;
  LF_MUTEX_LOCK(&lf_outbound_net_mutex);
  int failed = write_to_net_close_on_error(_fed.net_to_RTI, bytes_to_write, &(buffer[0]));
  LF_MUTEX_UNLOCK(&lf_outbound_net_mutex);
  if (failed) {
    lf_print_error("Failed to send MSG_TYPE_FAILED.");
    lf_atomic_bool_compare_and_swap(&_fed.rti_failed, 0, 1);
    return;
  }
  LF_PRINT_LOG("Sent failed signal to the RTI.");
}

/**
 * Handle a failed signal from the RTI.
 *
 * The RTI sends MSG_TYPE_FAILED only when it is forced to exit, for example
 * by SIGINT. This thread must not call exit(): termination() is an atexit
 * handler that joins this thread, and a concurrent exit() from the main
 * thread runs that handler twice. Instead, record the failure, unblock every
 * enclave, and return so the main thread can exit once.
 */
static void handle_rti_failed_message(void) {
  lf_print_error("RTI has failed. Shutting down federate.");
  // Full barrier, so a later atomic load on the main thread sees this store.
  lf_atomic_bool_compare_and_swap(&_fed.rti_failed, 0, 1);

  environment_t* env;
  int num_env = _lf_get_environments(&env);
  for (int i = 0; i < num_env; i++) {
    LF_MUTEX_LOCK(&env[i].mutex);
    // last_TAG and lf_port_status_changed are guarded by the top-level environment mutex.
    // FOREVER_TAG covers every tag lf_send_next_event_tag might still be waiting on.
    // The RTI will not send another TAG. INT_MAX unblocks any level stall waiting
    // on a port status that will never arrive.
    if (i == 0) {
      _fed.last_TAG = FOREVER_TAG;
      _fed.is_last_TAG_provisional = false;
      max_level_allowed_to_advance = INT_MAX;
      lf_cond_broadcast(&lf_port_status_changed);
    }

    tag_t new_stop_tag;
    new_stop_tag.time = env[i].current_tag.time;
    new_stop_tag.microstep = env[i].current_tag.microstep + 1;
    lf_set_stop_tag(&env[i], new_stop_tag);

    // Let a thread blocked in _lf_wait_on_tag_barrier() reach the stop tag.
    // Leave requestors alone. handle_tagged_message() increments the count
    // before reading a payload and decrements it when that read finishes.
    // Consuming those counts here makes the later decrement negative, and
    // _lf_decrement_tag_barrier_locked() then calls exit() from that listener.
    if (env[i].barrier.requestors > 0) {
      env[i].barrier.horizon = FOREVER_TAG;
      lf_cond_broadcast(&env[i].global_tag_barrier_requestors_reached_zero);
    }
    lf_cond_broadcast(&env[i].event_q_changed);
    LF_MUTEX_UNLOCK(&env[i].mutex);
  }
}

/**
 * Thread that listens for network abstraction inputs from the RTI.
 * When messages arrive, this calls the appropriate handler.
 * @param args Ignored
```

```c
static void* listen_to_rti_net(void* args) {
  (void)args;
  initialize_lf_thread_id();
  // Buffer for incoming messages.
  // This does not constrain the message size
  // because the message will be put into malloc'd memory.
  unsigned char buffer[FED_COM_BUFFER_SIZE];

  // Listen for messages from the federate.
  while (!_lf_termination_executed) {
    // Check whether the RTI network abstraction is still valid.
    if (_fed.net_to_RTI == NULL || !is_net_open(_fed.net_to_RTI)) {
      lf_print_warning("network connection to the RTI unexpectedly closed.");
      handle_rti_failed_message();
      return NULL;
    }
    // Read one byte to get the message type.
    // This will exit if the read fails.
    int read_failed = read_from_net(_fed.net_to_RTI, 1, buffer);
    if (read_failed < 0) {
      lf_print_error("Connection to the RTI was closed by the RTI with an error.");
      close_net(_fed.net_to_RTI, false);
      handle_rti_failed_message();
      return NULL;
    } else if (read_failed > 0) {
      // EOF received.
      lf_print_info("Connection to the RTI closed with an EOF.");
      close_net(_fed.net_to_RTI, false);
      handle_rti_failed_message();
      return NULL;
    }
    switch (buffer[0]) {
    case MSG_TYPE_TAGGED_MESSAGE:
      if (handle_tagged_message(_fed.net_to_RTI, -1)) {
        // Failures to complete the read of messages from the RTI are fatal.
        lf_print_error_and_exit("Failed to complete the reading of a message from the RTI.");
    // ... other message types ...
    case MSG_TYPE_FAILED:
      handle_rti_failed_message();
      // Return so lf_terminate_execution() can join this thread. Do not read
      // further: the RTI is closing the connection.
      return NULL;
    case MSG_TYPE_UPSTREAM_CONNECTED:
```

```c
void lf_terminate_execution(environment_t* env) {
  assert(env != GLOBAL_ENVIRONMENT);

  // For an abnormal termination (e.g. a SIGINT), we need to send a
  // MSG_TYPE_FAILED message to the RTI, but we should not acquire a mutex.
  // If the RTI already reported failure, skip both sends. The peer is gone,
  // and a failed write calls exit() from this atexit handler.
  if (_fed.net_to_RTI != NULL && !lf_rti_has_failed()) {
    if (_lf_normal_termination) {
      tracepoint_federate_to_rti(send_RESIGN, _lf_my_fed_id, &env->current_tag);
      send_resign_signal();
    } else {
      tracepoint_federate_to_rti(send_FAILED, _lf_my_fed_id, &env->current_tag);
      send_failed_signal();
    }
  }
```

## core/federated/RTI/rti_remote.c

```c
static void handle_federate_failed(federate_info_t* my_fed) {
  // Nothing more to do. Close the network abstraction and exit.
  if (rti_remote->base.tracing_enabled) {
    tracepoint_rti_from_federate(receive_FAILED, my_fed->enclave.id, NULL);
  }

  // First, mark a federate as disconnected and inform if necessary
  notify_federate_disconnected(my_fed);

  LF_MUTEX_LOCK(&rti_mutex);

  // Set the flag telling the RTI to exit with an error code when it exits.
  _lf_federate_reports_error = true;
  lf_print_error("RTI: Federate %d reports an error and has exited.", my_fed->enclave.id);

  // Indicate that there will no further events from this federate.
  my_fed->enclave.next_event = FOREVER_TAG;

  shutdown_net(my_fed->net, false);
  my_fed->net = NULL;

  // Check downstream federates to see whether they should now be granted a TAG.
  // To handle cycles, need to create a boolean array to keep
  // track of which upstream federates have been visited.
  notify_downstream_advance_grant_if_safe(&(my_fed->enclave));

```

```c
    case MSG_TYPE_FAILED:
      handle_federate_failed(my_fed);
      return NULL;
```

## core/federated/RTI/main.c

```c
/**
 * Send a failed signal to the specified federate.
 */
static void send_failed_signal(federate_info_t* fed) {
  size_t bytes_to_write = 1;
  unsigned char buffer[bytes_to_write];
  buffer[0] = MSG_TYPE_FAILED;
  if (rti.base.tracing_enabled) {
    tracepoint_rti_to_federate(send_FAILED, fed->enclave.id, NULL);
  }
  int failed = write_to_net(fed->net, bytes_to_write, &(buffer[0]));
  if (failed == 0) {
    LF_PRINT_LOG("RTI has sent failed signal to federate %d due to abnormal termination.", fed->enclave.id);
  } else {
    lf_print_error("RTI failed to send failed signal to federate %d.", fed->enclave.id);
  }
}

/**
 * @brief Function to run upon termination.
 *
 * This function will be invoked both after main() returns and when a signal
 * that results in terminating the process, such as SIGINT.  In the former
 * case, it should do nothing.  In the latter case, it will send a MSG_TYPE_FAILED
 * signal to each federate and attempt to write the trace file, but without
 * acquiring a mutex lock, so the resulting files may be incomplete or even
 * corrupted.  But this is better than just failing to write the data we have
 * collected so far.
 */
void termination() {
  if (!normal_termination) {
    // scheduling_nodes may still be NULL if we exit before federate allocation
    // (e.g. after a command-line argument error).
    if (rti.base.scheduling_nodes != NULL) {
      for (int i = 0; i < rti.base.number_of_scheduling_nodes; i++) {
        federate_info_t* f = (federate_info_t*)rti.base.scheduling_nodes[i];
        if (!f || f->enclave.state == NOT_CONNECTED)
          continue;
        send_failed_signal(f);
      }
    }
    if (rti.base.tracing_enabled) {
      lf_tracing_global_shutdown();
      lf_print_info("RTI trace file saved.");
    }
    lf_print_warning("RTI is exiting abnormally.");
  }
```
