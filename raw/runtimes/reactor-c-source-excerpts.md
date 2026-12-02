# reactor-c runtime: source excerpts (core data structures, main loop, schedulers)

> Source: https://github.com/lf-lang/reactor-c (commit abbf0aaf468af55f298e1ae4816156e9f7552784, files under core/, include/, lib/)
> Collected: 2026-12-02
> Published: Unknown (repository HEAD as of 2026-11-13)

Verbatim excerpts. Comments, blank lines, and some debug-print lines are removed with `gcc -fpreprocessed -E`; code is otherwise unchanged. File paths are relative to the repository root. License: BSD-2-Clause.

## include/core/lf_types.h (types)

```c
typedef enum { defer, drop, replace, update } lf_spacing_policy_t;
typedef enum { absent = false, present = true, unknown } port_status_t;
typedef enum { inactive = 0, queued, running } reaction_status_t;
typedef int trigger_handle_t;
#ifndef string
typedef char* string;
#else
#warning "string typedef has been previously given."
#endif
typedef pqueue_pri_t index_t;
typedef void (*reaction_function_t)(void*);
typedef struct trigger_t trigger_t;
typedef struct reaction_t reaction_t;
struct reaction_t {
  reaction_function_t function;
  void* self;
  int number;
  index_t index;
  size_t pos;
  reaction_t* last_enabling_reaction;
  size_t num_outputs;
  bool** output_produced;
  int* triggered_sizes;
  trigger_t*** triggers;
  reaction_status_t status;
  interval_t deadline;
  bool is_STP_violated;
  reaction_function_t deadline_violation_handler;
  reaction_function_t STP_handler;
  bool is_an_input_reaction;
  size_t worker_affinity;
  const char* name;
  reactor_mode_t* mode;
};
typedef struct event_t event_t;
struct event_t {
  pqueue_tag_element_t base;
  trigger_t* trigger;
  lf_token_t* token;
#ifdef FEDERATED
  tag_t intended_tag;
#endif
};
struct trigger_t {
  token_template_t tmplt;
  reaction_t** reactions;
  int number_of_reactions;
  bool is_timer;
  interval_t offset;
  interval_t period;
  bool is_physical;
  tag_t last_tag;
  lf_spacing_policy_t policy;
  port_status_t status;
  reactor_mode_t* mode;
#ifdef FEDERATED
  tag_t last_known_status_tag;
  tag_t intended_tag;
  instant_t physical_time_of_arrival;
#endif
};
typedef struct allocation_record_t {
  void* allocated;
  struct allocation_record_t* next;
} allocation_record_t;
typedef struct environment_t environment_t;
typedef struct self_base_t {
  struct allocation_record_t* allocations;
  struct reaction_t* executing_reaction;
  environment_t* environment;
  char* name;
  char* full_name;
  self_base_t* parent;
#if !defined(LF_SINGLE_THREADED)
  void* reactor_mutex;
#endif
#if defined(MODAL_REACTORS)
  reactor_mode_state_t _lf__mode_state;
#endif
} self_base_t;
typedef struct {
  token_template_t tmplt;
  bool is_present;
  trigger_t* trigger;
  self_base_t* parent;
  bool has_value;
  int source_id;
} lf_action_base_t;
typedef struct {
  trigger_t* trigger;
} lf_action_internal_t;
typedef struct {
  lf_sparse_io_record_t* sparse_record;
  int destination_channel;
  int num_destinations;
  self_base_t* source_reactor;
} lf_port_internal_t;
#endif
```

## include/core/environment.h (environment_t)

```c
typedef struct environment_t {
  bool initialized;
  bool execution_started;
  char* name;
  int id;
  tag_t current_tag;
  tag_t start_tag;
  tag_t stop_tag;
  interval_t duration;
  pqueue_tag_t* event_q;
  pqueue_tag_t* recycle_q;
  bool** is_present_fields;
  int is_present_fields_size;
  bool** is_present_fields_abbreviated;
  int is_present_fields_abbreviated_size;
  vector_t sparse_io_record_sizes;
  trigger_handle_t _lf_handle;
  trigger_t** timer_triggers;
  int timer_triggers_size;
  reaction_t** startup_reactions;
  int startup_reactions_size;
  reaction_t** shutdown_reactions;
  int shutdown_reactions_size;
  reaction_t** reset_reactions;
  int reset_reactions_size;
  mode_environment_t* modes;
  int watchdogs_size;
  watchdog_t** watchdogs;
  int worker_thread_count;
#if defined(LF_SINGLE_THREADED)
  pqueue_t* reaction_q;
#else
  int num_workers;
  int num_added_workers;
  lf_thread_t* thread_ids;
  lf_mutex_t mutex;
  lf_cond_t event_q_changed;
  lf_scheduler_t* scheduler;
  lf_tag_advancement_barrier_t barrier;
  lf_cond_t global_tag_barrier_requestors_reached_zero;
  lf_async_state_t* async_waiters;
  int num_async_port_waiters;
  lf_async_state_t* async_deferred;
  lf_async_physical_owner_t* async_physical_owners;
  int num_async_threads;
  int num_async_suspended;
#endif
#if defined(FEDERATED)
  tag_t** _lf_intended_tag_fields;
  int _lf_intended_tag_fields_size;
  bool need_to_send_LTC;
#endif
#ifdef LF_ENCLAVES
  enclave_info_t* enclave_info;
#endif
} environment_t;
```

## include/core/utils/util.h (LF_LEVEL)

```c
#define LF_LEVEL(index) (index & 0xffffLL)
```

## core/reactor_common.c lf_combine_deadline_and_level

```c
index_t lf_combine_deadline_and_level(interval_t deadline, int level) {
  if (deadline > (interval_t)(ULLONG_MAX >> 16))
    return ((ULLONG_MAX >> 16) << 16) | level;
  else
    return (deadline << 16) | level;
}
```

## core/reactor_common.c _lf_start_time_step

```c
void _lf_start_time_step(environment_t* env) {
  assert(env != GLOBAL_ENVIRONMENT);
  if (!env->execution_started) {
    return;
  }
  LF_PRINT_LOG("--------- Env: %u Start time step at tag " PRINTF_TAG ".", env->id, env->current_tag.time - start_time,
               env->current_tag.microstep);
  _lf_free_token_copies();
  bool** is_present_fields = env->is_present_fields_abbreviated;
  int size = env->is_present_fields_abbreviated_size;
  if (env->is_present_fields_abbreviated_size > env->is_present_fields_size) {
    size = env->is_present_fields_size;
    is_present_fields = env->is_present_fields;
  }
  for (int i = 0; i < size; i++) {
    *is_present_fields[i] = false;
  }
  if (env->sparse_io_record_sizes.start != NULL) {
    for (size_t i = 0; i < vector_size(&env->sparse_io_record_sizes); i++) {
      int** sizep = (int**)vector_at(&env->sparse_io_record_sizes, i);
      if (sizep != NULL && *sizep != NULL) {
        **sizep = 0;
      }
    }
  }
  env->is_present_fields_abbreviated_size = 0;
#ifdef FEDERATED
  environment_t* envs;
  _lf_get_environments(&envs);
  if (env == envs) {
#ifdef FEDERATED_DECENTRALIZED
    for (int i = 0; i < env->is_present_fields_size; i++) {
      *env->_lf_intended_tag_fields[i] = NEVER_TAG;
    }
#endif
#ifdef FEDERATED_CENTRALIZED
    env->need_to_send_LTC = false;
#endif
    lf_reset_status_fields_on_input_port_triggers();
  }
#endif
}
```

## core/reactor_common.c _lf_pop_events

```c
void _lf_pop_events(environment_t* env) {
  assert(env != GLOBAL_ENVIRONMENT);
#ifdef MODAL_REACTORS
  _lf_handle_mode_triggered_reactions(env);
#endif
  event_t* event = (event_t*)pqueue_tag_peek(env->event_q);
  while (event != NULL && lf_tag_compare(event->base.tag, env->current_tag) == 0) {
    event = (event_t*)pqueue_tag_pop(env->event_q);
    if (event->trigger == NULL) {
      LF_PRINT_DEBUG("Popped dummy event from the event queue.");
      lf_recycle_event(env, event);
      event = (event_t*)pqueue_tag_peek(env->event_q);
      continue;
    }
#ifdef MODAL_REACTORS
    if (!_lf_mode_is_active(event->trigger->mode)) {
      lf_print_warning(
          "Assumption violated. There is an event on the event queue that is associated to an inactive mode.");
    }
#endif
    lf_token_t* token = event->token;
#if !defined(LF_SINGLE_THREADED)
    if (env->async_waiters != NULL) {
      _lf_async_action_fired_locked(env, event->trigger);
    }
#endif
    for (int i = 0; i < event->trigger->number_of_reactions; i++) {
      reaction_t* reaction = event->trigger->reactions[i];
      if (reaction->status == inactive) {
#ifdef FEDERATED_DECENTRALIZED
        if (event->intended_tag.time != NEVER) {
          event->trigger->intended_tag = event->intended_tag;
          if (lf_tag_compare(event->intended_tag, env->current_tag) < 0) {
            reaction->is_STP_violated = true;
            LF_PRINT_LOG("Trigger %p has violated the reaction's STP offset. Intended tag: " PRINTF_TAG
                         ". Current tag: " PRINTF_TAG,
                         (void*)event->trigger, event->intended_tag.time - start_time, event->intended_tag.microstep,
                         env->current_tag.time - start_time, env->current_tag.microstep);
            if (lf_tag_compare(env->current_tag, event->trigger->last_known_status_tag) > 0) {
              event->trigger->last_known_status_tag = env->current_tag;
            }
          }
        }
#endif
#ifdef MODAL_REACTORS
        if (!_lf_mode_is_active(reaction->mode)) {
          LF_PRINT_DEBUG("Suppressing reaction %s due inactive mode.", reaction->name);
          continue;
        }
#endif
        LF_PRINT_DEBUG("Triggering reaction %s.", reaction->name);
        _lf_trigger_reaction(env, reaction, -1);
      } else {
        LF_PRINT_DEBUG("Reaction is already triggered: %s", reaction->name);
      }
    }
    event->trigger->status = present;
    if (event->trigger->is_timer && event->trigger->period > 0LL) {
      lf_schedule_trigger(env, event->trigger, event->trigger->period, NULL);
    } else {
      int ipfas = lf_atomic_fetch_add(&env->is_present_fields_abbreviated_size, 1);
      if (ipfas < env->is_present_fields_size) {
        env->is_present_fields_abbreviated[ipfas] = (bool*)&event->trigger->status;
      }
    }
    _lf_replace_template_token((token_template_t*)event->trigger, token);
    _lf_done_using(token);
    lf_recycle_event(env, event);
    event = (event_t*)pqueue_tag_peek(env->event_q);
  };
}
```

## core/reactor_common.c _lf_schedule_at_tag

