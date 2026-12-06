# reactor-c: timers at start, next tag, starvation, deadlines, lf_check_deadline, lf_update_deadline

> Source: https://github.com/lf-lang/reactor-c (branch main): core/reactor_common.c, core/threaded/reactor_threaded.c, core/reactor.c, core/environment.c, lib/schedule.c, core/threaded/scheduler_GEDF_NP.c
> Collected: 2026-12-06
> Published: Unknown

Excerpts only (verbatim), for features 005, 006, 008 and 009.

## core/reactor_common.c: `_lf_initialize_timer`

```c
bool _lf_initialize_timer(environment_t* env, trigger_t* timer) {
  bool result = false;
  assert(env != GLOBAL_ENVIRONMENT);
  interval_t delay = 0;

#ifdef MODAL_REACTORS
  // Suspend all timer events that start in inactive mode
  if (!_lf_mode_is_active(timer->mode)) {
    // FIXME: The following check might not be working as
    // intended
    // && (timer->offset != 0 || timer->period != 0)) {
    event_t* e = lf_get_new_event(env);
    e->trigger = timer;
    e->base.tag = (tag_t){.time = lf_time_logical(env) + timer->offset, .microstep = 0};
    _lf_add_suspended_event(e);
    return result;
  }
#endif
  if (timer->offset == 0) {
    for (int i = 0; i < timer->number_of_reactions; i++) {
      _lf_trigger_reaction(env, timer->reactions[i], -1);
      result = true;
      tracepoint_schedule(env, timer, 0LL); // Trace even though schedule is not called.
    }
    if (timer->period == 0) {
      return result;
    } else {
      // Schedule at t + period.
      delay = timer->period;
    }
  } else {
    // Schedule at t + offset.
    delay = timer->offset;
  }

  // Get an event_t struct to put on the event queue.
  // Recycle event_t structs, if possible.
  tag_t next_tag = (tag_t){.time = lf_time_logical(env) + delay, .microstep = 0};
  // Do not schedule the next event if it is after the timeout.
  if (!lf_is_tag_after_stop_tag(env, next_tag)) {
    event_t* e = lf_get_new_event(env);
    e->trigger = timer;
    e->base.tag = next_tag;
    // NOTE: No lock is being held. Assuming this only happens at startup.
    pqueue_tag_insert(env->event_q, (pqueue_tag_element_t*)e);
    tracepoint_schedule(env, timer, delay); // Trace even though schedule is not called.
  }
  return result;
}
```

## core/environment.c: the stop tag is set before the timers are initialized

```c
void environment_init_tags(environment_t* env, instant_t start_time, interval_t duration) {
  // Current tag and start tag of the environment is initialized.
  env->current_tag = (tag_t){.time = start_time, .microstep = 0};
  env->start_tag = (tag_t){.time = start_time, .microstep = 0};
  env->duration = duration;

  if (duration >= 0LL) {
    // A duration has been specified. Calculate the stop time.
    env->stop_tag.time = lf_time_add(env->start_tag.time, env->duration);
    env->stop_tag.microstep = 0;
  } else {
    env->stop_tag = (tag_t)FOREVER_TAG_INITIALIZER;
  }
}
```

## core/reactor_common.c: `lf_set_stop_tag`, `lf_is_tag_after_stop_tag`, `lf_combine_deadline_and_level`

```c
void lf_set_stop_tag(environment_t* env, tag_t tag) {
  assert(env != GLOBAL_ENVIRONMENT);
  if (lf_tag_compare(tag, env->stop_tag) < 0) {
    env->stop_tag = tag;
  }
}

bool lf_is_tag_after_stop_tag(environment_t* env, tag_t tag) {
  assert(env != GLOBAL_ENVIRONMENT);
  return (lf_tag_compare(tag, env->stop_tag) > 0);
}
index_t lf_combine_deadline_and_level(interval_t deadline, int level) {
  if (deadline > (interval_t)(ULLONG_MAX >> 16))
    return ((ULLONG_MAX >> 16) << 16) | level;
  else
    return (deadline << 16) | level;
}
```

