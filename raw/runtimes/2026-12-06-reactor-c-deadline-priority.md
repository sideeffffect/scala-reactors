# reactor-c and lfc: deadline priority (inferred deadline, level), and the LF tests that check it

> Source: https://github.com/lf-lang/reactor-c (branch main, commit cce628a82ddcb5d249f80e8bc19400070c5726c9): core/reactor_common.c, core/reactor.c, core/environment.c, core/utils/pqueue.c, core/utils/pqueue_base.c, core/threaded/scheduler_GEDF_NP.c; https://github.com/lf-lang/lingua-franca (commit f98cfbed83cb1b994aaadc414884198110c1b34a): core/src/main/java/org/lflang/generator/ReactionInstanceGraph.java, ReactionInstance.java, c/CTriggerObjectsGenerator.java, test/C/src/DeadlinePriority.lf, DeadlineInherited.lf, DeadlineWithAfterDelay.lf, DeadlineWithBanks.lf; https://github.com/lf-lang/reactor-cpp (branch master): lib/reaction.cc, lib/scheduler.cc
> Collected: 2026-12-06
> Published: Unknown

Excerpts only (verbatim), for feature 009 (deadline priority). Search result: only the C target
(and the Python target, which runs on reactor-c) has deadline priority tests; the Cpp, Rust and
TypeScript test suites have none, and reactor-cpp, reactor-rs, reactor-ts and reactor-uc order
reactions by level (or topological order) only: their schedulers do not read the deadline.

## reactor-c core/reactor_common.c: `lf_combine_deadline_and_level`

```c
index_t lf_combine_deadline_and_level(interval_t deadline, int level) {
  if (deadline > (interval_t)(ULLONG_MAX >> 16))
    return ((ULLONG_MAX >> 16) << 16) | level;
  else
    return (deadline << 16) | level;
}
```

## reactor-c core/environment.c: the reaction queue of the single-threaded runtime

```c
  env->reaction_q = pqueue_init(INITIAL_REACT_QUEUE_SIZE, in_reverse_order, get_reaction_index, get_reaction_position,
                                set_reaction_position, reaction_matches, print_reaction);
```

## reactor-c core/utils/pqueue.c

```c
int in_reverse_order(pqueue_pri_t thiz, pqueue_pri_t that) { return (thiz > that) ? 1 : (thiz < that) ? -1 : 0; }
pqueue_pri_t get_reaction_index(void* reaction) { return ((reaction_t*)reaction)->index; }
```

## reactor-c core/utils/pqueue_base.c: `bubble_up` (the root holds the smallest index)

```c
static size_t bubble_up(pqueue_t* q, size_t i) {
  size_t parent_node;
  void* moving_node = q->d[i];
  pqueue_pri_t moving_pri = q->getpri(moving_node);

  for (parent_node = LF_PARENT(i); ((i > 1) && q->cmppri(q->getpri(q->d[parent_node]), moving_pri) == 1);
       i = parent_node, parent_node = LF_PARENT(i)) {
    q->d[i] = q->d[parent_node];
    q->setpos(q->d[i], i);
  }

  q->d[i] = moving_node;
  q->setpos(moving_node, i);
  return i;
}
```

## reactor-c core/reactor.c: `_lf_trigger_reaction` and the start of `_lf_do_step` (single-threaded)

```c
void _lf_trigger_reaction(environment_t* env, reaction_t* reaction, int worker_number) {
  (void)worker_number;
  assert(env != GLOBAL_ENVIRONMENT);

#ifdef MODAL_REACTORS
  // Check if reaction is disabled by mode inactivity
  if (!_lf_mode_is_active(reaction->mode)) {
    LF_PRINT_DEBUG("Suppressing downstream reaction %s due inactivity of mode %s.", reaction->name,
                   reaction->mode->name);
    return; // Suppress reaction by preventing entering reaction queue
  }
#endif
  // Do not enqueue this reaction twice.
  if (reaction->status == inactive) {
    LF_PRINT_DEBUG("Enqueueing downstream reaction %s, which has level %lld.", reaction->name,
                   reaction->index & 0xffffLL);
    reaction->status = queued;
    if (pqueue_insert(env->reaction_q, reaction) != 0) {
      lf_print_error_and_exit("Could not insert reaction into reaction_q");
    }
  }
}

int _lf_do_step(environment_t* env) {
  assert(env != GLOBAL_ENVIRONMENT);

  // Invoke reactions.
  while (pqueue_size(env->reaction_q) > 0) {
    // lf_print_snapshot();
    reaction_t* reaction = (reaction_t*)pqueue_pop(env->reaction_q);
    reaction->status = running;
  ...
```