```c
trigger_handle_t _lf_schedule_at_tag(environment_t* env, trigger_t* trigger, tag_t tag, lf_token_t* token) {
  assert(env != GLOBAL_ENVIRONMENT);
  tag_t current_logical_tag = env->current_tag;
  LF_PRINT_DEBUG("_lf_schedule_at_tag() called with tag " PRINTF_TAG " at tag " PRINTF_TAG ".", tag.time - start_time,
                 tag.microstep, current_logical_tag.time - start_time, current_logical_tag.microstep);
  if (lf_tag_compare(tag, current_logical_tag) <= 0 && env->execution_started) {
    lf_print_warning("_lf_schedule_at_tag(): requested to schedule an event at the current or past tag.");
    _lf_done_using(token);
    return -1;
  }
  if (token != NULL) {
    token->ref_count++;
    LF_PRINT_DEBUG("_lf_schedule_at_tag: Incremented ref_count of %p to %zu.", (void*)token, token->ref_count);
  }
  if (lf_is_tag_after_stop_tag(env, tag)) {
    lf_print_warning("_lf_schedule_at_tag: event time is past the timeout. Discarding event.");
    _lf_done_using(token);
    return -1;
  }
  event_t* e = lf_get_new_event(env);
  e->base.tag = tag;
  tracepoint_schedule(env, trigger, tag.time - current_logical_tag.time);
  e->trigger = trigger;
  e->token = token;
#ifdef FEDERATED_DECENTRALIZED
  e->intended_tag = trigger->intended_tag;
#endif
  event_t* found = (event_t*)pqueue_tag_find_equal_same_tag(env->event_q, (pqueue_tag_element_t*)e);
  if (found != NULL) {
    switch (trigger->policy) {
    case drop:
      if (found->token != token) {
        _lf_done_using(token);
      }
      lf_recycle_event(env, e);
      return 0;
      break;
    case replace:
      lf_replace_token(found, token);
      lf_recycle_event(env, e);
      return 0;
      break;
    default:
      tag.microstep++;
      e->base.tag = tag;
      if (lf_is_tag_after_stop_tag(env, tag)) {
        _lf_done_using(token);
        lf_recycle_event(env, e);
        return 0;
      }
    }
  }
  pqueue_tag_insert(env->event_q, (pqueue_tag_element_t*)e);
  trigger_handle_t return_value = env->_lf_handle++;
  if (env->_lf_handle < 0) {
    env->_lf_handle = 1;
  }
  return return_value;
}
```

## core/reactor_common.c _lf_invoke_reaction

```c
void _lf_invoke_reaction(environment_t* env, reaction_t* reaction, int worker) {
  assert(env != GLOBAL_ENVIRONMENT);
#if !defined(LF_SINGLE_THREADED)
  if (((self_base_t*)reaction->self)->reactor_mutex != NULL) {
    LF_MUTEX_LOCK((lf_mutex_t*)((self_base_t*)reaction->self)->reactor_mutex);
  }
#endif
  tracepoint_reaction_starts(env, reaction, worker);
  ((self_base_t*)reaction->self)->executing_reaction = reaction;
  reaction->function(reaction->self);
  ((self_base_t*)reaction->self)->executing_reaction = NULL;
  tracepoint_reaction_ends(env, reaction, worker);
#if !defined(LF_SINGLE_THREADED)
  if (((self_base_t*)reaction->self)->reactor_mutex != NULL) {
    LF_MUTEX_UNLOCK((lf_mutex_t*)((self_base_t*)reaction->self)->reactor_mutex);
  }
#endif
}
```

## core/reactor_common.c schedule_output_reactions

```c
void schedule_output_reactions(environment_t* env, reaction_t* reaction, int worker, bool allow_inline) {
  assert(env != GLOBAL_ENVIRONMENT);
  reaction_t* downstream_to_execute_now = NULL;
  int num_downstream_reactions = 0;
#ifdef FEDERATED_DECENTRALIZED
  bool inherited_STP_violation = reaction->is_STP_violated;
  LF_PRINT_DEBUG("Reaction %s has STP violation status: %d.", reaction->name, reaction->is_STP_violated);
#endif
  LF_PRINT_DEBUG("Env %u: There are %zu outputs from reaction %s.", env->id, reaction->num_outputs, reaction->name);
#if !defined(LF_SINGLE_THREADED)
  bool async_port_waiters =
      reaction->num_outputs > 0 && lf_atomic_val_compare_and_swap(&env->num_async_port_waiters, 0, 0) > 0;
#endif
  for (size_t i = 0; i < reaction->num_outputs; i++) {
    if (reaction->output_produced[i] != NULL && *(reaction->output_produced[i])) {
      LF_PRINT_DEBUG("Env %u: Output %zu has been produced.", env->id, i);
#if !defined(LF_SINGLE_THREADED)
      if (async_port_waiters) {
        _lf_async_port_set(env, reaction->output_produced[i]);
      }
#endif
      trigger_t** triggerArray = (reaction->triggers)[i];
      LF_PRINT_DEBUG("Env %u: There are %d trigger arrays associated with output %zu.", env->id,
                     reaction->triggered_sizes[i], i);
      for (int j = 0; j < reaction->triggered_sizes[i]; j++) {
        trigger_t* trigger = triggerArray[j];
        if (trigger != NULL) {
          LF_PRINT_DEBUG("Env %u: Trigger %p lists %d reactions.", env->id, (void*)trigger,
                         trigger->number_of_reactions);
          for (int k = 0; k < trigger->number_of_reactions; k++) {
            reaction_t* downstream_reaction = trigger->reactions[k];
#ifdef FEDERATED_DECENTRALIZED
            if (downstream_reaction != NULL) {
              downstream_reaction->is_STP_violated = inherited_STP_violation;
              LF_PRINT_DEBUG("Env %u: Passing is_STP_violated of %d to the downstream reaction: %s", env->id,
                             downstream_reaction->is_STP_violated, downstream_reaction->name);
            }
#endif
            if (downstream_reaction != NULL && downstream_reaction != downstream_to_execute_now) {
              num_downstream_reactions++;
              if (num_downstream_reactions == 1 && downstream_reaction->last_enabling_reaction == reaction) {
                downstream_to_execute_now = downstream_reaction;
              } else {
                if (downstream_to_execute_now != NULL) {
                  _lf_trigger_reaction(env, downstream_to_execute_now, worker);
                  downstream_to_execute_now = NULL;
                }
                _lf_trigger_reaction(env, downstream_reaction, worker);
              }
            }
          }
        }
      }
    }
  }
  if (downstream_to_execute_now != NULL && !allow_inline) {
    _lf_trigger_reaction(env, downstream_to_execute_now, worker);
    downstream_to_execute_now = NULL;
  }
  if (downstream_to_execute_now != NULL && !_lf_claim_inline_reaction(downstream_to_execute_now)) {
    downstream_to_execute_now = NULL;
  }
  if (downstream_to_execute_now != NULL) {
    LF_PRINT_LOG("Env %u: Worker %d: Optimizing and executing downstream reaction now: %s", env->id, worker,
                 downstream_to_execute_now->name);
    bool violation = false;
#ifdef FEDERATED_DECENTRALIZED
    if (downstream_to_execute_now->is_STP_violated == true && !downstream_to_execute_now->is_an_input_reaction) {
      LF_PRINT_LOG("Env %u: Event has STP violation.", env->id);
      reaction_function_t handler = downstream_to_execute_now->STP_handler;
      if (handler != NULL) {
        violation = true;
        LF_PRINT_LOG("Env %u: Invoke tardiness handler.", env->id);
        (*handler)(downstream_to_execute_now->self);
        downstream_to_execute_now->is_STP_violated = false;
        LF_PRINT_DEBUG("Env %u: Reset reaction's is_STP_violated field to false: %s", env->id,
                       downstream_to_execute_now->name);
        schedule_output_reactions(env, downstream_to_execute_now, worker, allow_inline);
      }
    }
#endif
    if (downstream_to_execute_now->deadline >= 0LL) {
      instant_t physical_time = lf_time_physical();
      if (downstream_to_execute_now->deadline == 0 ||
          physical_time > lf_time_add(env->current_tag.time, downstream_to_execute_now->deadline)) {
        tracepoint_reaction_deadline_missed(env, downstream_to_execute_now, worker);
        violation = true;
        reaction_function_t handler = downstream_to_execute_now->deadline_violation_handler;
        tracepoint_reaction_starts(env, downstream_to_execute_now, worker);
        if (handler != NULL) {
          (*handler)(downstream_to_execute_now->self);
          schedule_output_reactions(env, downstream_to_execute_now, worker, allow_inline);
        }
        tracepoint_reaction_ends(env, downstream_to_execute_now, worker);
      }
    }
    if (!violation) {
      _lf_invoke_reaction(env, downstream_to_execute_now, worker);
      schedule_output_reactions(env, downstream_to_execute_now, worker, allow_inline);
    }
    downstream_to_execute_now->is_STP_violated = false;
    LF_PRINT_DEBUG("Env %u: Finally, reset reaction's is_STP_violated field to false: %s", env->id,
                   downstream_to_execute_now->name);
    _lf_release_inline_reaction(downstream_to_execute_now);
  }
}
```

## lib/schedule.c lf_schedule_trigger

```c
trigger_handle_t lf_schedule_trigger(environment_t* env, trigger_t* trigger, interval_t extra_delay,
                                     lf_token_t* token) {
  assert(env != GLOBAL_ENVIRONMENT);
  if (lf_is_tag_after_stop_tag(env, env->current_tag)) {
    _lf_done_using(token);
    lf_print_warning("lf_schedule() called after stop tag.");
    return 0;
  }
  if (extra_delay < 0LL) {
    lf_print_warning("schedule called with a negative extra_delay " PRINTF_TIME ". Replacing with zero.", extra_delay);
    extra_delay = 0LL;
  }
  LF_PRINT_DEBUG("lf_schedule_trigger: scheduling trigger %p with delay " PRINTF_TIME " and token %p.", (void*)trigger,
                 extra_delay, (void*)token);
  if (token != NULL) {
    token->ref_count++;
    LF_PRINT_DEBUG("lf_schedule_trigger: Incremented ref_count of %p to %zu.", (void*)token, token->ref_count);
  }
  if (trigger == NULL) {
    _lf_done_using(token);
    return 0;
  }
  interval_t delay = extra_delay;
  if (!trigger->is_timer) {
    delay += trigger->offset;
  }
  tag_t intended_tag = lf_delay_tag(env->current_tag, delay);
  LF_PRINT_DEBUG("lf_schedule_trigger: env->current_tag = " PRINTF_TAG ". Total logical delay = " PRINTF_TIME "",
                 env->current_tag.time, env->current_tag.microstep, delay);
  interval_t min_spacing = trigger->period;
  event_t* e = lf_get_new_event(env);
  e->token = token;
  e->trigger = trigger;
  if (trigger->is_physical) {
    intended_tag.time = lf_time_physical() + delay;
    if (intended_tag.time < env->start_tag.time) {
      intended_tag.time = env->start_tag.time;
    }
    intended_tag.microstep = 0;
  } else {
#ifndef NDEBUG
    if (intended_tag.time < env->current_tag.time) {
      lf_print_warning("Attempting to schedule an event earlier than current time by " PRINTF_TIME " nsec! "
                       "Revising to the current time " PRINTF_TIME ".",
                       env->current_tag.time - intended_tag.time, env->current_tag.time);
      intended_tag.time = env->current_tag.time;
    }
#endif
  }
#ifdef FEDERATED_DECENTRALIZED
  e->intended_tag = trigger->intended_tag;
#endif
  if (min_spacing < 0) {
    e->base.tag = intended_tag;
    event_t* found = (event_t*)pqueue_tag_find_equal_same_tag(env->event_q, (pqueue_tag_element_t*)e);
    if (found != NULL) {
      while (found != NULL) {
        intended_tag.microstep++;
        e->base.tag = intended_tag;
        found = (event_t*)pqueue_tag_find_equal_same_tag(env->event_q, (pqueue_tag_element_t*)e);
      }
      if (lf_is_tag_after_stop_tag(env, intended_tag)) {
        LF_PRINT_DEBUG("Attempt to schedule an event after stop_tag was rejected.");
        _lf_done_using(token);
        lf_recycle_event(env, e);
        return 0;
      }
      trigger->last_tag = intended_tag;
      pqueue_tag_insert(env->event_q, (pqueue_tag_element_t*)e);
      return (0);
    }
  } else if (!trigger->is_timer && trigger->last_tag.time != NEVER) {
    instant_t earliest_time = lf_time_add(trigger->last_tag.time, min_spacing);
    LF_PRINT_DEBUG("There is a previously scheduled event; earliest possible time "
                   "with min spacing: " PRINTF_TIME,
                   earliest_time);
    if (earliest_time > intended_tag.time || (earliest_time == intended_tag.time && min_spacing == 0)) {
      LF_PRINT_DEBUG("Event is early.");
      event_t *dummy, *found;
      switch (trigger->policy) {
      case drop:
        LF_PRINT_DEBUG("Policy is drop. Dropping the event.");
        _lf_done_using(token);
        lf_recycle_event(env, e);
        return (0);
      case replace:
        LF_PRINT_DEBUG("Policy is replace. Replace the previous event's payload with new payload.");
        dummy = lf_get_new_event(env);
        dummy->trigger = trigger;
        dummy->base.tag = trigger->last_tag;
        found = (event_t*)pqueue_tag_find_equal_same_tag(env->event_q, (pqueue_tag_element_t*)dummy);
        if (found != NULL) {
          lf_replace_token(found, token);
          lf_recycle_event(env, e);
          lf_recycle_event(env, dummy);
          return (0);
        }
        lf_recycle_event(env, dummy);
        intended_tag = (tag_t){.time = earliest_time, .microstep = 0};
        break;
      case update:
        LF_PRINT_DEBUG("Policy is update. Drop the previous event and insert a new event.");
        dummy = lf_get_new_event(env);
        dummy->trigger = trigger;
        dummy->base.tag = trigger->last_tag;
        found = (event_t*)pqueue_tag_find_equal_same_tag(env->event_q, (pqueue_tag_element_t*)dummy);
        if (found != NULL) {
          pqueue_tag_remove(env->event_q, (pqueue_tag_element_t*)found);
        }
        lf_recycle_event(env, dummy);
        break;
      default:
        intended_tag = (tag_t){.time = earliest_time, .microstep = 0};
        break;
      }
    }
  }
#ifndef NDEBUG
  if (intended_tag.time < env->current_tag.time) {
    lf_print_error("Attempting to schedule an event earlier than current time by " PRINTF_TIME " nsec! "
                   "Revising to the current time " PRINTF_TIME ".",
                   env->current_tag.time - intended_tag.time, env->current_tag.time);
    intended_tag.time = env->current_tag.time;
  }
#endif
  if (lf_tag_compare(intended_tag, env->current_tag) == 0) {
    intended_tag.microstep++;
  }
  e->base.tag = intended_tag;
  LF_PRINT_DEBUG("Comparing event with elapsed tag " PRINTF_TAG " against stop tag " PRINTF_TAG ".",
                 e->base.tag.time - lf_time_start(), e->base.tag.microstep, env->stop_tag.time - lf_time_start(),
                 env->stop_tag.microstep);
  if (lf_is_tag_after_stop_tag(env, intended_tag)) {
    LF_PRINT_DEBUG("lf_schedule_trigger: event tag is past the timeout. Discarding event.");
    _lf_done_using(token);
    lf_recycle_event(env, e);
    return (0);
  }
  trigger->last_tag = intended_tag;
  LF_PRINT_LOG("Inserting event in the event queue with elapsed tag " PRINTF_TAG ".",
               e->base.tag.time - lf_time_start(), e->base.tag.microstep);
  pqueue_tag_insert(env->event_q, (pqueue_tag_element_t*)e);
  tracepoint_schedule(env, trigger, e->base.tag.time - env->current_tag.time);
  trigger_handle_t return_value = env->_lf_handle++;
  if (env->_lf_handle < 0) {
    env->_lf_handle = 1;
  }
  return return_value;
}
```

