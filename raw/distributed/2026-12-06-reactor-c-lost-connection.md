# reactor-c lost connections: rti_remote.c and federate.c (excerpts)

> Source: https://github.com/lf-lang/reactor-c/blob/cce628a82ddcb5d249f80e8bc19400070c5726c9/core/federated/RTI/rti_remote.c and https://github.com/lf-lang/reactor-c/blob/cce628a82ddcb5d249f80e8bc19400070c5726c9/core/federated/federate.c
> Collected: 2026-12-06
> Published: Unknown (source files at commit cce628a82ddcb5d249f80e8bc19400070c5726c9)

_Note: verbatim excerpts: the RTI's `handle_federate_failed`, `handle_federate_resign`, `federate_info_thread_TCP` (socket closed without RESIGN); the federate's P2P listener on a closed socket and `mark_inputs_known_absent`; `bounded_NET` (NET of a federate with physical actions)._

## core/federated/RTI/rti_remote.c

```c

/**
 * Handle MSG_TYPE_FAILED sent by a federate. This message is sent by a federate
 * that is exiting in failure.  In this case, the RTI will
 * also terminate abnormally, returning a non-zero exit code when it exits.
 *
 * This function assumes the caller does not hold the mutex.
 *
 * @param my_fed The federate sending a MSG_TYPE_FAILED message.
 */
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

  LF_MUTEX_UNLOCK(&rti_mutex);
}

/**
 * Handle `MSG_TYPE_RESIGN` sent by a federate. This message is sent at the time of termination
 * after all shutdown events are processed on the federate.
 *
 * This function assumes the caller does not hold the mutex.
 *
 * @note At this point, the RTI might have outgoing messages to the federate. This
 * function thus first performs a shutdown on the network abstraction, which sends an EOF. It then
 * waits for the remote network abstraction to be closed before closing the network abstraction itself.
 *
 * @param my_fed The federate sending a MSG_TYPE_RESIGN message.
 */
static void handle_federate_resign(federate_info_t* my_fed) {
  // Nothing more to do. Close the network abstraction and exit.
  if (rti_remote->base.tracing_enabled) {
    tracepoint_rti_from_federate(receive_RESIGN, my_fed->enclave.id, NULL);
  }

  // First, mark a federate as disconnected and inform if necessary
  notify_federate_disconnected(my_fed);
  lf_print_info("RTI: Federate %d has resigned.", my_fed->enclave.id);

  LF_MUTEX_LOCK(&rti_mutex);

  // Indicate that there will no further events from this federate.
  my_fed->enclave.next_event = FOREVER_TAG;

  // Use shutdown_net to gracefully close the connection.
  // This signals the other side that no further writes are forthcoming and waits for EOF.
  shutdown_net(my_fed->net, true);
  my_fed->net = NULL;

  // Check downstream federates to see whether they should now be granted a TAG.
  notify_downstream_advance_grant_if_safe(&(my_fed->enclave));

  LF_MUTEX_UNLOCK(&rti_mutex);
}

void* federate_info_thread_TCP(void* fed) {
  initialize_lf_thread_id();
  federate_info_t* my_fed = (federate_info_t*)fed;

  // Buffer for incoming messages.
  // This does not constrain the message size because messages
  // are forwarded piece by piece.
  unsigned char buffer[FED_COM_BUFFER_SIZE];

  // Listen for messages from the federate.
  while (my_fed->enclave.state != NOT_CONNECTED) {
    // Read no more than one byte to get the message type.
    int read_failed = read_from_net(my_fed->net, 1, buffer);
    if (read_failed) {
      // network abstraction is closed
      lf_print_info("RTI: Connection to federate %d is closed. Exiting the thread.", my_fed->enclave.id);
      my_fed->enclave.state = NOT_CONNECTED;
      // Nothing more to do. Close the network abstraction and exit.
      // Prevent multiple threads from closing the same network abstraction at the same time.
      shutdown_net(my_fed->net, false);
      my_fed->net = NULL;
      break;
    }
    LF_PRINT_DEBUG("RTI: Received message type %u from federate %d.", buffer[0], my_fed->enclave.id);
    switch (buffer[0]) {
    case MSG_TYPE_TIMESTAMP:
    case MSG_TYPE_TAG:
      handle_timestamp_or_tag(my_fed, buffer[0]);
      break;
    case MSG_TYPE_ADDRESS_QUERY:
      handle_address_query(my_fed->enclave.id);
      break;
    case MSG_TYPE_ADDRESS_ADVERTISEMENT:
      handle_address_ad(my_fed->enclave.id);
      break;
    case MSG_TYPE_TAGGED_MESSAGE:
      handle_timed_message(my_fed, buffer);
      break;
    case MSG_TYPE_RESIGN:
      handle_federate_resign(my_fed);
      break;
    case MSG_TYPE_NEXT_EVENT_TAG:
      handle_next_event_tag(my_fed);
      break;
    case MSG_TYPE_LATEST_TAG_CONFIRMED:
      handle_latest_tag_confirmed(my_fed);
      break;
    case MSG_TYPE_STOP_REQUEST:
      handle_stop_request_message(my_fed);
      break;
    case MSG_TYPE_STOP_REQUEST_REPLY:
      handle_stop_request_reply(my_fed);
      break;
    case MSG_TYPE_PORT_ABSENT:
      handle_port_absent_message(my_fed, buffer);
      break;
    case MSG_TYPE_FAILED:
      handle_federate_failed(my_fed);
      return NULL;
    default:
      lf_print_error("RTI received from federate %d an unrecognized TCP message type: %u.", my_fed->enclave.id,
                     buffer[0]);
      if (rti_remote->base.tracing_enabled) {
        tracepoint_rti_from_federate(receive_UNIDENTIFIED, my_fed->enclave.id, NULL);
      }
    }
  }

  // Nothing more to do. Close the net and exit.
  // Prevent multiple threads from closing the same net at the same time.
  LF_MUTEX_LOCK(&rti_mutex);
  shutdown_net(my_fed->net, false);
  my_fed->net = NULL;
  // Manual clean, in case of a transient federate
  if (my_fed->is_transient) {
    lf_print_info("RTI: Transient Federate %d thread exited.", my_fed->enclave.id);

    // Notify downstream and upstream federates that this transient has disconnected, mirroring
    // notify_federate_disconnected(). A transient typically leaves without a MSG_TYPE_RESIGN
    // handshake (e.g., it calls lf_stop() and simply closes its socket), so this abrupt-disconnect
    // path is reached instead of handle_federate_resign(). Without these notifications, upstream
    // federates keep a stale outbound P2P connection to the transient and never reconnect to it
    // when it rejoins, silently dropping every message addressed to it. The federate-side handlers
    // are idempotent, so this is safe even if the notifications were already sent via a resign.
    send_upstream_disconnected_locked(my_fed);
    send_downstream_disconnected_locked(my_fed);

    // Update the number of connected transient federates
    rti_remote->number_of_connected_transient_federates--;

    // Reset the status of the leaving federate
    reset_transient_federate(my_fed);
  } else {
    // This federate is not coming back. Unlike a transient federate (whose
    // next_event is reset to NEVER_TAG since it may reconnect and send more
    // events later), indicate that there will be no further events from it,
    // mirroring what handle_federate_resign() does for a graceful shutdown.
    my_fed->enclave.next_event = FOREVER_TAG;
  }

  // A federate's departure, graceful or not, may be exactly what unblocks a
  // TAG grant for a downstream federate (e.g., its next event bound was only
  // pending on this federate). Unlike handle_federate_resign(), reaching this
  // point via an abrupt disconnect does not otherwise trigger this check, so
  // a federate that closes its connection without sending MSG_TYPE_RESIGN
  // first (as happens, e.g., when a transient federate calls lf_stop(),
  // which involves no RTI handshake) would otherwise leave federates
  // downstream of it waiting forever for a grant that will never come.
  notify_downstream_advance_grant_if_safe(&(my_fed->enclave));

  // Signal the hot swap mechanism, if needed
  if (hot_swap_in_progress && hot_swap_federate->enclave.id == my_fed->enclave.id) {
```

