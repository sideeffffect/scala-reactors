# Same-tag action collisions in five LF runtimes (code excerpts)

> Source: https://github.com/lf-lang/reactor-c (abbf0aa); https://github.com/lf-lang/reactor-cpp (836f22e); https://github.com/lf-lang/reactor-ts (93af511); https://github.com/lf-lang/reactor-rs (e567654); https://github.com/lf-lang/reactor-uc (a189629)
> Collected: 2026-12-02
> Published: Unknown

- Note: EXCERPTS from `git clone` checkouts at the commits above. Verbatim code; only the parts
  that decide what happens when two events of one action get the same tag.

## reactor-c: lib/schedule.c, lf_schedule_trigger, min_spacing branch (lines 222-290)

```c
  } else if (!trigger->is_timer && trigger->last_tag.time != NEVER) {
    // There is a min_spacing and there exists a previously
    // scheduled event. It determines the
    // earliest time at which the new event can be scheduled.
    // Check to see whether the event is too early.
    instant_t earliest_time = lf_time_add(trigger->last_tag.time, min_spacing);
    LF_PRINT_DEBUG("There is a previously scheduled event; earliest possible time "
                   "with min spacing: " PRINTF_TIME,
                   earliest_time);
    // If the event is early, see which policy applies.
    if (earliest_time > intended_tag.time || (earliest_time == intended_tag.time && min_spacing == 0)) {
      LF_PRINT_DEBUG("Event is early.");
      event_t *dummy, *found;
      switch (trigger->policy) {
      case drop:
        LF_PRINT_DEBUG("Policy is drop. Dropping the event.");
        // Recycle the new event and decrement the
        // reference count of the token.
        _lf_done_using(token);
        lf_recycle_event(env, e);
        return (0);
      case replace:
        LF_PRINT_DEBUG("Policy is replace. Replace the previous event's payload with new payload.");
        // If the event with the previous tag is still on the event
        // queue, then replace the token. To find this event, we have
        // to construct a dummy event_t struct.
        dummy = lf_get_new_event(env);
        dummy->trigger = trigger;
        dummy->base.tag = trigger->last_tag;
        found = (event_t*)pqueue_tag_find_equal_same_tag(env->event_q, (pqueue_tag_element_t*)dummy);

        if (found != NULL) {
          // Recycle the existing token and the new event
          // and update the token of the existing event.
          lf_replace_token(found, token);
          lf_recycle_event(env, e);
          lf_recycle_event(env, dummy);
          // Leave the last_tag the same.
          return (0);
        }
        lf_recycle_event(env, dummy);

        // If the preceding event _has_ been handled, then adjust
        // the tag to defer the event.
        intended_tag = (tag_t){.time = earliest_time, .microstep = 0};
        break;
      case update:
        LF_PRINT_DEBUG("Policy is update. Drop the previous event and insert a new event.");
        // If the event with the previous tag is still on the event
        // queue, then drop the previous event. To find this event, we have
        // to construct a dummy event_t struct.
        dummy = lf_get_new_event(env);
        dummy->trigger = trigger;
        dummy->base.tag = trigger->last_tag;
        found = (event_t*)pqueue_tag_find_equal_same_tag(env->event_q, (pqueue_tag_element_t*)dummy);

        if (found != NULL) {
          // Remove the previous event.
          pqueue_tag_remove(env->event_q, (pqueue_tag_element_t*)found);
        }
        // Recycle the dummy event used to find the previous event.
        lf_recycle_event(env, dummy);
        break;
      default:
        // Default policy is defer
        intended_tag = (tag_t){.time = earliest_time, .microstep = 0};
        break;
      }
    }
```

## reactor-c: core/reactor_common.c, _lf_schedule_at_tag (used by federated input and mode history re-entry), lines 600-630