## core/tag.c lf_delay_tag

```c
tag_t lf_delay_tag(tag_t tag, interval_t interval) {
  if (tag.time == NEVER || interval < 0LL)
    return tag;
  if (tag.time >= FOREVER - interval)
    return FOREVER_TAG;
  tag_t result = tag;
  if (interval == 0LL) {
    result.microstep++;
  } else {
    result.time += interval;
    result.microstep = 0;
  }
  return result;
}
```

## core/reactor.c wait_until (single-threaded)

```c
int wait_until(environment_t* env, instant_t wakeup_time) {
  if (!fast) {
    LF_PRINT_LOG("Waiting for elapsed logical time " PRINTF_TIME ".", wakeup_time - start_time);
    return lf_clock_interruptable_sleep_until_locked(env, wakeup_time);
  }
  return 0;
}
```

## core/reactor.c _lf_do_step

```c
int _lf_do_step(environment_t* env) {
  assert(env != GLOBAL_ENVIRONMENT);
  while (pqueue_size(env->reaction_q) > 0) {
    reaction_t* reaction = (reaction_t*)pqueue_pop(env->reaction_q);
    reaction->status = running;
    LF_PRINT_LOG("Invoking reaction %s at elapsed logical tag " PRINTF_TAG ".", reaction->name,
                 env->current_tag.time - start_time, env->current_tag.microstep);
    bool violation = false;
    if (reaction->deadline >= 0LL) {
      instant_t physical_time = lf_time_physical();
      if (reaction->deadline == 0 || physical_time > lf_time_add(env->current_tag.time, reaction->deadline)) {
        LF_PRINT_LOG("Deadline violation. Invoking deadline handler.");
        tracepoint_reaction_deadline_missed(env, reaction, 0);
        violation = true;
        tracepoint_reaction_starts(env, reaction, 0);
        reaction_function_t handler = reaction->deadline_violation_handler;
        if (handler != NULL) {
          (*handler)(reaction->self);
          schedule_output_reactions(env, reaction, 0, true);
        }
        tracepoint_reaction_ends(env, reaction, 0);
      }
    }
    if (!violation) {
      _lf_invoke_reaction(env, reaction, 0);
      schedule_output_reactions(env, reaction, 0, true);
    }
    reaction->status = inactive;
  }
#ifdef MODAL_REACTORS
  _lf_handle_mode_changes(env);
#endif
  if (lf_tag_compare(env->current_tag, env->stop_tag) >= 0) {
    return 0;
  }
  return 1;
}
int next(environment_t* env) {
```

## core/reactor.c next (single-threaded)

```c
int next(environment_t* env) {
  assert(env != GLOBAL_ENVIRONMENT);
  LF_CRITICAL_SECTION_ENTER(env);
  event_t* event = (event_t*)pqueue_tag_peek(env->event_q);
  tag_t next_tag = FOREVER_TAG_INITIALIZER;
  if (event == NULL) {
    if (!keepalive_specified) {
      lf_set_stop_tag(env, (tag_t){.time = env->current_tag.time, .microstep = env->current_tag.microstep + 1});
    }
  } else {
    next_tag = event->base.tag;
  }
  if (lf_is_tag_after_stop_tag(env, next_tag)) {
    next_tag = env->stop_tag;
  }
  LF_PRINT_LOG("Next event (elapsed) tag is " PRINTF_TAG ".", next_tag.time - start_time, next_tag.microstep);
  int finished_sleep = wait_until(env, next_tag.time);
  LF_PRINT_LOG("Next event (elapsed) tag is " PRINTF_TAG ".", next_tag.time - start_time, next_tag.microstep);
  if (finished_sleep != 0) {
    LF_PRINT_DEBUG("***** wait_until was interrupted.");
    LF_CRITICAL_SECTION_EXIT(env);
    return 1;
  }
  _lf_advance_tag(env, next_tag);
  if (lf_tag_compare(env->current_tag, env->stop_tag) >= 0) {
    _lf_trigger_shutdown_reactions(env);
  }
  _lf_start_time_step(env);
  _lf_pop_events(env);
  LF_CRITICAL_SECTION_EXIT(env);
  return _lf_do_step(env);
}
```

## core/threaded/reactor_threaded.c lf_set_present

```c
void lf_set_present(lf_port_base_t* port) {
  if (!port->source_reactor)
    return;
  environment_t* env = port->source_reactor->environment;
  bool* is_present_field = &port->is_present;
  int ipfas = lf_atomic_fetch_add(&env->is_present_fields_abbreviated_size, 1);
  if (ipfas < env->is_present_fields_size) {
    env->is_present_fields_abbreviated[ipfas] = is_present_field;
  }
  *is_present_field = true;
  if (port->sparse_record && port->destination_channel >= 0 && port->sparse_record->size >= 0) {
    size_t next = (size_t)lf_atomic_fetch_add(&port->sparse_record->size, 1);
    if (next >= port->sparse_record->capacity) {
      port->sparse_record->size = -1;
    } else {
      port->sparse_record->present_channels[next] = port->destination_channel;
    }
  }
}
```

## core/threaded/reactor_threaded.c wait_until

```c
bool wait_until(instant_t wait_until_time, lf_cond_t* condition) {
  if (!fast || (wait_until_time == FOREVER && keepalive_specified)) {
    LF_PRINT_DEBUG("-------- Waiting until physical time " PRINTF_TIME, wait_until_time - start_time);
    interval_t wait_duration = wait_until_time - lf_time_physical();
    if (wait_duration < 0) {
      LF_PRINT_DEBUG("We have already passed " PRINTF_TIME ". Skipping wait.", wait_until_time);
      return true;
    }
    if (lf_clock_cond_timedwait(condition, wait_until_time) != LF_TIMEOUT) {
      LF_PRINT_DEBUG("-------- wait_until interrupted before timeout.");
      return false;
    } else {
      LF_PRINT_DEBUG("-------- Returned from wait, having waited " PRINTF_TIME " ns.", wait_duration);
      return true;
    }
  }
  return true;
}
```

## core/threaded/reactor_threaded.c _lf_next_locked

```c
void _lf_next_locked(environment_t* env) {
  assert(env != GLOBAL_ENVIRONMENT);
#ifdef MODAL_REACTORS
  _lf_handle_mode_changes(env);
#endif
  tag_t next_tag = get_next_event_tag(env);
#if defined LF_ENCLAVES
  tag_t grant_tag = rti_next_event_tag_locked(env->enclave_info, next_tag);
  if (lf_tag_compare(grant_tag, next_tag) < 0)
    return;
  next_tag = get_next_event_tag(env);
  if (!keepalive_specified && lf_tag_compare(next_tag, FOREVER_TAG) == 0) {
    lf_set_stop_tag(env, (tag_t){.time = env->current_tag.time, .microstep = env->current_tag.microstep + 1});
    next_tag = get_next_event_tag(env);
  }
#elif defined FEDERATED_CENTRALIZED
  tag_t grant_tag = send_next_event_tag(env, next_tag, true);
  while (lf_tag_compare(grant_tag, next_tag) < 0) {
    next_tag = get_next_event_tag(env);
    grant_tag = send_next_event_tag(env, next_tag, true);
  }
  next_tag = get_next_event_tag(env);
#else
  if (pqueue_tag_peek(env->event_q) == NULL && !keepalive_specified) {
    lf_set_stop_tag(env, (tag_t){.time = env->current_tag.time, .microstep = env->current_tag.microstep + 1});
    next_tag = get_next_event_tag(env);
  }
#endif
  while (true) {
    interval_t wait_until_time = next_tag.time;
#ifdef FEDERATED_DECENTRALIZED
    wait_until_time = lf_wait_until_time(next_tag);
#endif
    LF_PRINT_LOG("Waiting until elapsed time " PRINTF_TIME ".", (wait_until_time - start_time));
    if (wait_until(wait_until_time, &env->event_q_changed)) {
      break;
    }
    LF_PRINT_DEBUG("_lf_next_locked(): Wait until time interrupted.");
    next_tag = get_next_event_tag(env);
    if (lf_is_tag_after_stop_tag(env, next_tag)) {
      return;
    }
  }
  next_tag = get_next_event_tag(env);
  if (lf_is_tag_after_stop_tag(env, next_tag)) {
    return;
  }
  LF_PRINT_DEBUG("Physical time is ahead of next tag time by " PRINTF_TIME
                 ". This should be small unless -fast is used.",
                 lf_time_physical() - next_tag.time);
#ifdef FEDERATED
  if (_lf_wait_on_tag_barrier(env, next_tag)) {
    next_tag = get_next_event_tag(env);
  }
#endif
  if (lf_tag_compare(next_tag, env->stop_tag) >= 0 && lf_tag_compare(env->current_tag, env->stop_tag) >= 0) {
    return;
  }
  tag_t start_tag = {.time = start_time, .microstep = 0};
  if (lf_tag_compare(env->current_tag, next_tag) < 0 || lf_tag_compare(next_tag, start_tag) > 0) {
    _lf_advance_tag(env, next_tag);
  }
  _lf_start_time_step(env);
  if (lf_tag_compare(env->current_tag, env->stop_tag) >= 0) {
    LF_PRINT_DEBUG("Scheduling shutdown reactions.");
    _lf_trigger_shutdown_reactions(env);
  }
  _lf_pop_events(env);
#ifdef FEDERATED
  lf_enqueue_port_absent_reactions(env);
  extern federate_instance_t _fed;
  lf_update_max_level(_fed.last_TAG, _fed.is_last_TAG_provisional);
#endif
}
```