## reactor-c core/threaded/scheduler_GEDF_NP.c

```c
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

static void advance_level(lf_scheduler_t* scheduler) {
  if (++scheduler->custom_data->current_level > scheduler->max_reaction_level) {
    // Since the reaction queue is not empty, we must be cycling back to level 0 due to deadlines
    // having been given precedence over levels.  Reset the current level to 1.
    scheduler->custom_data->current_level = 0;
  }
  // Release continuations at this level before considering a higher one. A resumed thread is a
  // busy worker, so the caller will not advance again until it has finished. The caller holds
  // the environment mutex. The list is empty unless a reaction has deferred a continuation.
  if (scheduler->env->async_deferred != NULL) {
    _lf_async_release_level_locked(scheduler->env, scheduler->custom_data->current_level);
  }
  LF_PRINT_DEBUG("Scheduler: Advancing to next reaction level %zu.", scheduler->custom_data->current_level);
#ifdef FEDERATED
  // In case there are blocking network input reactions at this level, stall.
  lf_stall_advance_level_federation_locked(scheduler->custom_data->current_level);
#endif
}

reaction_t* lf_sched_get_ready_reaction(lf_scheduler_t* scheduler, int worker_number) {
  // Need to lock the environment mutex.
  LF_PRINT_DEBUG("Scheduler: Worker %d locking environment mutex.", worker_number);
  LF_MUTEX_LOCK(&scheduler->env->mutex);
  LF_PRINT_DEBUG("Scheduler: Worker %d locked environment mutex.", worker_number);

  // Iterate until the stop_tag is reached or the event queue is empty.
  while (!scheduler->should_stop) {
    reaction_t* reaction_to_return = (reaction_t*)pqueue_peek(scheduler->custom_data->reaction_q);
    if (reaction_to_return != NULL) {
      // Found a reaction.  Check the level.  Notice that because of deadlines, the current level
      // may advance to the maximum and then back down to 0.
      if (LF_LEVEL(reaction_to_return->index) == scheduler->custom_data->current_level) {
        // Found a reaction at the current level.
        LF_PRINT_DEBUG("Scheduler: Worker %d found a reaction at level %zu.", worker_number,
                       scheduler->custom_data->current_level);
        // Remove the reaction from the queue.
        pqueue_pop(scheduler->custom_data->reaction_q);

        // If there is another reaction at the current level and an idle thread, then
        // notify an idle thread.
        reaction_t* next_reaction = (reaction_t*)pqueue_peek(scheduler->custom_data->reaction_q);
        if (next_reaction != NULL && LF_LEVEL(next_reaction->index) == scheduler->custom_data->current_level &&
            scheduler->number_of_idle_workers > 0) {
          // Notify an idle thread. Note that we could do a broadcast here, but it's probably not
          // a good idea because all workers awakened need to acquire the same mutex to examine the
          // reaction queue. Only one of them will acquire the mutex, and that worker can check whether
          // there are further reactions on the same level that warrant waking another worker thread.
          // So we opt to wake one other worker here rather than broadcasting.
          LF_COND_SIGNAL(&scheduler->custom_data->reaction_q_changed);
        }
        LF_MUTEX_UNLOCK(&scheduler->env->mutex);
        return reaction_to_return;
      } else {
        // Found a reaction at a level other than the current level.
        LF_PRINT_DEBUG("Scheduler: Worker %d found a reaction at level %lld. Current level is %zu", worker_number,
                       LF_LEVEL(reaction_to_return->index), scheduler->custom_data->current_level);
        // We need to wait to advance to the next level or get a new reaction at the current level.
        if (scheduler->number_of_idle_workers == scheduler->number_of_workers - 1) {
          // All other workers are idle.  Advance to the next level.
          advance_level(scheduler);
        } else {
          // Some workers are still working on reactions on the current level.
          // Wait for them to finish.
          wait_for_reaction_queue_updates(scheduler, worker_number);
        }
      }
    } else {
      // The reaction queue is empty.
      LF_PRINT_DEBUG("Worker %d finds nothing on the reaction queue.", worker_number);

      // If all other workers are idle, then we are done with this tag.
      if (scheduler->number_of_idle_workers == scheduler->number_of_workers - 1) {
        // Last thread to go idle. Check whether there are any deferred continuations at the current level.
        if (scheduler->env->async_deferred != NULL &&
            scheduler->custom_data->current_level < scheduler->max_reaction_level) {
          advance_level(scheduler);
          continue;
        }
        LF_PRINT_DEBUG("Scheduler: Worker %d is advancing the tag.", worker_number);
        if (advance_tag(scheduler)) {
          // Stop tag has been reached.
          break;
        }
      } else {
        // Some other workers are still working on reactions on the current level.
        // Wait for them to finish.
        wait_for_reaction_queue_updates(scheduler, worker_number);
      }
    }
  }

  // It's time for the worker thread to stop and exit.
  LF_MUTEX_UNLOCK(&scheduler->env->mutex);
  return NULL;
}
```

