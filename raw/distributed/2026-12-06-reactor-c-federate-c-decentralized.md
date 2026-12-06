# reactor-c decentralized coordination: core/federated/federate.c (excerpts)

> Source: https://github.com/lf-lang/reactor-c/blob/cce628a82ddcb5d249f80e8bc19400070c5726c9/core/federated/federate.c
> Collected: 2026-12-06
> Published: Unknown (source file at commit cce628a82ddcb5d249f80e8bc19400070c5726c9)

_Note: verbatim excerpts: tardy scheduling (`schedule_message_received_from_network_locked`), `handle_message_now`, message handling with tardy tags, the STAA thread (`update_ports_from_staa_offsets`) and `lf_wait_until_time` (maxwait/STA). Line numbers are of the file at that commit._

```c
// lines 400-460
 * @param env The environment of the federate
 * @param action The action or timer to be triggered.
 * @param tag The tag of the message received over the network.
 * @param value Dynamically allocated memory containing the value to send.
 * @param length The length of the array, if it is an array, or 1 for a
 *  scalar and 0 for no payload.
 * @return A handle to the event, or 0 if no event was scheduled, or -1 for error.
 */
static trigger_handle_t schedule_message_received_from_network_locked(environment_t* env, trigger_t* trigger, tag_t tag,
                                                                      lf_token_t* token) {
  assert(env != GLOBAL_ENVIRONMENT);

  // Return value of the function
  trigger_handle_t return_value = 0;

  // Indicates whether or not the intended tag
  // of the message (timestamp, microstep) is
  // in the future relative to the tag of this
  // federate. By default, assume it is not.
  bool message_tag_is_in_the_future = lf_tag_compare(tag, env->current_tag) > 0;
  // Assign the intended tag temporarily to restore later.
  tag_t previous_intended_tag = trigger->intended_tag;
  trigger->intended_tag = tag;

  // Calculate the extra_delay required to be passed
  // to the schedule function.
  interval_t extra_delay = tag.time - env->current_tag.time;
  if (!message_tag_is_in_the_future && env->execution_started) {
#ifdef FEDERATED_CENTRALIZED
    // If the coordination is centralized, receiving a message
    // that does not carry a timestamp that is in the future
    // would indicate a critical condition, showing that the
    // time advance mechanism is not working correctly.
    // The token was freshly allocated by _lf_new_token with ref_count 0 and was never
    // scheduled, so _lf_done_using would incorrectly treat it as already freed.
    // Use _lf_free_token directly, which handles ref_count == 0 correctly.
    _lf_free_token(token);
    LF_MUTEX_UNLOCK(&env->mutex);
    lf_print_error_and_exit("Received a message at current tag " PRINTF_TAG " that has a tag " PRINTF_TAG ". "
                            "Centralized coordination should not have tardy messages.",
                            env->current_tag.time - start_time, env->current_tag.microstep, tag.time - start_time,
                            tag.microstep);
#else
    // Set the delay back to 0
    extra_delay = 0LL;
    LF_PRINT_LOG("Calling schedule with 0 delay and intended tag " PRINTF_TAG ".",
                 trigger->intended_tag.time - start_time, trigger->intended_tag.microstep);
    return_value = lf_schedule_trigger(env, trigger, extra_delay, token);
#endif
  } else {
    // In case the message is in the future, call
    // _lf_schedule_at_tag() so that the microstep is respected.
    LF_PRINT_LOG("Received a message that is (" PRINTF_TIME " nanoseconds, " PRINTF_MICROSTEP " microsteps) "
                 "in the future.",
                 extra_delay, tag.microstep - env->current_tag.microstep);
    return_value = _lf_schedule_at_tag(env, trigger, tag, token);
  }
  trigger->intended_tag = previous_intended_tag;
  // Notify the main thread in case it is waiting for physical time to elapse.
  LF_PRINT_DEBUG("Broadcasting notification that event queue changed.");
  lf_cond_broadcast(&env->event_q_changed);
// lines 465-506
 * Return true if reactions need to be inserted directly into the reaction queue and
 * false if a call to schedule is needed (the normal case). This function handles zero-delay
 * cycles, where processing at a tag must be able to begin before all messages have arrived
 * at that tag. This returns true if the following conditions are all true:
 *
 * 1. the first reaction triggered has a level >= MLAA (a port is or will be blocked on this
 * trigger);
 * 2. the intended_tag is equal to the current tag of the environment;
 * 3. the intended_tag is greater than the last_tag of the trigger;
 * 4. the intended_tag is greater than the last_known_status_tag of the trigger;
 * 5. the execution has started (the event queue has been examined);
 * 6. the trigger is not physical;
 *
 * The comparison against the MLAA (condition 1), if true, means that there is a blocking port
 * waiting for this trigger (or possibly an earlier blocking port). For condition (2), tardy
 * messages are not scheduled now (they are already late), so if a reaction is blocked on
 * unknown status of this port, it will be unblocked with an absent. The comparison against the
 * last_tag of the trigger (condition 3) ensures that if the message is tardy but there is
 * already an earlier tardy message that has been handled (or is being handled), then we
 * don't try to handle two messages in the same tag, which is not allowed. For example, there
 * could be a case where current tag is 10 with a port absent reaction waiting, and a message
 * has arrived with intended_tag 8. This message will eventually cause the port absent reaction
 * to exit, but before that, a message with intended_tag of 9 could arrive before the port absent
 * reaction has had a chance to exit. The port status is on the other hand changed in this thread,
 * and thus, can be checked in this scenario without this race condition. The message with
 * intended_tag of 9 in this case needs to wait one microstep to be processed. The check with
 * last_known_status_tag (condition 4) deals with messages arriving with identical intended
 * tags (which should not happen). This one will be handled late (one microstep later than
 * the current tag if 1 and 2 are true).
 *
 * This function assumes the mutex is held on the environment.
 *
 * @param env The environment.
 * @param trigger The trigger.
 * @param intended_tag The intended tag.
 */
static bool handle_message_now(environment_t* env, trigger_t* trigger, tag_t intended_tag) {
  return trigger->reactions[0]->index >= ((index_t)max_level_allowed_to_advance) &&
         lf_tag_compare(intended_tag, lf_tag(env)) == 0 && lf_tag_compare(intended_tag, trigger->last_tag) > 0 &&
         lf_tag_compare(intended_tag, trigger->last_known_status_tag) > 0 && env->execution_started &&
         !trigger->is_physical;
}
// lines 655-720
      lf_print_warning("Received message for port %d with payload length %zu bytes not a multiple "
                       "of element_size %zu; "
                       "truncating to %zu elements.",
                       port_id, (size_t)length, element_size, element_count);
    }
  }
  lf_token_t* message_token = _lf_new_token((token_type_t*)action, message_contents, element_count);

  if (handle_message_now(env, action->trigger, intended_tag)) {
    // Since the message is intended for the current tag and a port absent reaction
    // was waiting for the message, trigger the corresponding reactions for this message.

    update_last_known_status_on_input_port(env, intended_tag, port_id, true);

    LF_PRINT_LOG("Inserting reactions directly at tag " PRINTF_TAG ". "
                 "Intended tag: " PRINTF_TAG ".",
                 env->current_tag.time - lf_time_start(), env->current_tag.microstep,
                 intended_tag.time - lf_time_start(), intended_tag.microstep);
    // Only set the intended tag of the trigger if it is being executed now
    // because otherwise this may preempt the intended_tag of a previous activation
    // of the trigger.
    action->trigger->intended_tag = intended_tag;

    // This will mark the STP violation in the reaction if the message is tardy.
    _lf_insert_reactions_for_trigger(env, action->trigger, message_token);

    // Set the status of the port as present here to inform the network input
    // port absent reactions know that they no longer need to block. The reason for
    // that is because the network receiver reaction is now in the reaction queue
    // keeping the precedence order intact.
    set_network_port_status(port_id, present);
  } else {
    // If no port absent reaction is waiting for this message, or if the intended
    // tag is in the future, or the message is tardy, use schedule functions to process the message.

    tag_t actual_tag = intended_tag;
#ifdef FEDERATED_DECENTRALIZED
    // For tardy messages in decentralized coordination, we need to figure out what the actual tag
    // will be. (Centralized coordination errors out with tardy messages).
    if (lf_tag_compare(intended_tag, env->current_tag) <= 0) {
      // Message is tardy.
      actual_tag = env->current_tag;
      actual_tag.microstep++;
      // Check that this is greater than any previously scheduled event for this port.
      trigger_t* input_port_action = action_for_port(port_id)->trigger;
      if (lf_tag_compare(actual_tag, input_port_action->last_known_status_tag) <= 0) {
        actual_tag = input_port_action->last_known_status_tag;
        actual_tag.microstep++;
      }
    }
#endif // FEDERATED_DECENTRALIZED
       // The following will update the input_port_action->last_known_status_tag.
       // For decentralized coordination, this is needed to unblock the STAA.
    update_last_known_status_on_input_port(env, actual_tag, port_id, true);

    // If the current time >= stop time, discard the message.
    // But only if the stop time is not equal to the start time!
    if (lf_tag_compare(env->current_tag, env->stop_tag) >= 0 && env->execution_started) {
      lf_print_error("Received message too late. Already at stop tag.\n"
                     "    Current tag is " PRINTF_TAG " and intended tag is " PRINTF_TAG ".\n"
                     "    Discarding message and closing the network connection.",
                     env->current_tag.time - start_time, env->current_tag.microstep, intended_tag.time - start_time,
                     intended_tag.microstep);
      // The token was freshly allocated by _lf_new_token with ref_count 0 and was never
      // scheduled, so _lf_done_using would incorrectly treat it as already freed.
      // Use _lf_free_token directly, which handles ref_count == 0 correctly.
// lines 1305-1420

/**
 * @brief Thread handling setting the known absent status of input ports.
 *
 * For the code-generated array of STAA offsets `staa_lst`, which is sorted by STAA offset,
 * wait for physical time to advance to the current time plus the STAA offset,
 * then set the absent status of the input ports associated with the STAA.
 * Then wait for current time to advance and start over.
 */
#ifdef FEDERATED_DECENTRALIZED
static void* update_ports_from_staa_offsets(void* args) {
  (void)args;
  initialize_lf_thread_id();
  if (staa_lst_size == 0)
    return NULL; // Nothing to do.
  // NOTE: Using only the top-level environment, which is the one that deals with network
  // input ports.
  environment_t* env;
  _lf_get_environments(&env);
  LF_MUTEX_LOCK(&env->mutex);
  while (!_lf_termination_executed) {
    LF_PRINT_DEBUG("**** (update thread) starting");
    tag_t tag_when_started_waiting = lf_tag(env);
    for (size_t i = 0; i < staa_lst_size; ++i) {
      staa_t* staa_elem = staa_lst[i];
      // The staa_elem is adjusted in the code generator to have subtracted the delay on the
      // connection. The list is sorted in increasing order of adjusted STAA offsets. We need to add
      // the lf_fed_STA_offset to the wait time and guard against overflow. Skip this if the current
      // tag is the dynamically determined stop time (due to a call to lf_request_stop()).  This is
      // indicated by a stop_tag with microstep greater than 0.
      interval_t wait_time = 0;
      if (lf_tag_compare(env->current_tag, env->stop_tag) != 0 || env->stop_tag.microstep == 0) {
        wait_time = lf_time_add(staa_elem->STAA, lf_fed_STA_offset);
      }
      instant_t wait_until_time = lf_time_add(env->current_tag.time, wait_time);
      LF_PRINT_DEBUG("**** (update thread) wait_until_time: " PRINTF_TIME, wait_until_time - lf_time_start());

      // The wait_until call will release the env->mutex while it is waiting.
      // However, it will not release the env->mutex if the wait time is too small.
      // At the cost of a small additional delay in deciding a port is absent,
      // we require a minimum wait time here.  Note that zero-valued STAAs are
      // included, and STA might be zero or very small.
      // In this case, this thread will fail to ever release the environment mutex.
      // This causes chaos.  The MIN_SLEEP_DURATION is the smallest amount of time
      // that wait_until will actually wait. Note that this strategy does not
      // block progress of any execution that is actually processing events.
      // It only slightly delays the decision that an event is absent, and only
      // if the STAA and STA are extremely small.
      if (wait_time < 5 * MIN_SLEEP_DURATION) {
        wait_until_time += 5 * MIN_SLEEP_DURATION;
      }
      // Before waiting, immediately resolve ports whose upstream transient is absent.
      // These do not need to wait for the STAA timeout.
      for (size_t j = 0; j < staa_elem->num_actions; ++j) {
        lf_action_base_t* input_port_action = staa_elem->actions[j];
        int src = input_port_action->source_id;

        bool upstream_is_absent_transient = _fed.upstream_fed_is_transient[src] && !_fed.upstream_fed_is_connected[src];
        if (upstream_is_absent_transient) { //} && input_port_action->trigger->status == unknown) {
          input_port_action->trigger->status = absent;
          LF_PRINT_DEBUG("**** (update thread) Transient absent, marking port absent at tag " PRINTF_TAG,
                         lf_tag(env).time - start_time, lf_tag(env).microstep);
          update_last_known_status_on_input_port(env, lf_tag(env), id_of_action(input_port_action), false);
          lf_cond_broadcast(&lf_port_status_changed);
        }
      }
      while (!_lf_termination_executed && a_port_is_unknown(staa_elem)) {
        LF_PRINT_DEBUG("**** (update thread) waiting until: " PRINTF_TIME, wait_until_time - lf_time_start());
        if (wait_until(wait_until_time, &lf_port_status_changed)) {
          // Specified timeout time was reached.
          // If the current tag has changed, start over.
          if (lf_tag_compare(lf_tag(env), tag_when_started_waiting) != 0) {
            break;
          }
          /* Possibly useful for debugging:
          tag_t current_tag = lf_tag(env);
          LF_PRINT_DEBUG("**** (update thread) Assuming absent! " PRINTF_TAG, current_tag.time -
          lf_time_start(), current_tag.microstep); LF_PRINT_DEBUG("**** (update thread) Lag is "
          PRINTF_TIME, current_tag.time - lf_time_physical()); LF_PRINT_DEBUG("**** (update thread)
          Wait until time is " PRINTF_TIME, wait_until_time - lf_time_start());
          */

          // Mark input ports absent.
          for (size_t j = 0; j < staa_elem->num_actions; ++j) {
            lf_action_base_t* input_port_action = staa_elem->actions[j];
            if (input_port_action->trigger->status == unknown) {
              input_port_action->trigger->status = absent;
              LF_PRINT_DEBUG("**** (update thread) Assuming port absent at tag " PRINTF_TAG,
                             lf_tag(env).time - start_time, lf_tag(env).microstep);
              update_last_known_status_on_input_port(env, lf_tag(env), id_of_action(input_port_action), false);
              lf_cond_broadcast(&lf_port_status_changed);
            }
          }
        }
        // If the tag has advanced, start over.
        if (lf_tag_compare(lf_tag(env), tag_when_started_waiting) != 0)
          break;
      }
      // If the tag has advanced, start over.
      if (_lf_termination_executed || lf_tag_compare(lf_tag(env), tag_when_started_waiting) != 0)
        break;
    }
    // If the tag has advanced, start over.
    if (_lf_termination_executed || lf_tag_compare(lf_tag(env), tag_when_started_waiting) != 0)
      continue;

    // At this point, the current tag is the same as when we started waiting
    // and all ports should be known, and hence max_level_allowed_to_advance
    // should be INT_MAX.  Check this to prevent an infinite wait.
    if (max_level_allowed_to_advance != INT_MAX) {
      // If this occurs, then the current tag advanced during a wait.
      // Some ports may have been reset to uknown during that wait, in which case,
      // it would be huge mistake to enter the wait for a new tag below because the
      // program will freeze.  First, check whether any ports are unknown:
      bool port_unknown = false;
      for (size_t i = 0; i < staa_lst_size; ++i) {
// lines 3366-3394

const char* lf_get_federation_id() { return federation_metadata.federation_id; }

#ifdef FEDERATED_DECENTRALIZED
instant_t lf_wait_until_time(tag_t tag) {
  instant_t result = tag.time; // Default.

  // Do not add the STA if the tag is the starting tag.
  if (tag.time != start_time || tag.microstep != 0u) {

    // Apply the STA to the logical time, but only if at least one network input port is not known
    // up to this tag. Subtract one microstep because it is sufficient to commit to a tag if the
    // input ports are known up to one microstep earlier.
    if (tag.microstep > 0) {
      tag.microstep--;
    } else {
      tag.microstep = UINT_MAX;
      tag.time -= 1;
    }

    if (!inputs_known_to(tag)) {
      result = lf_time_add(result, lf_fed_STA_offset);
    }
  }
  return result;
}
#endif // FEDERATED_DECENTRALIZED

#endif // FEDERATED
```