## core/threaded/reactor_threaded.c _lf_worker_do_work

```c
static void _lf_worker_do_work(environment_t* env, int worker_number) {
  assert(env != GLOBAL_ENVIRONMENT);
  reaction_t* current_reaction_to_execute = NULL;
#ifdef FEDERATED
  lf_stall_advance_level_federation(env, 0);
#endif
  while ((current_reaction_to_execute = lf_sched_get_ready_reaction(env->scheduler, worker_number)) != NULL) {
    LF_PRINT_DEBUG("Worker %d: Got from scheduler reaction %s: "
                   "level: %lld, is input reaction: %d, and deadline " PRINTF_TIME ".",
                   worker_number, current_reaction_to_execute->name, LF_LEVEL(current_reaction_to_execute->index),
                   current_reaction_to_execute->is_an_input_reaction, current_reaction_to_execute->deadline);
#ifdef FEDERATED_CENTRALIZED
    if (current_reaction_to_execute->is_an_input_reaction) {
      env->need_to_send_LTC = true;
    }
#endif
    bool violation = _lf_worker_handle_violations(env, worker_number, current_reaction_to_execute);
    if (!violation) {
      _lf_worker_invoke_reaction(env, worker_number, current_reaction_to_execute);
    }
    LF_PRINT_DEBUG("Worker %d: Done with reaction %s.", worker_number, current_reaction_to_execute->name);
    lf_sched_done_with_reaction(worker_number, current_reaction_to_execute);
  }
}
```

## core/threaded/reactor_threaded.c worker

```c
static void* worker(void* arg) {
  initialize_lf_thread_id();
  environment_t* env = (environment_t*)arg;
  LF_MUTEX_LOCK(&env->mutex);
  int worker_number = env->worker_thread_count++;
  LF_PRINT_LOG("Env %u: Worker thread %d started.", env->id, worker_number);
  LF_MUTEX_UNLOCK(&env->mutex);
  _lf_worker_do_work(env, worker_number);
  LF_MUTEX_LOCK(&env->mutex);
  env->worker_thread_count--;
  _lf_async_resume_all_locked(env);
  if (env->worker_thread_count == 0) {
#if defined LF_ENCLAVES
    rti_logical_tag_complete_locked(env->enclave_info, FOREVER_TAG);
#else
    send_next_event_tag(env, FOREVER_TAG, false);
#endif
  }
  lf_cond_signal(&env->event_q_changed);
  LF_PRINT_DEBUG("Worker %d: Stop requested. Exiting.", worker_number);
  LF_MUTEX_UNLOCK(&env->mutex);
  return NULL;
}
```

## core/threaded/scheduler_sync_tag_advance.c

```c
#if !defined(LF_SINGLE_THREADED)
#include "scheduler_sync_tag_advance.h"
#include "rti_local.h"
#include "environment.h"
#include "tracepoint.h"
#include "util.h"
void _lf_next_locked(struct environment_t* env);
static tag_t _latest_tag_completed = NEVER_TAG_INITIALIZER;
bool should_stop_locked(lf_scheduler_t* sched) {
  if (lf_tag_compare(_latest_tag_completed, sched->env->current_tag) == 0) {
    if (lf_tag_compare(sched->env->current_tag, sched->env->stop_tag) >= 0) {
      LF_PRINT_DEBUG("****************** Stopping execution at tag " PRINTF_TAG,
                     sched->env->current_tag.time - lf_time_start(), sched->env->current_tag.microstep);
      return true;
    }
  }
  return false;
}
bool _lf_sched_advance_tag_locked(lf_scheduler_t* sched) {
  environment_t* env = sched->env;
  logical_tag_complete(env->current_tag);
#if defined LF_ENCLAVES
  rti_logical_tag_complete_locked(env->enclave_info, env->current_tag);
#endif
  if (should_stop_locked(sched)) {
    return true;
  }
  _latest_tag_completed = env->current_tag;
  tracepoint_scheduler_advancing_time_starts(env);
  _lf_next_locked(env);
  tracepoint_scheduler_advancing_time_ends(env);
  LF_PRINT_DEBUG("Scheduler: Done waiting for _lf_next_locked().");
  return false;
}
#endif
```

## core/threaded/scheduler_NP.c (full)