## lfc ReactionInstanceGraph.java: `assignInferredDeadlines`

```java
  /**
   * This function assigns inferred deadlines to all the reactions in the graph. It is modeled after
   * `assignLevels` but it starts at the leaf nodes, but it does not destroy the graph.
   */
  private void assignInferredDeadlines() {
    List<Runtime> start = new ArrayList<>(leafNodes());
    Set<Runtime> visited = new HashSet<>();

    // All leaf nodes have deadline initialized to their declared deadline or MAX_VALUE
    while (!start.isEmpty()) {
      Runtime origin = start.remove(0);
      visited.add(origin);
      Set<Runtime> upstreamAdjacentNodes = getUpstreamAdjacentNodes(origin);

      // Visit upstream nodes.
      for (Runtime upstream : upstreamAdjacentNodes) {
        // If the upstream node has been visited, then we have a cycle, which will be
        // an error condition. Skip it.
        if (visited.contains(upstream)) continue;
        // Update deadline of upstream node if origins deadline is earlier.
        if (origin.deadline.isEarlierThan(upstream.deadline)) {
          upstream.deadline = origin.deadline;
        }
        // Determine whether the upstream node is now a leaf node.
        var isLeaf = true;
        for (Runtime downstream : getDownstreamAdjacentNodes(upstream)) {
          if (!visited.contains(downstream)) isLeaf = false;
        }
        if (isLeaf) start.add(upstream);
      }
    }
  }
```

## lfc ReactionInstance.java: initial deadline of a runtime instance

```java
    public Runtime(int id) {
      this.dominating = null;
      this.id = id;
      this.level = 0;
      if (ReactionInstance.this.declaredDeadline != null) {
        this.deadline = ReactionInstance.this.declaredDeadline.maxDelay;
      } else {
        this.deadline = TimeValue.MAX_VALUE;
      }
```

## lfc CTriggerObjectsGenerator.java: `setReactionPriorities`, scenario 1

```java
      if (levelSet.size() == 1 && deadlineSet.size() == 1) {
        // Scenario (1)
        var reactionIndex =
            "lf_combine_deadline_and_level("
                + inferredDeadline.toNanoSeconds()
                + ", "
                + level
                + ")";

        temp.pr(
            String.join(
                "\n",
                "// index is the OR of level " + level + " and ",
                "// deadline " + inferredDeadline.toNanoSeconds() + " shifted left 16 bits.",
                CUtil.reactionRef(r) + ".index = " + reactionIndex + ";"));
      } else if (levelSet.size() == 1 && deadlineSet.size() > 1) {
        // Scenario 2
```

## reactor-cpp lib/reaction.cc and lib/scheduler.cc (no deadline priority)

The deadline is only checked when the reaction starts (`if (lag > deadline_) { deadline_handler_(); }`,
lib/reaction.cc lines 109-113); the scheduler processes "reactions of priority
reaction_queue_pos_" (lib/scheduler.cc line 216), where the position is the level.