```c

#ifdef FEDERATED_DECENTRALIZED
  // Set the intended tag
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
      // Replace the payload of the event at the head with our
      // current payload.
      lf_replace_token(found, token);
      lf_recycle_event(env, e);
      return 0;
      break;
    default:
      // Adding a microstep to the original
      // intended tag.
      tag.microstep++;
      e->base.tag = tag;
      if (lf_is_tag_after_stop_tag(env, tag)) {
        // Scheduling e will incur a microstep after the stop tag,
        // which is illegal.
```

## reactor-cpp: include/reactor-cpp/impl/action_impl.hh (lines 25-45)

`events_` is a map from tag to value: a second schedule at the same tag overwrites.

```cpp

  auto* scheduler = environment()->scheduler();
  if (is_logical()) {
    time_delay += this->min_delay();
    auto tag = Tag::from_logical_time(scheduler->logical_time()).delay(time_delay);

    scheduler->schedule_sync(this, tag);
    events_[tag] = value_ptr;
  } else {
    std::lock_guard<std::mutex> lock{mutex_events_};
    // We must call schedule_async while holding the mutex, because otherwise
    // the scheduler could already start processing the event that we schedule
    // and call setup() on this action before we insert the value in events_.
    // Holding both the local mutex mutex_events_ and the scheduler mutex (in
    // schedule async) should not lead to a deadlock as the scheduler will
    // only hold one of the two mutexes at once.
    auto tag = scheduler->schedule_async(this, time_delay);
    events_[tag] = value_ptr;
  }
}

```

## reactor-ts: src/core/event.ts, TaggedEvent.updateIfDuplicateOf (lines 47-58)

```ts
  updateIfDuplicateOf(node: PrioritySetElement<Tag> | undefined): boolean {
    if (node != null && node instanceof TaggedEvent) {
      if (
        this.trigger === node.trigger &&
        this.tag.isSimultaneousWith(node.tag)
      ) {
        node.value = this.value; // update the value
        return true;
      }
    }
    return false;
  }
```

## reactor-rs: src/actions.rs, schedule_future_value (lines 60-75)

```rust
impl<K, T: Sync> Action<K, T> {
    /// Record a future value that can be queried at a future logical time.
    /// Note that we don't check that the given time is in the future. If it's
    /// in the past, the value will never be reclaimed.
    ///
    ///
    #[inline]
    pub(crate) fn schedule_future_value(&mut self, time: EventTag, value: Option<T>) {
        match self.map.entry(Reverse(time)) {
            Entry::Vacant(e) => e.insert(value),
            Entry::Occupied(ref mut e) => {
                trace!("Value overwritten in an action for tag {}", time);
                trace!("This means an action was scheduled several times for the same tag.");
                e.replace(value)
            }
        }
```

## reactor-uc: src/action.c, Action_prepare (lines 15-30) and Action_schedule (lines 50-120)