```c
#include "lf_types.h"
#if SCHEDULER == SCHED_NP || !defined(SCHEDULER)
#ifndef NUMBER_OF_WORKERS
#define NUMBER_OF_WORKERS 1
#endif
#include <assert.h>
#include "low_level_platform.h"
#include "environment.h"
#include "scheduler_instance.h"
#include "scheduler_sync_tag_advance.h"
#include "scheduler.h"
#include "lf_semaphore.h"
#include "tracepoint.h"
#include "util.h"
#include "reactor_threaded.h"
#ifdef FEDERATED
#include "federate.h"
#endif
typedef struct custom_scheduler_data_t {
  reaction_t** executing_reactions;
  lf_mutex_t* array_of_mutexes;
  reaction_t*** triggered_reactions;
  volatile size_t next_reaction_level;
  lf_semaphore_t* semaphore;
  int64_t worker_counts;
  bool caller_accounted_busy;
} custom_scheduler_data_t;
#define LF_WORKER_COUNTS_ONE_WORKER (1LL << 32)
#define LF_WORKER_COUNTS_WORKERS(counts) ((int)((counts) >> 32))
#define LF_WORKER_COUNTS_IDLE(counts) ((int)((counts) & 0xffffffffLL))
static inline int64_t _lf_sched_load_worker_counts(lf_scheduler_t* scheduler) {
  return lf_atomic_val_compare_and_swap64(&scheduler->custom_data->worker_counts, 0, 0);
}
static inline void _lf_sched_insert_reaction(lf_scheduler_t* scheduler, reaction_t* reaction) {
  size_t reaction_level = LF_LEVEL(reaction->index);
#ifdef FEDERATED
  size_t current_level = scheduler->custom_data->next_reaction_level - 1;
  if (reaction_level == current_level) {
    LF_PRINT_DEBUG("Scheduler: Trying to lock the mutex for level %zu.", reaction_level);
    LF_MUTEX_LOCK(&scheduler->custom_data->array_of_mutexes[reaction_level]);
    LF_PRINT_DEBUG("Scheduler: Locked the mutex for level %zu.", reaction_level);
  }
  if (scheduler->indexes[reaction_level] < 0) {
    scheduler->indexes[reaction_level] = 0;
  }
#endif
  int reaction_q_level_index = lf_atomic_fetch_add((int*)&scheduler->indexes[reaction_level], 1);
  assert(reaction_q_level_index >= 0);
  LF_PRINT_DEBUG("Scheduler: Accessing triggered reactions at the level %zu with index %d.", reaction_level,
                 reaction_q_level_index);
  ((reaction_t***)scheduler->custom_data->triggered_reactions)[reaction_level][reaction_q_level_index] = reaction;
  LF_PRINT_DEBUG("Scheduler: Index for level %zu is at %d.", reaction_level, reaction_q_level_index);
#ifdef FEDERATED
  if (reaction_level == current_level) {
    LF_MUTEX_UNLOCK(&scheduler->custom_data->array_of_mutexes[reaction_level]);
  }
#endif
}
static int _lf_sched_distribute_ready_reactions(lf_scheduler_t* scheduler) {
  environment_t* env = scheduler->env;
  while (scheduler->custom_data->next_reaction_level <= scheduler->max_reaction_level) {
#ifdef FEDERATED
    lf_stall_advance_level_federation(scheduler->env, scheduler->custom_data->next_reaction_level);
#endif
    size_t level = scheduler->custom_data->next_reaction_level;
    scheduler->custom_data->executing_reactions = scheduler->custom_data->triggered_reactions[level];
    LF_PRINT_DEBUG("Start of rxn queue at %zu is %p", level,
                   (void*)((reaction_t**)scheduler->custom_data->executing_reactions)[0]);
    scheduler->custom_data->next_reaction_level++;
    bool has_reactions = scheduler->custom_data->executing_reactions[0] != NULL;
    int released = 0;
    if (env->async_deferred != NULL) {
      LF_MUTEX_LOCK(&env->mutex);
      released = _lf_async_release_level_locked(env, level);
      if (released > 0) {
        lf_atomic_fetch_add64(&scheduler->custom_data->worker_counts, -1);
        scheduler->custom_data->caller_accounted_busy = true;
      }
      LF_MUTEX_UNLOCK(&env->mutex);
    }
    if (has_reactions || released > 0) {
      return 1;
    }
  }
  return 0;
}
static void _lf_sched_notify_workers(lf_scheduler_t* scheduler) {
  int number_of_idle_workers = LF_WORKER_COUNTS_IDLE(_lf_sched_load_worker_counts(scheduler));
  size_t reactions_at_level = (size_t)scheduler->indexes[scheduler->custom_data->next_reaction_level - 1];
  size_t workers_to_awaken;
  if (scheduler->custom_data->caller_accounted_busy) {
    scheduler->custom_data->caller_accounted_busy = false;
    size_t others = reactions_at_level > 0 ? reactions_at_level - 1 : 0;
    workers_to_awaken = LF_MIN((size_t)number_of_idle_workers, others);
    LF_PRINT_DEBUG("Scheduler: Notifying %zu workers.", workers_to_awaken);
    if (workers_to_awaken > 0) {
      lf_atomic_fetch_add64(&scheduler->custom_data->worker_counts, -(int64_t)workers_to_awaken);
      lf_semaphore_release(scheduler->custom_data->semaphore, workers_to_awaken);
    }
    return;
  }
  workers_to_awaken = LF_MIN((size_t)number_of_idle_workers, reactions_at_level);
  LF_PRINT_DEBUG("Scheduler: Notifying %zu workers.", workers_to_awaken);
  lf_atomic_fetch_add64(&scheduler->custom_data->worker_counts, -(int64_t)workers_to_awaken);
  LF_PRINT_DEBUG("Scheduler: New number of idle workers: %zu.", (size_t)number_of_idle_workers - workers_to_awaken);
  if (workers_to_awaken > 1) {
    lf_semaphore_release(scheduler->custom_data->semaphore, (workers_to_awaken - 1));
  }
}
static void _lf_sched_signal_stop(lf_scheduler_t* scheduler) {
  scheduler->should_stop = true;
  int number_of_workers = LF_WORKER_COUNTS_WORKERS(_lf_sched_load_worker_counts(scheduler));
  lf_semaphore_release(scheduler->custom_data->semaphore, number_of_workers - 1);
}
static void _lf_scheduler_try_advance_tag_and_distribute(lf_scheduler_t* scheduler) {
  environment_t* env = scheduler->env;
  scheduler->indexes[scheduler->custom_data->next_reaction_level - 1] = 0;
  while (true) {
    if (scheduler->custom_data->next_reaction_level == (scheduler->max_reaction_level + 1)) {
      scheduler->custom_data->next_reaction_level = 0;
      LF_MUTEX_LOCK(&env->mutex);
      LF_PRINT_DEBUG("Scheduler: Advancing tag.");
      if (_lf_sched_advance_tag_locked(scheduler)) {
        LF_PRINT_DEBUG("Scheduler: Reached stop tag.");
        _lf_sched_signal_stop(scheduler);
        LF_MUTEX_UNLOCK(&env->mutex);
        break;
      }
      LF_MUTEX_UNLOCK(&env->mutex);
    }
    if (_lf_sched_distribute_ready_reactions(scheduler) > 0) {
      _lf_sched_notify_workers(scheduler);
      break;
    }
  }
}
static void _lf_sched_wait_for_work(lf_scheduler_t* scheduler, size_t worker_number) {
  int64_t counts = lf_atomic_add_fetch64(&scheduler->custom_data->worker_counts, 1);
  if (LF_WORKER_COUNTS_IDLE(counts) == LF_WORKER_COUNTS_WORKERS(counts)) {
    LF_PRINT_DEBUG("Scheduler: Worker %zu is the last idle thread.", worker_number);
    _lf_scheduler_try_advance_tag_and_distribute(scheduler);
  } else {
    LF_PRINT_DEBUG("Scheduler: Worker %zu is trying to acquire the scheduling semaphore.", worker_number);
    lf_semaphore_acquire(scheduler->custom_data->semaphore);
    LF_PRINT_DEBUG("Scheduler: Worker %zu acquired the scheduling semaphore.", worker_number);
  }
}
void lf_sched_init(environment_t* env, size_t number_of_workers, sched_params_t* params) {
  assert(env != GLOBAL_ENVIRONMENT);
  LF_PRINT_DEBUG("Env %u: Scheduler: Initializing with %zu workers", env->id, number_of_workers);
  if (init_sched_instance(env, &env->scheduler, number_of_workers, params)) {
    if (params == NULL || params->num_reactions_per_level == NULL) {
      lf_print_warning("Scheduler initialized with no reactions");
      return;
    }
  } else {
    return;
  }
  LF_PRINT_DEBUG("Scheduler: Max reaction level: %zu", env->scheduler->max_reaction_level);
  env->scheduler->custom_data = (custom_scheduler_data_t*)calloc(1, sizeof(custom_scheduler_data_t));
  env->scheduler->custom_data->triggered_reactions =
      (reaction_t***)calloc((env->scheduler->max_reaction_level + 1), sizeof(reaction_t**));
  env->scheduler->custom_data->array_of_mutexes =
      (lf_mutex_t*)calloc((env->scheduler->max_reaction_level + 1), sizeof(lf_mutex_t));
  env->scheduler->custom_data->semaphore = lf_semaphore_new(0);
  env->scheduler->custom_data->worker_counts = (int64_t)number_of_workers * LF_WORKER_COUNTS_ONE_WORKER;
  env->scheduler->custom_data->next_reaction_level = 1;
  env->scheduler->indexes = (volatile int*)calloc((env->scheduler->max_reaction_level + 1), sizeof(volatile int));
  size_t queue_size = INITIAL_REACT_QUEUE_SIZE;
  for (size_t i = 0; i <= env->scheduler->max_reaction_level; i++) {
    if (params != NULL) {
      if (params->num_reactions_per_level != NULL) {
        queue_size = params->num_reactions_per_level[i];
      }
    }
    env->scheduler->custom_data->triggered_reactions[i] = (reaction_t**)calloc(queue_size, sizeof(reaction_t*));
    LF_PRINT_DEBUG("Scheduler: Initialized vector of reactions for level %zu with size %zu", i, queue_size);
    LF_MUTEX_INIT(&env->scheduler->custom_data->array_of_mutexes[i]);
  }
  env->scheduler->custom_data->executing_reactions = env->scheduler->custom_data->triggered_reactions[0];
}
void lf_sched_free(lf_scheduler_t* scheduler) {
  if (scheduler->custom_data != NULL) {
    if (scheduler->custom_data->triggered_reactions) {
      for (size_t j = 0; j <= scheduler->max_reaction_level; j++) {
        free(scheduler->custom_data->triggered_reactions[j]);
      }
      free(scheduler->custom_data->triggered_reactions);
    }
    free(scheduler->custom_data->array_of_mutexes);
    lf_semaphore_destroy(scheduler->custom_data->semaphore);
    free(scheduler->custom_data);
  }
}
reaction_t* lf_sched_get_ready_reaction(lf_scheduler_t* scheduler, int worker_number) {
  if (scheduler->custom_data == NULL)
    return NULL;
  while (!scheduler->should_stop) {
    size_t current_level = scheduler->custom_data->next_reaction_level - 1;
    reaction_t* reaction_to_return = NULL;
#ifdef FEDERATED
    LF_MUTEX_LOCK(&scheduler->custom_data->array_of_mutexes[current_level]);
#endif
    int current_level_q_index = lf_atomic_add_fetch((int*)&scheduler->indexes[current_level], -1);
    if (current_level_q_index >= 0) {
      LF_PRINT_DEBUG("Scheduler: Worker %d popping reaction with level %zu, index "
                     "for level: %d.",
                     worker_number, current_level, current_level_q_index);
      reaction_to_return = scheduler->custom_data->executing_reactions[current_level_q_index];
      scheduler->custom_data->executing_reactions[current_level_q_index] = NULL;
    }
#ifdef FEDERATED
    lf_mutex_unlock(&scheduler->custom_data->array_of_mutexes[current_level]);
#endif
    if (reaction_to_return != NULL) {
      return reaction_to_return;
    }
    LF_PRINT_DEBUG("Worker %d is out of ready reactions.", worker_number);
    tracepoint_worker_wait_starts(scheduler->env, worker_number);
    _lf_sched_wait_for_work(scheduler, worker_number);
    tracepoint_worker_wait_ends(scheduler->env, worker_number);
  }
  return NULL;
}
void lf_sched_done_with_reaction(size_t worker_number, reaction_t* done_reaction) {
  (void)worker_number;
  if (!lf_atomic_bool_compare_and_swap((int*)&done_reaction->status, queued, inactive)) {
    lf_print_error_and_exit("Unexpected reaction status: %d. Expected %d.", done_reaction->status, queued);
  }
}
void lf_scheduler_trigger_reaction(lf_scheduler_t* scheduler, reaction_t* reaction, int worker_number) {
  (void)worker_number;
  if (reaction == NULL || !lf_atomic_bool_compare_and_swap((int*)&reaction->status, inactive, queued)) {
    return;
  }
  LF_PRINT_DEBUG("Scheduler: Enqueueing reaction %s, which has level %lld.", reaction->name, LF_LEVEL(reaction->index));
  _lf_sched_insert_reaction(scheduler, reaction);
}
int lf_sched_add_worker(lf_scheduler_t* scheduler) {
  lf_atomic_fetch_add64(&scheduler->custom_data->worker_counts, LF_WORKER_COUNTS_ONE_WORKER);
  return 0;
}
void lf_sched_cancel_add_worker(lf_scheduler_t* scheduler) {
  lf_atomic_fetch_add64(&scheduler->custom_data->worker_counts, -LF_WORKER_COUNTS_ONE_WORKER);
}
int lf_sched_remove_worker(lf_scheduler_t* scheduler) {
  while (true) {
    int64_t counts = _lf_sched_load_worker_counts(scheduler);
    int number_of_workers = LF_WORKER_COUNTS_WORKERS(counts) - 1;
    int number_of_idle_workers = LF_WORKER_COUNTS_IDLE(counts);
    bool wake_one = (number_of_idle_workers == number_of_workers && number_of_idle_workers > 0);
    int64_t new_counts = counts - LF_WORKER_COUNTS_ONE_WORKER - (wake_one ? 1 : 0);
    if (lf_atomic_bool_compare_and_swap64(&scheduler->custom_data->worker_counts, counts, new_counts)) {
      if (wake_one) {
        LF_PRINT_DEBUG("Scheduler: Worker leaving the pool wakes an idle worker to advance the tag.");
        lf_semaphore_release(scheduler->custom_data->semaphore, 1);
      }
      return 0;
    }
  }
}
#endif
```

## core/threaded/scheduler_GEDF_NP.c (full)

```c
#include "lf_types.h"
#if SCHEDULER == SCHED_GEDF_NP
#ifndef NUMBER_OF_WORKERS
#define NUMBER_OF_WORKERS 1
#endif
#include <assert.h>
#include "low_level_platform.h"
#include "environment.h"
#include "pqueue.h"
#include "reactor_threaded.h"
#include "scheduler_instance.h"
#include "scheduler_sync_tag_advance.h"
#include "scheduler.h"
#include "tracepoint.h"
#include "util.h"
#ifdef FEDERATED
#include "federate.h"
#endif
typedef struct custom_scheduler_data_t {
  pqueue_t* reaction_q;
  lf_cond_t reaction_q_changed;
  size_t current_level;
  bool solo_holds_mutex;
} custom_scheduler_data_t;
inline static void wait_for_reaction_queue_updates(lf_scheduler_t* scheduler, int worker_number) {
  scheduler->number_of_idle_workers++;
  tracepoint_worker_wait_starts(scheduler->env, worker_number);
  LF_COND_WAIT(&scheduler->custom_data->reaction_q_changed);
  tracepoint_worker_wait_ends(scheduler->env, worker_number);
  scheduler->number_of_idle_workers--;
}
static int advance_tag(lf_scheduler_t* scheduler) {
  scheduler->custom_data->solo_holds_mutex = true;
  if (_lf_sched_advance_tag_locked(scheduler)) {
    LF_PRINT_DEBUG("Scheduler: Reached stop tag.");
    scheduler->should_stop = true;
    scheduler->custom_data->solo_holds_mutex = false;
    LF_COND_BROADCAST(&scheduler->custom_data->reaction_q_changed);
    return 1;
  }
  scheduler->custom_data->solo_holds_mutex = false;
  scheduler->custom_data->current_level = 0;
  if (scheduler->env->async_deferred != NULL) {
    _lf_async_release_level_locked(scheduler->env, 0);
  }
#ifdef FEDERATED
  lf_stall_advance_level_federation_locked(scheduler->custom_data->current_level);
#endif
  return 0;
}
static void advance_level(lf_scheduler_t* scheduler) {
  if (++scheduler->custom_data->current_level > scheduler->max_reaction_level) {
    scheduler->custom_data->current_level = 0;
  }
  if (scheduler->env->async_deferred != NULL) {
    _lf_async_release_level_locked(scheduler->env, scheduler->custom_data->current_level);
  }
  LF_PRINT_DEBUG("Scheduler: Advancing to next reaction level %zu.", scheduler->custom_data->current_level);
#ifdef FEDERATED
  lf_stall_advance_level_federation_locked(scheduler->custom_data->current_level);
#endif
}
void lf_sched_init(environment_t* env, size_t number_of_workers, sched_params_t* params) {
  assert(env != GLOBAL_ENVIRONMENT);
  LF_PRINT_DEBUG("Scheduler: Initializing with %zu workers", number_of_workers);
  if (!init_sched_instance(env, &env->scheduler, number_of_workers, params)) {
    return;
  }
  lf_scheduler_t* scheduler = env->scheduler;
  scheduler->custom_data = (custom_scheduler_data_t*)calloc(1, sizeof(custom_scheduler_data_t));
  size_t queue_size = INITIAL_REACT_QUEUE_SIZE;
  scheduler->custom_data->reaction_q =
      pqueue_init(queue_size, in_reverse_order, get_reaction_index, get_reaction_position, set_reaction_position,
                  reaction_matches, print_reaction);
  LF_COND_INIT(&scheduler->custom_data->reaction_q_changed, &env->mutex);
  scheduler->custom_data->current_level = 0;
}
void lf_sched_free(lf_scheduler_t* scheduler) {
  pqueue_free((pqueue_t*)scheduler->custom_data->reaction_q);
  free(scheduler->custom_data);
}
reaction_t* lf_sched_get_ready_reaction(lf_scheduler_t* scheduler, int worker_number) {
  LF_PRINT_DEBUG("Scheduler: Worker %d locking environment mutex.", worker_number);
  LF_MUTEX_LOCK(&scheduler->env->mutex);
  LF_PRINT_DEBUG("Scheduler: Worker %d locked environment mutex.", worker_number);
  while (!scheduler->should_stop) {
    reaction_t* reaction_to_return = (reaction_t*)pqueue_peek(scheduler->custom_data->reaction_q);
    if (reaction_to_return != NULL) {
      if (LF_LEVEL(reaction_to_return->index) == scheduler->custom_data->current_level) {
        LF_PRINT_DEBUG("Scheduler: Worker %d found a reaction at level %zu.", worker_number,
                       scheduler->custom_data->current_level);
        pqueue_pop(scheduler->custom_data->reaction_q);
        reaction_t* next_reaction = (reaction_t*)pqueue_peek(scheduler->custom_data->reaction_q);
        if (next_reaction != NULL && LF_LEVEL(next_reaction->index) == scheduler->custom_data->current_level &&
            scheduler->number_of_idle_workers > 0) {
          LF_COND_SIGNAL(&scheduler->custom_data->reaction_q_changed);
        }
        LF_MUTEX_UNLOCK(&scheduler->env->mutex);
        return reaction_to_return;
      } else {
        LF_PRINT_DEBUG("Scheduler: Worker %d found a reaction at level %lld. Current level is %zu", worker_number,
                       LF_LEVEL(reaction_to_return->index), scheduler->custom_data->current_level);
        if (scheduler->number_of_idle_workers == scheduler->number_of_workers - 1) {
          advance_level(scheduler);
        } else {
          wait_for_reaction_queue_updates(scheduler, worker_number);
        }
      }
    } else {
      LF_PRINT_DEBUG("Worker %d finds nothing on the reaction queue.", worker_number);
      if (scheduler->number_of_idle_workers == scheduler->number_of_workers - 1) {
        if (scheduler->env->async_deferred != NULL &&
            scheduler->custom_data->current_level < scheduler->max_reaction_level) {
          advance_level(scheduler);
          continue;
        }
        LF_PRINT_DEBUG("Scheduler: Worker %d is advancing the tag.", worker_number);
        if (advance_tag(scheduler)) {
          break;
        }
      } else {
        wait_for_reaction_queue_updates(scheduler, worker_number);
      }
    }
  }
  LF_MUTEX_UNLOCK(&scheduler->env->mutex);
  return NULL;
}
void lf_sched_done_with_reaction(size_t worker_number, reaction_t* done_reaction) {
  (void)worker_number;
  if (!lf_atomic_bool_compare_and_swap((int*)&done_reaction->status, queued, inactive)) {
    lf_print_error_and_exit("Unexpected reaction status: %d. Expected %d.", done_reaction->status, queued);
  }
}
void lf_scheduler_trigger_reaction(lf_scheduler_t* scheduler, reaction_t* reaction, int worker_number) {
  (void)worker_number;
  if (reaction == NULL || !lf_atomic_bool_compare_and_swap((int*)&reaction->status, inactive, queued)) {
    return;
  }
  LF_PRINT_DEBUG("Scheduler: Enqueueing reaction %s, which has level %lld.", reaction->name, LF_LEVEL(reaction->index));
  if (!scheduler->custom_data->solo_holds_mutex) {
    LF_PRINT_DEBUG("Scheduler: Locking mutex for environment.");
    LF_MUTEX_LOCK(&scheduler->env->mutex);
    LF_PRINT_DEBUG("Scheduler: Locked mutex for environment.");
  }
  pqueue_insert(scheduler->custom_data->reaction_q, (void*)reaction);
  if (!scheduler->custom_data->solo_holds_mutex) {
#if defined(FEDERATED) || (defined(MODAL) && !defined(LF_SINGLE_THREADED))
    reaction_t* triggered_reaction = (reaction_t*)pqueue_peek(scheduler->custom_data->reaction_q);
    if (LF_LEVEL(triggered_reaction->index) == scheduler->custom_data->current_level) {
      LF_COND_SIGNAL(&scheduler->custom_data->reaction_q_changed);
    }
#endif
    LF_MUTEX_UNLOCK(&scheduler->env->mutex);
  }
}
int lf_sched_add_worker(lf_scheduler_t* scheduler) {
  scheduler->number_of_workers++;
  return 0;
}
void lf_sched_cancel_add_worker(lf_scheduler_t* scheduler) {
  scheduler->number_of_workers--;
}
int lf_sched_remove_worker(lf_scheduler_t* scheduler) {
  scheduler->number_of_workers--;
  if (scheduler->number_of_idle_workers == scheduler->number_of_workers && scheduler->number_of_workers > 0) {
    LF_COND_SIGNAL(&scheduler->custom_data->reaction_q_changed);
  }
  return 0;
}
#endif
```