## LF test test/C/src/DeadlinePriority.lf

```lf
// Test to verify that deadline gives priority
target C {
  timeout: 1 sec,
  single-threaded: true
}

preamble {=
  extern int global_cnt;
=}

reactor NoDeadline {
  preamble {=
    int global_cnt = 0;
  =}
  timer t(0 msec, 100 msec)

  reaction(t) {=
    global_cnt++;
  =}
}

reactor WithDeadline {
  timer t(0 msec, 100 msec)

  reaction(t) {=
    if (global_cnt != 0) {
      lf_print_error_and_exit("Deadline reaction was not executed first. cnt=%i", global_cnt);
    }
    global_cnt--;
  =} deadline(100 sec) {=  =}
}

main reactor {
  a = new NoDeadline()
  b = new WithDeadline()
}
```

## LF test test/C/src/DeadlineInherited.lf

```lf
// Test to verify that deadline priority are inherited
target C {
  timeout: 1 sec,
  single-threaded: true
}

preamble {=
  extern int global_cnt;
=}

reactor NoDeadline {
  preamble {=
    int global_cnt = 0;
  =}
  timer t(0 msec, 100 msec)

  reaction(t) {=
    global_cnt++;
  =}
}

reactor WithDeadline {
  timer t(0 msec, 100 msec)

  reaction(t) {=  =}

  reaction(t) {=
    if (global_cnt != 0) {
      lf_print_error_and_exit("Deadline reaction was not executed first. cnt=%i", global_cnt);
    }
    global_cnt--;
  =} deadline(100 sec) {=  =}
}

main reactor {
  a = new NoDeadline()
  b = new WithDeadline()
}
```

## LF test test/C/src/DeadlineWithAfterDelay.lf

```lf
// Test to verify that deadline priority are inherited when using after delays
target C {
  timeout: 1 sec,
  single-threaded: true
}

preamble {=
  extern int global_cnt;
=}

reactor Source {
  preamble {=
    int global_cnt = 0;
  =}

  output out: int
  timer t(0 msec, 100 msec)

  reaction(t) -> out {=
    lf_set(out, 1);
    global_cnt++;
  =}
}

reactor SinkWithDeadline {
  input in: int

  reaction(in) {=
    global_cnt--;
    if (global_cnt != 0) {
      lf_print_error_and_exit("Deadline reaction was not executed first. cnt=%i", global_cnt);
    }
  =} deadline(100 sec) {=  =}
}

main reactor {
  a = new Source()
  b = new SinkWithDeadline()
  a.out -> b.in after 100 msec  // a.out -> b.in
}
```

## LF test test/C/src/DeadlineWithBanks.lf

```lf
/**
 * This program verifies that reactions inside banks inherit the correct priority from their
 * downstream reactions. A global variable is used to check execution order. Threading is disabled
 */
target C {
  single-threaded: true,
  timeout: 300 msec,
  build-type: Debug
}

preamble {=
  extern volatile int global_cnt;
=}

reactor Bank(bank_index: int = 0) {
  preamble {=
    volatile int global_cnt = 0;
  =}

  timer t(0, 100 msec)
  output out: int

  reaction(t) -> out {=
    int exp_cnt;
    switch(self->bank_index) {
      case 0: {
        exp_cnt = 3;
        break;
      }
      case 1: {
        exp_cnt = 1;
        break;
      }
      case 2: {
        exp_cnt = 0;
        break;
      }
      case 3: {
        exp_cnt = 2;
        break;
      }
    }
    if (global_cnt != exp_cnt) {
      lf_print_error_and_exit("global_cnt=%i expected=%i\n", global_cnt, exp_cnt);
    }
    global_cnt++;

    if (self->bank_index==0) {
      global_cnt=0;
    }
  =}
}

reactor Sink(dead: time = 0) {
  input in: int

  reaction(in) {=  =} deadline(dead) {=  =}
}

main reactor {
  rp = new[4] Bank()
  s1 = new Sink(dead = 14 msec)
  s2 = new Sink(dead = 12 msec)
  s3 = new Sink(dead = 11 msec)
  s4 = new Sink(dead = 13 msec)

  rp.out -> s1.in, s2.in, s3.in, s4.in
}
```