## core/federated/federate.c

```c
static void mark_inputs_known_absent(int fed_id) {
#ifdef FEDERATED_DECENTRALIZED
  environment_t* env;
  _lf_get_environments(&env);
  LF_MUTEX_LOCK(&env->mutex);

  // For a persistent federate, use FOREVER_TAG: it will never send again, so
  // all its input ports can be permanently marked absent.
  // For a transient federate, use env->current_tag instead: the federate may
  // rejoin later, and stamping FOREVER_TAG would permanently block its ports
  // from being updated after reconnection, causing spurious
  // "Attempt to update to earlier tag" warnings and downstream STP violations.
  // env->current_tag is the right choice because update_last_known_status_on_input_port
  // clamps upward (if tag < current_tag, it uses current_tag anyway), so passing
  // current_tag is equivalent to "absent at the current logical time" — sufficient
  // to unblock the scheduler, but small enough that any future message from the
  // rejoining federate at a tag >= current_tag will update the port normally.
  bool is_transient = _fed.upstream_fed_is_transient[fed_id];
  tag_t absent_until = is_transient ? env->current_tag : FOREVER_TAG;

  for (size_t i = 0; i < _lf_action_table_size; i++) {
    lf_action_base_t* action = _lf_action_table[i];
    // If the action is NULL, initialization was not completed.
    if (action && action->source_id == fed_id) {
      // For transients, pass warn=false: the port's last_known_status_tag may already be
      // ahead of current_tag (advanced by a prior message or the STAA thread), so the
      // update will be a no-op. That is correct and expected — no warning needed.
      update_last_known_status_on_input_port(env, absent_until, i, !is_transient);
    }
  }
  LF_MUTEX_UNLOCK(&env->mutex);
#else
  // Do nothing, except suppress unused parameter error.
...
    if (bad_message) {
      lf_print_error("Received erroneous message type: %d. Closing the network abstraction.", buffer[0]);
      // Trace the event when tracing is enabled
      tracepoint_federate_from_federate(receive_UNIDENTIFIED, _lf_my_fed_id, fed_id, NULL);
      break; // while loop
    }
    if (net_closed) {
      // For decentralized execution, once this network abstraction is closed, we
      // update last known tags of all ports connected to the specified federate,
      // which would eliminate the need to wait for STAA to assume an input is absent.
      _fed.upstream_fed_is_connected[fed_id] = false;
      mark_inputs_known_absent(fed_id);

      break; // while loop
    }
  }
  return NULL;
}
...
}

/**
 * Modify the specified tag, if necessary, to be an earlier tag based
 * on the current physical time. The earlier tag is necessary if this federate
 * has downstream federates and also has physical actions that may trigger
 * outputs.  In that case, the earlier tag will be the current physical time
 * plus the minimum delay on all such physical actions plus any other delays
 * along the path from the triggering physical action to the output port
 * minus one nanosecond. The modified tag is assured of being less than any
 * output tag that might later be produced.
 * @param tag A pointer to the proposed NET.
 * @return True if this federate requires this modification and the tag was
 *  modified.
 */
static bool bounded_NET(tag_t* tag) {
  // The tag sent by this function is a promise that, absent
  // inputs from another federate, this federate will not produce events
  // earlier than t. But if there are downstream federates and there is
  // a physical action (not counting receivers from upstream federates),
  // then we can only promise up to current physical time (plus the minimum
  // of all minimum delays on the physical actions).
  // In this case, we send a NET message with the current physical time
  // to permit downstream federates to advance. To avoid
  // overwhelming the network, this NET message should be sent periodically
  // at specified intervals controlled by the target parameter
  // coordination-options: {advance-message-interval: time units}.
  // The larger the interval, the more downstream federates will lag
  // behind real time, but the less network traffic. If this option is
  // missing, we issue a warning message suggesting that a redesign
  // might be in order so that outputs don't depend on physical actions.
  LF_PRINT_DEBUG("Checking NET to see whether it should be bounded by physical time."
                 " Min delay from physical action: " PRINTF_TIME ".",
                 _fed.min_delay_from_physical_action_to_federate_output);
  if (_fed.min_delay_from_physical_action_to_federate_output >= 0LL && _fed.has_downstream) {
    // There is a physical action upstream of some output from this
    // federate, and there is at least one downstream federate.
    // Compare the tag to the current physical time.
    instant_t physical_time = lf_time_physical();
    if (physical_time + _fed.min_delay_from_physical_action_to_federate_output < tag->time) {
      // Can only promise up and not including this new time:
      tag->time = physical_time + _fed.min_delay_from_physical_action_to_federate_output - 1L;
      tag->microstep = 0;
      LF_PRINT_LOG("Has physical actions that bound NET to " PRINTF_TAG ".", tag->time - start_time, tag->microstep);
      return true;
    }
  }
  return false;
```