## core/threaded/scheduler_adaptive.c (from data structures on)

```c
typedef struct {
  lf_cond_t* worker_conds;
  size_t* cumsum_of_worker_group_sizes;
  volatile int num_loose_threads;
  volatile size_t num_awakened;
  bool* mutex_held;
} worker_states_t;
typedef struct {
  reaction_t**** reactions_by_worker_by_level;
  int** num_reactions_by_worker_by_level;
  size_t* max_num_workers_by_level;
  size_t* num_workers_by_level;
  size_t num_levels;
  size_t max_num_workers;
  size_t current_level;
  int* num_reactions_by_worker;
  reaction_t*** reactions_by_worker;
  size_t num_workers;
} worker_assignments_t;
typedef struct {
  interval_t* start_times_by_level;
  interval_t** execution_times_by_num_workers_by_level;
  interval_t* execution_times_mins;
  size_t* execution_times_argmins;
  size_t data_collection_counter;
  bool collecting_data;
  size_t* possible_nums_workers;
  size_t num_levels;
} data_collection_t;
typedef struct custom_scheduler_data_t {
  worker_states_t* worker_states;
  worker_assignments_t* worker_assignments;
  data_collection_t* data_collection;
  bool init_called;
  bool should_stop;
  size_t level_counter;
} custom_scheduler_data_t;
static size_t cond_of(size_t worker) {
  int ret = 0;
  while (worker) {
    ret++;
    worker >>= 1;
  }
  return ret;
}
static void set_level(lf_scheduler_t* scheduler, size_t level) {
  worker_assignments_t* worker_assignments = scheduler->custom_data->worker_assignments;
  assert(level < worker_assignments->num_levels);
  assert(0 <= (long long)level);
  data_collection_end_level(scheduler, worker_assignments->current_level, worker_assignments->num_workers);
  worker_assignments->current_level = level;
  worker_assignments->num_reactions_by_worker = worker_assignments->num_reactions_by_worker_by_level[level];
  worker_assignments->reactions_by_worker = worker_assignments->reactions_by_worker_by_level[level];
  worker_assignments->num_workers = worker_assignments->num_workers_by_level[level];
  data_collection_start_level(scheduler, worker_assignments->current_level);
}
static size_t get_num_reactions(lf_scheduler_t* scheduler) {
  worker_assignments_t* worker_assignments = scheduler->custom_data->worker_assignments;
  size_t total_num_reactions = 0;
  for (size_t i = 0; i < worker_assignments->num_workers; i++) {
    total_num_reactions += worker_assignments->num_reactions_by_worker[i];
  }
  return total_num_reactions;
}
static void worker_assignments_init(lf_scheduler_t* scheduler, size_t number_of_workers, sched_params_t* params) {
  worker_assignments_t* worker_assignments = scheduler->custom_data->worker_assignments;
  worker_assignments->num_levels = params->num_reactions_per_level_size;
  worker_assignments->max_num_workers = number_of_workers;
  worker_assignments->reactions_by_worker_by_level =
      (reaction_t****)malloc(sizeof(reaction_t***) * worker_assignments->num_levels);
  worker_assignments->num_reactions_by_worker_by_level = (int**)malloc(sizeof(int*) * worker_assignments->num_levels);
  worker_assignments->num_workers_by_level = (size_t*)malloc(sizeof(size_t) * worker_assignments->num_levels);
  worker_assignments->max_num_workers_by_level = (size_t*)malloc(sizeof(size_t) * worker_assignments->num_levels);
  for (size_t level = 0; level < worker_assignments->num_levels; level++) {
    size_t num_reactions = params->num_reactions_per_level[level];
    size_t num_workers =
        num_reactions < worker_assignments->max_num_workers ? num_reactions : worker_assignments->max_num_workers;
    worker_assignments->max_num_workers_by_level[level] = num_workers;
    worker_assignments->num_workers_by_level[level] = worker_assignments->max_num_workers_by_level[level];
    worker_assignments->reactions_by_worker_by_level[level] =
        (reaction_t***)malloc(sizeof(reaction_t**) * worker_assignments->max_num_workers);
    worker_assignments->num_reactions_by_worker_by_level[level] =
        (int*)calloc(worker_assignments->max_num_workers, sizeof(int));
    for (size_t worker = 0; worker < worker_assignments->max_num_workers_by_level[level]; worker++) {
      worker_assignments->reactions_by_worker_by_level[level][worker] =
          (reaction_t**)malloc(sizeof(reaction_t*) * num_reactions);
    }
  }
  set_level(scheduler, 0);
}
static void worker_assignments_free(lf_scheduler_t* scheduler) {
  worker_assignments_t* worker_assignments = scheduler->custom_data->worker_assignments;
  for (size_t level = 0; level < worker_assignments->num_levels; level++) {
    for (size_t worker = 0; worker < worker_assignments->max_num_workers_by_level[level]; worker++) {
      free(worker_assignments->reactions_by_worker_by_level[level][worker]);
    }
    free(worker_assignments->reactions_by_worker_by_level[level]);
    free(worker_assignments->num_reactions_by_worker_by_level[level]);
  }
  free(worker_assignments->max_num_workers_by_level);
  free(worker_assignments->num_workers_by_level);
}
static reaction_t* get_reaction(lf_scheduler_t* scheduler, size_t worker) {
  worker_assignments_t* worker_assignments = scheduler->custom_data->worker_assignments;
  int old_num_reactions;
  int current_num_reactions = worker_assignments->num_reactions_by_worker[worker];
  int index;
  do {
    old_num_reactions = current_num_reactions;
    if (old_num_reactions <= 0)
      return NULL;
  } while ((current_num_reactions =
                lf_atomic_val_compare_and_swap(worker_assignments->num_reactions_by_worker + worker, old_num_reactions,
                                               (index = old_num_reactions - 1))) != old_num_reactions);
  return worker_assignments->reactions_by_worker[worker][index];
}
static reaction_t* worker_assignments_get_or_lock(lf_scheduler_t* scheduler, size_t worker) {
  worker_assignments_t* worker_assignments = scheduler->custom_data->worker_assignments;
  assert((long long)worker >= 0);
  assert((long long)worker_assignments->num_reactions_by_worker[worker] >= 0);
  reaction_t* ret;
  while (true) {
    if ((ret = get_reaction(scheduler, worker)))
      return ret;
    if (worker < worker_assignments->num_workers) {
      for (size_t victim = (worker + 1) % worker_assignments->num_workers; victim != worker;
           victim = (victim + 1) % worker_assignments->num_workers) {
        if ((ret = get_reaction(scheduler, victim)))
          return ret;
      }
    }
    worker_states_lock(scheduler, worker);
    if (!worker_assignments->num_reactions_by_worker[worker]) {
      return NULL;
    }
    worker_states_unlock(scheduler, worker);
  }
}
static void worker_assignments_put(lf_scheduler_t* scheduler, reaction_t* reaction) {
  worker_assignments_t* worker_assignments = scheduler->custom_data->worker_assignments;
  size_t level = LF_LEVEL(reaction->index);
  assert(reaction != NULL);
#ifndef FEDERATED
  assert(level > worker_assignments->current_level || worker_assignments->current_level == 0);
#endif
  assert(level < worker_assignments->num_levels);
  uint64_t hash = (uint64_t)reaction;
  hash = (hash ^ (hash >> 30)) * 0xbf58476d1ce4e5b9;
  hash = (hash ^ (hash >> 27)) * 0x94d049bb133111eb;
  hash = hash ^ (hash >> 31);
  size_t worker = hash % worker_assignments->num_workers_by_level[level];
  size_t num_preceding_reactions =
      lf_atomic_fetch_add(&worker_assignments->num_reactions_by_worker_by_level[level][worker], 1);
  worker_assignments->reactions_by_worker_by_level[level][worker][num_preceding_reactions] = reaction;
}
static void worker_states_init(lf_scheduler_t* scheduler, size_t number_of_workers) {
  worker_states_t* worker_states = scheduler->custom_data->worker_states;
  size_t greatest_worker_number = number_of_workers - 1;
  size_t num_conds = cond_of(greatest_worker_number) + 1;
  worker_states->worker_conds = (lf_cond_t*)malloc(sizeof(lf_cond_t) * num_conds);
  worker_states->cumsum_of_worker_group_sizes = (size_t*)calloc(num_conds, sizeof(size_t));
  worker_states->mutex_held = (bool*)calloc(number_of_workers, sizeof(bool));
  for (size_t i = 0; i < number_of_workers; i++) {
    worker_states->cumsum_of_worker_group_sizes[cond_of(i)]++;
  }
  for (size_t i = 1; i < num_conds; i++) {
    worker_states->cumsum_of_worker_group_sizes[i] += worker_states->cumsum_of_worker_group_sizes[i - 1];
  }
  for (size_t i = 0; i < num_conds; i++) {
    LF_COND_INIT(worker_states->worker_conds + i, &scheduler->env->mutex);
  }
  worker_states->num_loose_threads = (int)scheduler->number_of_workers;
}
static void worker_states_free(lf_scheduler_t* scheduler) {
  worker_states_t* worker_states = scheduler->custom_data->worker_states;
  free(worker_states->worker_conds);
  free(worker_states->mutex_held);
}
static void worker_states_awaken_locked(lf_scheduler_t* scheduler, size_t worker, size_t num_to_awaken) {
  worker_states_t* worker_states = scheduler->custom_data->worker_states;
  worker_assignments_t* worker_assignments = scheduler->custom_data->worker_assignments;
  LF_ASSERT(num_to_awaken <= worker_assignments->max_num_workers, "Sched requested to wake too many workers");
  if ((worker == 0) && (num_to_awaken <= 1)) {
    worker_states->num_loose_threads = 1;
    return;
  }
  size_t greatest_worker_number_to_awaken = num_to_awaken - 1;
  size_t max_cond = cond_of(greatest_worker_number_to_awaken);
  if (!worker_states->mutex_held[worker]) {
    worker_states->mutex_held[worker] = true;
    LF_MUTEX_LOCK(&scheduler->env->mutex);
  }
  worker_states->num_loose_threads = (int)worker_states->cumsum_of_worker_group_sizes[max_cond];
  worker_states->num_loose_threads += worker >= (size_t)worker_states->num_loose_threads;
  worker_states->num_awakened = worker_states->num_loose_threads;
  scheduler->custom_data->level_counter++;
  for (size_t cond = 0; cond <= max_cond; cond++) {
    lf_cond_broadcast(worker_states->worker_conds + cond);
  }
}
static void worker_states_lock(lf_scheduler_t* scheduler, size_t worker) {
  worker_states_t* worker_states = scheduler->custom_data->worker_states;
  worker_assignments_t* worker_assignments = scheduler->custom_data->worker_assignments;
  LF_ASSERT(worker_states->num_loose_threads > 0, "Sched: No loose threads");
  LF_ASSERT(worker_states->num_loose_threads <= (int)worker_assignments->max_num_workers,
            "Sched: Too many loose threads");
  size_t lt = worker_states->num_loose_threads;
  if (lt > 1 || !fast) {
    LF_MUTEX_LOCK(&scheduler->env->mutex);
    assert(!worker_states->mutex_held[worker]);
    worker_states->mutex_held[worker] = true;
  }
}
static void worker_states_unlock(lf_scheduler_t* scheduler, size_t worker) {
  worker_states_t* worker_states = scheduler->custom_data->worker_states;
  if (!worker_states->mutex_held[worker])
    return;
  worker_states->mutex_held[worker] = false;
  LF_MUTEX_UNLOCK(&scheduler->env->mutex);
}
static bool worker_states_finished_with_level_locked(lf_scheduler_t* scheduler, size_t worker) {
  worker_states_t* worker_states = scheduler->custom_data->worker_states;
  worker_assignments_t* worker_assignments = scheduler->custom_data->worker_assignments;
  LF_ASSERT(worker_assignments->num_reactions_by_worker[worker] != 1, "Sched: Current worker not assigned");
  assert(((int64_t)worker_assignments->num_reactions_by_worker[worker]) <= 0);
  int ret = lf_atomic_add_fetch((int*)&worker_states->num_loose_threads, -1);
  assert(ret <= (int)worker_assignments->max_num_workers);
  return (ret == 0);
}
static void worker_states_sleep_and_unlock(lf_scheduler_t* scheduler, size_t worker, size_t level_counter_snapshot) {
  worker_states_t* worker_states = scheduler->custom_data->worker_states;
  worker_assignments_t* worker_assignments = scheduler->custom_data->worker_assignments;
  LF_ASSERT(worker < worker_assignments->max_num_workers, "Sched: Invalid worker");
  LF_ASSERT(worker_states->num_loose_threads <= (int)worker_assignments->max_num_workers,
            "Sched: Too many loose threads");
  if (!worker_states->mutex_held[worker]) {
    LF_MUTEX_LOCK(&scheduler->env->mutex);
  }
  worker_states->mutex_held[worker] = false;
  size_t cond = cond_of(worker);
  if (((level_counter_snapshot == scheduler->custom_data->level_counter) || worker >= worker_states->num_awakened)) {
    do {
      lf_cond_wait(worker_states->worker_conds + cond);
    } while (level_counter_snapshot == scheduler->custom_data->level_counter || worker >= worker_states->num_awakened);
  }
  LF_ASSERT(!worker_states->mutex_held[worker],
            "Sched: Worker doesnt hold the mutex");
  LF_MUTEX_UNLOCK(&scheduler->env->mutex);
}
static void advance_level_and_unlock(lf_scheduler_t* scheduler, size_t worker) {
  worker_assignments_t* worker_assignments = scheduler->custom_data->worker_assignments;
  size_t max_level = worker_assignments->num_levels - 1;
  size_t total_num_reactions;
  while (true) {
    if (worker_assignments->current_level == max_level) {
      data_collection_end_tag(scheduler, worker_assignments->num_workers_by_level,
                              worker_assignments->max_num_workers_by_level);
      set_level(scheduler, 0);
      if (_lf_sched_advance_tag_locked(scheduler)) {
        scheduler->custom_data->should_stop = true;
        worker_states_awaken_locked(scheduler, worker, worker_assignments->max_num_workers);
        worker_states_unlock(scheduler, worker);
        return;
      }
    } else {
#ifdef FEDERATED
      lf_stall_advance_level_federation_locked(worker_assignments->current_level);
#endif
      total_num_reactions = get_num_reactions(scheduler);
      if (!total_num_reactions) {
        worker_assignments->current_level++;
        set_level(scheduler, worker_assignments->current_level);
      }
    }
    total_num_reactions = get_num_reactions(scheduler);
    if (total_num_reactions) {
      size_t num_workers_to_awaken = LF_MIN(total_num_reactions, worker_assignments->num_workers);
      LF_ASSERT(num_workers_to_awaken > 0, "");
      worker_states_awaken_locked(scheduler, worker, num_workers_to_awaken);
      worker_states_unlock(scheduler, worker);
      return;
    }
  }
}
#define START_EXPERIMENTS 8
#define SLOW_EXPERIMENTS 256
#define EXECUTION_TIME_MEMORY 15
static void possible_nums_workers_init(lf_scheduler_t* scheduler) {
  worker_assignments_t* worker_assignments = scheduler->custom_data->worker_assignments;
  data_collection_t* data_collection = scheduler->custom_data->data_collection;
  size_t pnw_length = 4;
  size_t temp = worker_assignments->max_num_workers;
  while ((temp >>= 1))
    pnw_length++;
  data_collection->possible_nums_workers = (size_t*)malloc(pnw_length * sizeof(size_t));
  temp = 1;
  data_collection->possible_nums_workers[0] = 0;
  for (size_t i = 1; i < pnw_length; i++) {
    data_collection->possible_nums_workers[i] = temp;
    temp *= 2;
  }
  assert(temp > worker_assignments->max_num_workers);
}
static int get_jitter(size_t current_state, interval_t execution_time) {
  static const interval_t parallelism_cost_max = 114688;
  if (execution_time < 16384 && current_state == 1)
    return 0;
  int left_score = 16384;
  int middle_score = 65536;
  int right_score = 65536;
  if (execution_time < parallelism_cost_max)
    left_score += parallelism_cost_max - execution_time;
  int result = rand() % (left_score + middle_score + right_score);
  if (result < left_score)
    return -1;
  if (result < left_score + middle_score)
    return 0;
  return 1;
}
static size_t get_nums_workers_neighboring_state(lf_scheduler_t* scheduler, size_t current_state,
                                                 interval_t execution_time) {
  data_collection_t* data_collection = scheduler->custom_data->data_collection;
  size_t jitter = get_jitter(current_state, execution_time);
  if (!jitter)
    return current_state;
  size_t i = 1;
  while (data_collection->possible_nums_workers[i] < current_state)
    i++;
  return data_collection->possible_nums_workers[i + jitter];
}
static void data_collection_init(lf_scheduler_t* scheduler, sched_params_t* params) {
  data_collection_t* data_collection = scheduler->custom_data->data_collection;
  worker_assignments_t* worker_assignments = scheduler->custom_data->worker_assignments;
  data_collection->num_levels = params->num_reactions_per_level_size;
  data_collection->start_times_by_level = (interval_t*)calloc(data_collection->num_levels, sizeof(interval_t));
  data_collection->execution_times_by_num_workers_by_level =
      (interval_t**)calloc(data_collection->num_levels, sizeof(interval_t*));
  data_collection->execution_times_mins = (interval_t*)calloc(data_collection->num_levels, sizeof(interval_t));
  data_collection->execution_times_argmins = (size_t*)calloc(data_collection->num_levels, sizeof(size_t));
  for (size_t i = 0; i < data_collection->num_levels; i++) {
    data_collection->execution_times_argmins[i] = worker_assignments->max_num_workers;
    data_collection->execution_times_by_num_workers_by_level[i] =
        (interval_t*)calloc(worker_assignments->max_num_workers + 1,
                            sizeof(interval_t));
  }
  possible_nums_workers_init(scheduler);
}
static void data_collection_free(lf_scheduler_t* scheduler) {
  data_collection_t* data_collection = scheduler->custom_data->data_collection;
  free(data_collection->start_times_by_level);
  for (size_t i = 0; i < data_collection->num_levels; i++) {
    free(data_collection->execution_times_by_num_workers_by_level[i]);
  }
  free(data_collection->execution_times_by_num_workers_by_level);
  free(data_collection->possible_nums_workers);
}
static void data_collection_start_level(lf_scheduler_t* scheduler, size_t level) {
  data_collection_t* data_collection = scheduler->custom_data->data_collection;
  if (data_collection->collecting_data)
    data_collection->start_times_by_level[level] = lf_time_physical();
}
static void data_collection_end_level(lf_scheduler_t* scheduler, size_t level, size_t num_workers) {
  data_collection_t* data_collection = scheduler->custom_data->data_collection;
  if (data_collection->collecting_data && data_collection->start_times_by_level[level]) {
    interval_t dt = lf_time_physical() - data_collection->start_times_by_level[level];
    if (!data_collection->execution_times_by_num_workers_by_level[level][num_workers]) {
      data_collection->execution_times_by_num_workers_by_level[level][num_workers] = LF_MAX(
          dt,
          2 * data_collection
                  ->execution_times_by_num_workers_by_level[level][data_collection->execution_times_argmins[level]]);
    }
    interval_t* prior_et = &data_collection->execution_times_by_num_workers_by_level[level][num_workers];
    *prior_et = (*prior_et * EXECUTION_TIME_MEMORY + dt) / (EXECUTION_TIME_MEMORY + 1);
  }
}
static size_t restrict_to_range(size_t start_inclusive, size_t end_inclusive, size_t value) {
  assert(start_inclusive <= end_inclusive);
  if (value < start_inclusive)
    return start_inclusive;
  if (value > end_inclusive)
    return end_inclusive;
  return value;
}
static void compute_number_of_workers(lf_scheduler_t* scheduler, size_t* num_workers_by_level,
                                      size_t* max_num_workers_by_level, bool jitter) {
  data_collection_t* data_collection = scheduler->custom_data->data_collection;
  for (size_t level = 0; level < data_collection->num_levels; level++) {
    interval_t this_execution_time =
        data_collection->execution_times_by_num_workers_by_level[level][num_workers_by_level[level]];
    size_t ideal_number_of_workers;
    size_t max_reasonable_num_workers = max_num_workers_by_level[level];
    ideal_number_of_workers = data_collection->execution_times_argmins[level];
    if (jitter) {
      ideal_number_of_workers =
          get_nums_workers_neighboring_state(scheduler, ideal_number_of_workers, this_execution_time);
    }
    int minimum_workers = 1;
    num_workers_by_level[level] =
        restrict_to_range(minimum_workers, max_reasonable_num_workers, ideal_number_of_workers);
  }
}
static void compute_costs(lf_scheduler_t* scheduler, size_t* num_workers_by_level) {
  data_collection_t* data_collection = scheduler->custom_data->data_collection;
  for (size_t level = 0; level < data_collection->num_levels; level++) {
    interval_t score = data_collection->execution_times_by_num_workers_by_level[level][num_workers_by_level[level]];
    if (!data_collection->execution_times_mins[level] | (score < data_collection->execution_times_mins[level]) |
        (num_workers_by_level[level] == data_collection->execution_times_argmins[level])) {
      data_collection->execution_times_mins[level] = score;
      data_collection->execution_times_argmins[level] = num_workers_by_level[level];
    }
  }
}
static void data_collection_end_tag(lf_scheduler_t* scheduler, size_t* num_workers_by_level,
                                    size_t* max_num_workers_by_level) {
  data_collection_t* data_collection = scheduler->custom_data->data_collection;
  if (data_collection->collecting_data && data_collection->start_times_by_level[0]) {
    compute_costs(scheduler, num_workers_by_level);
  }
  data_collection->data_collection_counter++;
  size_t period = 2 + 128 * (data_collection->data_collection_counter > SLOW_EXPERIMENTS);
  size_t state = data_collection->data_collection_counter % period;
  if (state == 0) {
    compute_number_of_workers(scheduler, num_workers_by_level, max_num_workers_by_level,
                              data_collection->data_collection_counter > START_EXPERIMENTS);
    data_collection->collecting_data = true;
  } else if (state == 1) {
    compute_number_of_workers(scheduler, num_workers_by_level, max_num_workers_by_level, false);
    data_collection->collecting_data = false;
  }
}
void lf_sched_init(environment_t* env, size_t number_of_workers, sched_params_t* params) {
  assert(env != GLOBAL_ENVIRONMENT);
  if (!init_sched_instance(env, &env->scheduler, number_of_workers, params)) {
    return;
  }
  lf_scheduler_t* scheduler = env->scheduler;
  scheduler->custom_data = (custom_scheduler_data_t*)calloc(1, sizeof(custom_scheduler_data_t));
  LF_ASSERT_NON_NULL(scheduler->custom_data);
  scheduler->custom_data->worker_states = (worker_states_t*)calloc(1, sizeof(worker_states_t));
  LF_ASSERT_NON_NULL(scheduler->custom_data->worker_states);
  scheduler->custom_data->worker_assignments = (worker_assignments_t*)calloc(1, sizeof(worker_assignments_t));
  LF_ASSERT_NON_NULL(scheduler->custom_data->worker_assignments);
  scheduler->custom_data->data_collection = (data_collection_t*)calloc(1, sizeof(data_collection_t));
  LF_ASSERT_NON_NULL(scheduler->custom_data->data_collection);
  worker_states_init(scheduler, number_of_workers);
  worker_assignments_init(scheduler, number_of_workers, params);
  data_collection_init(scheduler, params);
}
void lf_sched_free(lf_scheduler_t* scheduler) {
  worker_states_free(scheduler);
  worker_assignments_free(scheduler);
  data_collection_free(scheduler);
  free(scheduler->custom_data);
}
reaction_t* lf_sched_get_ready_reaction(lf_scheduler_t* scheduler, int worker_number) {
  assert(worker_number >= 0);
  reaction_t* ret;
  while (true) {
    size_t level_counter_snapshot = scheduler->custom_data->level_counter;
    ret = worker_assignments_get_or_lock(scheduler, worker_number);
    if (ret)
      return ret;
    if (worker_states_finished_with_level_locked(scheduler, worker_number)) {
      advance_level_and_unlock(scheduler, worker_number);
    } else {
      worker_states_sleep_and_unlock(scheduler, worker_number, level_counter_snapshot);
    }
    if (scheduler->custom_data->should_stop) {
      return NULL;
    }
  }
  return (reaction_t*)ret;
}
void lf_sched_done_with_reaction(size_t worker_number, reaction_t* done_reaction) {
  (void)worker_number;
  LF_ASSERT(done_reaction->status != inactive, "");
  done_reaction->status = inactive;
}
void lf_scheduler_trigger_reaction(lf_scheduler_t* scheduler, reaction_t* reaction, int worker_number) {
  LF_ASSERT(worker_number >= -1, "Sched: Invalid worker number");
  if (!lf_atomic_bool_compare_and_swap((int*)&reaction->status, inactive, queued))
    return;
  worker_assignments_put(scheduler, reaction);
}
int lf_sched_add_worker(lf_scheduler_t* scheduler) {
  (void)scheduler;
  return -1;
}
void lf_sched_cancel_add_worker(lf_scheduler_t* scheduler) {
  (void)scheduler;
}
int lf_sched_remove_worker(lf_scheduler_t* scheduler) {
  (void)scheduler;
  return -1;
}
#endif
```