```c
  Environment* env = self->parent->env;
  Action* act = (Action*)self;
  Scheduler* sched = env->scheduler;
  if (act->payload_pool.payload_size > 0) {
    memcpy(act->value_ptr, event->super.payload, act->payload_pool.payload_size);
  }

  if (self->is_present) {
    LF_WARN(TRIG, "Action %p is already present at this tag. Its value was overwritten", self);
  } else {
    sched->register_for_cleanup(sched, self);
    for (size_t i = 0; i < act->effects.size; i++) {
      validate(sched->add_to_reaction_queue(sched, act->effects.reactions[i]) == LF_OK);
    }
  }

/* ... */
    base_tag.time = env->get_physical_time(env);
  } else {
    base_tag = sched->current_tag(sched);
  }

  tag_t tag = lf_delay_tag(base_tag, total_offset);

  instant_t earliest_time = lf_time_add(self->last_event_time, self->min_spacing);

  const bool buffer_full = self->events_scheduled >= self->max_pending_events;
  const bool violates_min_spacing = earliest_time > tag.time;

  if (buffer_full || violates_min_spacing || (earliest_time == tag.time && self->min_spacing == 0LL)) {
    LF_DEBUG(TRIG, "Applying policy %d on action %p.", self->policy, self);

    switch (self->policy) {
    case ACTION_POLICY_DROP:
      LF_WARN(TRIG, "Dropping event on action %p scheduled at time (%lld, %d).", self, tag.time, tag.microstep);
      return LF_OK;

    case ACTION_POLICY_UPDATE:
      if (sched->cancel_event(sched, (Trigger*)self, self->last_event_time) == LF_OK) {
        self->events_scheduled--;
      }
      break;

    case ACTION_POLICY_REPLACE:
      if (sched->replace_event_payload(sched, (Trigger*)self, self->last_event_time, value) == LF_OK) {
        return LF_OK;
      }
    /* fallthrough - no existing event, defer to earliest_time (or drop if buffer is full) */
    case ACTION_POLICY_DEFER:
    default:
      if (buffer_full) {
        LF_ERR(TRIG, "Action event buffer is full, dropping event. Capacity is %zu", self->max_pending_events);
        return LF_VALUE_BUFFER_FULL;
      }
      if (violates_min_spacing) {
        tag.microstep = 0;
        tag.time = earliest_time;
      }
      LF_DEBUG(TRIG, "Deferring event on action %p to time (%lld, %d).", self, tag.time, tag.microstep);

      break;
    }
  }

  // If the event is scheduled at the current tag, we need to increment the microstep to ensure that the event is
  // scheduled after the currently executing reactions.
  if (lf_tag_compare(tag, base_tag) <= 0) {
    tag.time = base_tag.time;
    tag.microstep = base_tag.microstep + 1;
  }

  // Only allocate and copy payload if a new event is actually being scheduled. In the case of "drop" and "replace"
  // policies we don't want to allocate a new payload.
  if (value != NULL) {
    ret = self->payload_pool.allocate(&self->payload_pool, &payload);
    validate(ret == LF_OK);
    memcpy(payload, value, self->payload_pool.payload_size);
  }

  Event event = EVENT_INIT(tag, (Trigger*)self, payload);

  ret = sched->schedule_at(sched, &event);

  if (ret == LF_OK) {
    self->events_scheduled++;
    self->last_event_time = tag.time;
  } else {
    LF_ERR(TRIG, "Failed to schedule event on action %p at time (%lld, %d).", self, tag.time, tag.microstep);
```

## reactor-uc: test/lf/src/DelayedActionDuplicate.ulf (head)

```

@platform("native")
@fast(true)
@timeout(5s)
main reactor {
  timer t(0, 1 sec)
  // Default should be the same as a(0, 1 nsec, "defer").
  @max_pending_events(10)
  logical action a(0, 1 nsec, "defer"): int  
  @max_pending_events(10)
  logical action b(0, 0, "drop"): int
  @max_pending_events(10)
  logical action c(0, 0, "replace"): int
  @max_pending_events(10)
  logical action d(0, 0, "update"): int
  state count_a: int = 0
  state count_a_r: int = 0
  state count_b: int = 0
  state count_b_r: int = 0
  state count_c: int = 0
```

## reactor-ts: src/core/action.ts (min inter-arrival, lines 13, 38, 145-160)

```ts
const defaultMIT = TimeValue.withUnits(1, TimeUnit.nsec); // FIXME
  readonly minInterArrival: TimeValue = defaultMIT;
   * the current logical time (plus one microstep) is used as the offset.
   * @param minDelay Optional. Defaults to 0. Specifies the intrinsic delay of
   * any events resulting from scheduling this action.
   * @param minInterArrival Optional. Defaults to 1 nsec. Specifies the minimum
   * intrinsic delay between to occurrences of this action.
   */
  constructor(
    __container__: Reactor,
    origin: Origin,
    minDelay: TimeValue = TimeValue.secs(0),
    minInterArrival: TimeValue = defaultMIT
  ) {
    super(__container__);
    this.origin = origin;
    this.minDelay = minDelay;
  }

  public toString(): string {
    return this._getFullyQualifiedName();
  }
}
```