## core/threaded/reactor_threaded.c: `get_next_event_tag` and starvation in `_lf_next_locked`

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
}
...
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
```

## core/threaded/reactor_threaded.c: deadline check when a worker starts a reaction

```c
static bool _lf_worker_handle_deadline_violation_for_reaction(environment_t* env, int worker_number,
                                                              reaction_t* reaction) {
  assert(env != GLOBAL_ENVIRONMENT);

  bool violation_occurred = false;
  // If the reaction has a deadline, compare to current physical time
  // and invoke the deadline violation reaction instead of the reaction function
  // if a violation has occurred. Note that the violation reaction will be invoked
  // at most once per logical time value. If the violation reaction triggers the
  // same reaction at the current time value, even if at a future superdense time,
  // then the reaction will be invoked and the violation reaction will not be invoked again.
  if (reaction->deadline >= 0LL) {
    // Get the current physical time.
    instant_t physical_time = lf_time_physical();
    // Check for deadline violation.
    if (reaction->deadline == 0 || physical_time > lf_time_add(env->current_tag.time, reaction->deadline)) {
      // Deadline violation has occurred.
      tracepoint_reaction_deadline_missed(env, reaction, worker_number);
      violation_occurred = true;
      // Invoke the local handler, if there is one.
      tracepoint_reaction_starts(env, reaction, worker_number);
      reaction_function_t handler = reaction->deadline_violation_handler;
      if (handler != NULL) {
        LF_PRINT_LOG("Worker %d: Deadline violation. Invoking deadline handler.", worker_number);
        (*handler)(reaction->self);

        // If the reaction produced outputs, put the resulting
        // triggered reactions into the queue or execute them directly if possible.
        schedule_output_reactions(env, reaction, worker_number, true);
        // Remove the reaction from the executing queue.
      }
      tracepoint_reaction_ends(env, reaction, worker_number);
    }
  }
```

## core/reactor.c (single-threaded): the same check

```c
    // If the reaction has a deadline, compare to current physical time
    // and invoke the deadline violation reaction instead of the reaction function
    // if a violation has occurred. Note that the violation reaction will be invoked
    // at most once per logical time value. If the violation reaction triggers the
    // same reaction at the current time value, even if at a future superdense time,
    // then the reaction will be invoked and the violation reaction will not be invoked again.
    if (reaction->deadline >= 0LL) {
      // Get the current physical time.
      instant_t physical_time = lf_time_physical();
      // FIXME: These comments look outdated. We may need to update them.
      // Check for deadline violation.
      // There are currently two distinct deadline mechanisms:
      // local deadlines are defined with the reaction;
      // container deadlines are defined in the container.
      // They can have different deadlines, so we have to check both.
      // Handle the local deadline first.
      if (reaction->deadline == 0 || physical_time > lf_time_add(env->current_tag.time, reaction->deadline)) {
        LF_PRINT_LOG("Deadline violation. Invoking deadline handler.");
        tracepoint_reaction_deadline_missed(env, reaction, 0);
        // Deadline violation has occurred.
        violation = true;
        // Invoke the local handler, if there is one.
        tracepoint_reaction_starts(env, reaction, 0);
        reaction_function_t handler = reaction->deadline_violation_handler;
        if (handler != NULL) {
          (*handler)(reaction->self);
          // If the reaction produced outputs, put the resulting
          // triggered reactions into the queue.
          schedule_output_reactions(env, reaction, 0, true);
```

## lib/schedule.c: `lf_check_deadline`, `lf_update_deadline`

```c
/**
 * Check the deadline of the currently executing reaction against the
 * current physical time. If the deadline has passed, invoke_deadline_handler parameter is set true,
 * and there is a deadline handler, invoke the deadline handler and return true.
 * Otherwise, return false.
 *
 * @param self The self struct of the reactor.
 * @param invoke_deadline_handler When this is set true, also invoke deadline
 *  handler if the deadline has passed and there is a deadline handler.
 * @return True if the specified deadline has passed and false otherwise.
 */
bool lf_check_deadline(void* self, bool invoke_deadline_handler) {
  reaction_t* reaction = ((self_base_t*)self)->executing_reaction;
  if (reaction->deadline != NEVER &&
      lf_time_physical() > (lf_time_logical(((self_base_t*)self)->environment) + reaction->deadline)) {
    if (invoke_deadline_handler) {
      reaction->deadline_violation_handler(self);
    }
    return true;
  }
  return false;
}

void lf_update_deadline(void* self, interval_t updated_deadline) {
  LF_PRINT_DEBUG("lf_update_deadline: update deadline to " PRINTF_TIME ".", updated_deadline);
  reaction_t* reaction = ((self_base_t*)self)->executing_reaction;
  if (reaction != NULL) {
    reaction->deadline = updated_deadline;
  }
}
```

## core/threaded/scheduler_GEDF_NP.c: header

```c
/**
 * @file
 * @author Soroush Bateni
 * @author Edward A. Lee
 * @author Marten Lohstroh
 *
 * @brief Global Earliest Deadline First (GEDF) non-preemptive scheduler for the
 * threaded runtime of the C target of Lingua Franca.
 *
 * At each tag, this scheduler prioritizes reactions with the smallest (inferred) deadline.
 * An inferred deadline for reaction _R_ is either an explicitly declared deadline or the declared deadline of
 * a reaction that depends on _R_. This scheduler is non-preemptive, meaning that once a worker thread starts
 * executing a reaction, it will execute that reaction to completion. The underlying thread scheduler, of
 * course, could preempt the execution in favor of some other worker thread.
 * This scheduler does not take into account execution times of reactions.
 * Moreover, it does not prioritize reactions across distinct tags.
 */
#include "lf_types.h"

#if SCHEDULER == SCHED_GEDF_NP
```