## include/api/reaction_macros.h: lf_async / lf_await documentation (verbatim comment)

```text
 * @brief Invoke a function that may block for a long time without blocking the rest of the program.
 * @ingroup API
 *
 * This macro invokes `func` with the given arguments and evaluates to the value returned by `func`,
 * but it allows logical time to advance and other reactions to execute while `func` is running.
 * The calling reaction must list `action` as an effect, so that the action is in scope. The call is
 * resumed automatically when the event of the action occurs, so no reaction triggered by the
 * action is needed:
 * ```
 * physical action awake
 * reaction(startup) -> awake {= int result = lf_async(awake, slow, 50); ... =}
 * ```
 * Reactions triggered by the action, if any, still execute at the tag of its event.
 * A physical action is dedicated to the reaction that calls `lf_async()` on it. The same reaction
 * may call it more than once, and a call from any other reaction is a fatal error.
 * The `action` may instead be a logical action. A logical action is scheduled before `func` is
 * invoked, at the current tag plus the action's minimum delay (or, if no minimum delay is given,
 * one microstep later than the current tag). A physical action is scheduled when `func` returns,
 * at the physical time then. Hence, the logical time after the `lf_async()` call will be determined
 * by the physical time when `func` returns.
 *
 * Specifically:
 *
 * 1. The `func` is invoked with the given arguments, and its return value becomes the return value of the `lf_async()`
 * call.
 * 2. Any outputs set before a call to `lf_async()` are produced at the current tag. During the
 *    call to `lf_async()`, the tag advances. Any outputs set after the call will be produced at the new tag.
 * 3. If `action` is logical, when `lf_async()` returns, the tag will be at least one microstep later than
 *    the current tag before the call to `lf_async()`. If a `min_delay` is given for the logical action, then
 *    logical time will be at least that delay later.  Outputs set after the call to `lf_async()` are produced
 *    at the new tag.
 * 4. If `action` is physical, it is scheduled when `func` returns. The calling thread then blocks until the
 *    event of `action` occurs. If `action` is logical and its delay elapses before `func` returns, the
 *    scheduler waits for `func` to return when it reaches the level of the calling reaction, so logical
 *    time does not advance past that tag. The calling reaction continues at the tag of the event, when
 *    the scheduler reaches that reaction's level, after every reaction at a lower level, and a higher
 *    level does not start until the continuation has completed. Several reactions may suspend on one
 *    logical action; each continues at its own level. A second call for the same logical action and tag
 *    does not schedule another event.
 * 5. To ensure that other reactions can execute while `func` is running, if needed (see the caveats below),
 *    a worker thread is automatically added to the pool of the environment (see @ref lf_add_worker_thread()).
 *    Then the worker thread executing the reaction that calls `lf_async()` temporarily leaves the pool.
 *    The remaining workers may therefore advance logical time and execute other reactions as if the
 *    calling reaction had completed.
 * 6. When `lf_async()` returns, the calling thread rejoins the pool.
 *
 * Caveats:
 *
 * - `func` must return a value; functions returning `void` are not supported.
 * - The value of state variables is not preserved across `lf_async()` calls. Other reactions in this
 *   reactor may have modified them before `lf_async()` returns.
 * - The calling reaction counts as executing while it is suspended. If it is triggered again at an
 *   intervening tag, that triggering is dropped. Other reactions of the same reactor can execute at
 *   intervening tags, so state shared with them should be handled with care.
 * - The reactions of the reactor are mutually exclusive. The first call creates a reactor mutex if
 *   the reactor does not already have one. This is similar to reactors with watchdogs.
 * - At least one worker thread is added to the pool, and it persists until the program terminates.
 *   Additional worker thread will be added only if there are multiple simultaneous calls to `lf_async()`
 *   pending completion.
 * - If the program stops before the event of the action occurs, the call returns at the stop tag after
 *   the shutdown reactions have executed. Any further `lf_async()` call made by the resumed reaction
 *   invokes `func` directly without suspending.
 * - This requires the threaded runtime with the NP (default) or GEDF_NP scheduler, and a compiler that
 *   supports statement expressions and `__typeof__` (GCC and Clang do).
 *
 * @param action The logical or physical action that resumes this call, as it is in scope in the
 * calling reaction. The reaction must list it as an effect.
 * @param func The function to invoke.
 * @param ... The arguments to pass to `func`.
 * @return The value returned by `func`.
 */
#define lf_async(action, func, ...)                                                                                    \
 * @brief Suspend this reaction until the specified input port is next set.
 * @ingroup API
 *
 * Like `lf_async()`, this allows logical time to advance and other reactions to execute while the
 * calling reaction is suspended. The remainder of the reaction executes at the tag at which the
 * port is next set, after every reaction at a lower level, including any reaction of this reactor
 * triggered by the port. Unlike `lf_async()`, no function is invoked and no action is needed.
 * The calling reaction must list `port` as a trigger or source so that it is in scope. For example,
 * a reaction that sends a request and waits for the response to arrive on an input:
 * ```
 * reaction(startup) response -> request {=
 *   lf_set(request, 42);
 *   lf_await(response);
 *   // Now at the tag at which the response arrived, and response->value is available.
 * =}
 * ```
 * Several reactions of the reactor may be suspended on the same port at once; setting the port
 * resumes all of them. If the program stops before the port is set, `lf_await()` returns at the
 * stop tag so that the reaction can complete. See @ref _lf_await() for details, and see
 * `lf_async()` for the caveats, which also apply.
 *
 * The port must be a single, non-mutable input port of this reactor, named directly. Anything else,
 * such as a multiport, a channel of a multiport, a mutable input, or a port of a contained reactor,
 * is rejected at compile time with an error that mentions
 * `_lf_await_requires_a_single_non_mutable_input_port__` followed by the name. The code generator
 * declares that identifier for each eligible input that is in scope.
 *
 * @param port A single, non-mutable input port of this reactor, as it is in scope in the reaction body.
 */
#define lf_await(port) ((void)_lf_await_requires_a_single_non_mutable_input_port__##port, _lf_await(self, (port)))
```
