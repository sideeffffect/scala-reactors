# reactor-c modes.c: mode transitions, startup/reset/shutdown in modes

> Source: https://github.com/lf-lang/reactor-c/blob/cce628a82ddcb5d249f80e8bc19400070c5726c9/core/modal_models/modes.c
> Collected: 2026-12-06
> Published: Unknown (main branch at commit cce628a)

_Note: Verbatim code: flag definitions, `_lf_handle_mode_startup_reset_reactions`, `_lf_handle_mode_shutdown_reactions` and `_lf_process_mode_changes`; license header and other functions removed._

```c

// Bit masks for the internally used flags on modes
#define _LF_MODE_FLAG_MASK_ACTIVE (1 << 0)
#define _LF_MODE_FLAG_MASK_NEEDS_STARTUP (1 << 1)
#define _LF_MODE_FLAG_MASK_HAD_STARTUP (1 << 2)
#define _LF_MODE_FLAG_MASK_NEEDS_RESET (1 << 3)

// ...
 */
void _lf_handle_mode_startup_reset_reactions(environment_t* env, reaction_t** startup_reactions,
                                             int startup_reactions_size, reaction_t** reset_reactions,
                                             int reset_reactions_size, reactor_mode_state_t* states[],
                                             int states_size) {
  // Handle startup reactions
  if (env->modes->triggered_reactions_request & _LF_MODE_FLAG_MASK_NEEDS_STARTUP) {
    if (startup_reactions != NULL) {
      for (int i = 0; i < startup_reactions_size; i++) {
        reaction_t* reaction = startup_reactions[i];
        if (reaction->mode != NULL) {
          if (reaction->status == inactive && _lf_mode_is_active(reaction->mode) &&
              reaction->mode->flags & _LF_MODE_FLAG_MASK_NEEDS_STARTUP) {
            // Trigger reaction if not already triggered, is active,
            // and requires startup
            _lf_trigger_reaction(env, reaction, -1);
          }
        }
      }
    }
  }

  // Handle reset reactions
  if (env->modes->triggered_reactions_request & _LF_MODE_FLAG_MASK_NEEDS_RESET) {
    if (reset_reactions != NULL) {
      for (int i = 0; i < reset_reactions_size; i++) {
        reaction_t* reaction = reset_reactions[i];
        if (reaction->mode != NULL) {
          if (reaction->status == inactive && _lf_mode_is_active(reaction->mode) &&
              reaction->mode->flags & _LF_MODE_FLAG_MASK_NEEDS_RESET) {
            // Trigger reaction if not already triggered, is active,
            // and requires reset
            _lf_trigger_reaction(env, reaction, -1);
          }
        }
      }
    }
  }

  // Reset the flags in all active modes.
  // Hence, register that a mode had a startup even if there are no startup
  // reactions to make sure that shutdown is executed properly.
  for (int i = 0; i < states_size; i++) {
    reactor_mode_state_t* state = states[i];
    if (state != NULL && _lf_mode_is_active(state->current_mode)) {
      // Clear and save execution of startup for shutdown
      if (state->current_mode->flags & _LF_MODE_FLAG_MASK_NEEDS_STARTUP) {
        state->current_mode->flags |= _LF_MODE_FLAG_MASK_HAD_STARTUP;
        state->current_mode->flags &= ~_LF_MODE_FLAG_MASK_NEEDS_STARTUP;
      }

      // Clear reset flag
      state->current_mode->flags &= ~_LF_MODE_FLAG_MASK_NEEDS_RESET;
    }
  }

  // Clear request
  env->modes->triggered_reactions_request = 0;
}

/**
 * Handles the triggering of shutdown reactions INSIDE modes.
 * Shutdown reactions are triggered at program's end for those modes that had a
 * startup and will bypass mode inactivity.
 *
 * This function is supposed to be called from the function:
 * _lf_trigger_shutdown_reactions() in reactor_common.c.
 *
 * The generated functions must handle all shutdown reactions outside
 * of modes, as these are excluded here.
 *
 * @param shutdown_reactions An array of all shutdown reactions
 * @param shutdown_reactions_size
 *
 */
void _lf_handle_mode_shutdown_reactions(environment_t* env, reaction_t** shutdown_reactions,
                                        int shutdown_reactions_size) {
  if (shutdown_reactions != NULL) {
    for (int i = 0; i < shutdown_reactions_size; i++) {
      reaction_t* reaction = shutdown_reactions[i];
      if (reaction->mode != NULL) {
        if (reaction->mode->flags & _LF_MODE_FLAG_MASK_HAD_STARTUP) { // if mode had startup
          // Release the reaction from its association with the mode.
          // This will effectively bypass the mode activity check.
          // This assumes that the reaction will never be trigger/used after shutdown.
          // If that is not the case, a temporary bypassing mechanism should be implemented.
          reaction->mode = NULL;

          if (reaction->status == inactive) {
            // Trigger reaction if not already triggered
            _lf_trigger_reaction(env, reaction, -1);
          }
        }
      }
    }
  }
}

/**
 * Perform transitions in all modal reactors.
 *
 * @param state An array of all mode states in modal reactor instances,
 *      which must be ordered hierarchically, where an enclosing mode must come before the inner mode.
 * @param states_size
 * @param reset_data A list of initial values for reactor state variables that should be automatically reset.
 * @param reset_data_size
 * @param timer_triggers Array of pointers to timer triggers.
 * @param timer_triggers_size
 */
void _lf_process_mode_changes(environment_t* env, reactor_mode_state_t* states[], int states_size,
                              mode_state_variable_reset_data_t reset_data[], int reset_data_size,
                              trigger_t* timer_triggers[], int timer_triggers_size) {
  bool transition = false; // any mode change in this step

  // Detect mode changes (top down for hierarchical reset)
  for (int i = 0; i < states_size; i++) {
    reactor_mode_state_t* state = states[i];
    if (state != NULL) {
      // Hierarchical reset: if this mode has parent that is entered in
      // this step with a reset this reactor has to enter its initial mode
      if (state->parent_mode != NULL && state->parent_mode->state != NULL &&
          state->parent_mode->state->next_mode == state->parent_mode &&
          state->parent_mode->state->mode_change == reset_transition) {
        // Reset to initial state.
        state->next_mode = state->initial_mode;
        // Enter with reset, to cascade it further down.
        state->mode_change = reset_transition;
        LF_PRINT_DEBUG("Modes: Hierarchical mode reset to %s when entering %s.", state->initial_mode->name,
                       state->parent_mode->name);
      }

      // Handle effect of entering next mode
      if (state->next_mode != NULL) {
        LF_PRINT_DEBUG("Modes: Transition to %s.", state->next_mode->name);
        transition = true;

        if (state->mode_change == reset_transition) {
          // Reset state variables (if explicitly requested for automatic reset).
          // The generated code will not register all state variables by default.
          // Usually the reset trigger is used.
          for (int j = 0; j < reset_data_size; j++) {
            mode_state_variable_reset_data_t data = reset_data[j];
            if (data.mode == state->next_mode) {
              LF_PRINT_DEBUG("Modes: Reseting state variable.");
              memcpy(data.target, data.source, data.size);
            }
          }

          // Handle timers that have a period of 0. These timers will only trigger
          // once and will not be on the event_q after their initial triggering.
          // Therefore, the logic above cannot handle these timers. We need
          // to trigger these timers manually if there is a reset transition.
          for (int j = 0; j < timer_triggers_size; j++) {
            trigger_t* timer = timer_triggers[j];
            if (timer->period == 0 && timer->mode == state->next_mode) {
              lf_schedule_trigger(env, timer, timer->offset, NULL);
            }
          }
        }

        // Reset/Reactivate previously suspended events of next state
        _lf_suspended_event_t* suspended_event = _lf_suspended_events_head;
        while (suspended_event != NULL) {
          event_t* event = suspended_event->event;
          if (event != NULL && event->trigger != NULL && event->trigger->mode == state->next_mode) {
            if (state->mode_change == reset_transition) { // Reset transition
              if (event->trigger->is_timer) {             // Only reset timers
                trigger_t* timer = event->trigger;

                LF_PRINT_DEBUG("Modes: Re-enqueuing reset timer.");
                // Reschedule the timer with no additional delay.
                // This will take care of super dense time when offset is 0.
                lf_schedule_trigger(env, timer, event->trigger->offset, NULL);
              }
              // No further processing; drops all events upon reset (timer event was recreated by schedule and original
              // can be removed here)
            } else if (state->next_mode != state->current_mode &&
                       event->trigger != NULL) { // History transition to a different mode
              // Remaining time that the event would have been waiting before mode was left
              instant_t local_remaining_delay =
                  event->base.tag.time -
                  (state->next_mode->deactivation_time != 0 ? state->next_mode->deactivation_time : lf_time_start());
              tag_t current_logical_tag = env->current_tag;

              // Reschedule event with original local delay
              LF_PRINT_DEBUG("Modes: Re-enqueuing event with a suspended delay of " PRINTF_TIME
                             " (previous TTH: " PRINTF_TIME ", Mode suspended at: " PRINTF_TIME ").",
                             local_remaining_delay, event->base.tag.time, state->next_mode->deactivation_time);
              tag_t schedule_tag = {.time = current_logical_tag.time + local_remaining_delay,
                                    .microstep = (local_remaining_delay == 0 ? current_logical_tag.microstep + 1 : 0)};
              _lf_schedule_at_tag(env, event->trigger, schedule_tag, event->token);
            }
            // This event is being dropped. When history rescheduling passed
            // its token to _lf_schedule_at_tag, that call kept its own
            // reference. Release the reference this event still holds.
            _lf_done_using(event->token);
            lf_recycle_event(env, event);

            // Remove suspended event and continue
            suspended_event = _lf_remove_suspended_event(suspended_event);
          } else {
            suspended_event = suspended_event->next;
          }
        }
      }
    }
  }

  // Handle leaving active mode in all states
  if (transition) {
    // Set new active mode and clear mode change flags
    // (top down for correct active flags)
    for (int i = 0; i < states_size; i++) {
      reactor_mode_state_t* state = states[i];
      if (state != NULL) {
        // Clear cached active flag on active state, because
        // parent activity might have changed or active state may change.
        state->current_mode->flags &= ~_LF_MODE_FLAG_MASK_ACTIVE;

        // Apply transition effect
        if (state->next_mode != NULL) {
          // Save time when mode was left to handle suspended events in the future
          state->current_mode->deactivation_time = lf_time_logical(env);

          // Apply transition
          state->current_mode = state->next_mode;

          // Trigger startup reactions if entered first time
          if (!(state->current_mode->flags & _LF_MODE_FLAG_MASK_HAD_STARTUP)) {
            state->current_mode->flags |= _LF_MODE_FLAG_MASK_NEEDS_STARTUP;
          }

          // Trigger reset reactions
          if (state->mode_change == reset_transition) {
            state->current_mode->flags |= _LF_MODE_FLAG_MASK_NEEDS_RESET;
          } else {
            // Needs to be cleared because flag could be there from previous
            // entry (with subsequent inactivity) which is now obsolete
            state->current_mode->flags &= ~_LF_MODE_FLAG_MASK_NEEDS_RESET;
          }

          state->next_mode = NULL;
          state->mode_change = no_transition;
        }

        // Compute new cached activity flag
        if (_lf_mode_is_active(state->parent_mode)) {
          // If there is no enclosing or the parent is marked active,
          // then set active flag on active mode
          state->current_mode->flags |= _LF_MODE_FLAG_MASK_ACTIVE;

          // Register execution of special triggers
          // This is not done when setting the flag because actual triggering
          // might be delayed by parent mode inactivity.
          env->modes->triggered_reactions_request |=
              state->current_mode->flags & (_LF_MODE_FLAG_MASK_NEEDS_STARTUP | _LF_MODE_FLAG_MASK_NEEDS_RESET);
        }
      }
    }

    // Retract all events from the event queue that are associated with now inactive modes
    if (env->event_q != NULL) {
      size_t q_size = pqueue_tag_size(env->event_q);
      if (q_size > 0) {
```
