# reactor-c NP scheduler and reactor-cpp scheduler: how a level's reactions reach worker threads

> Source: https://github.com/lf-lang/reactor-c/blob/cce628a82ddcb5d249f80e8bc19400070c5726c9/core/threaded/scheduler_NP.c and https://github.com/lf-lang/reactor-cpp/blob/836f22e82193ef66101ffbf756c24395e58b083c/lib/scheduler.cc
> Collected: 2026-12-06
> Published: unknown (main branch at commit reactor-c cce628a82ddcb5d249f80e8bc19400070c5726c9, reactor-cpp master 836f22e82193ef66101ffbf756c24395e58b083c)

Verbatim excerpts. Kept: reactor-c NP scheduler (distribute, notify, try-advance, wait-for-work, get-ready-reaction, done-with-reaction); reactor-cpp Worker::work, Scheduler::schedule, ReadyQueue::fill_up, and the constructor flag using_workers_.

## reactor-c core/threaded/scheduler_NP.c (lines 118-296)

```c

/**
 * @brief Distribute any reaction that is ready to execute to idle worker
 * thread(s).
 *
 * @return 1 if any reaction is ready. 0 otherwise.
 */
static int _lf_sched_distribute_ready_reactions(lf_scheduler_t* scheduler) {
  // Note: All the threads are idle, which means that they are done inserting
  // reactions. Therefore, the reaction vectors can be accessed without
  // locking a mutex.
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
    // Resume lf_async()/lf_await() continuations at this level before any higher level runs,
    // including when this level has no queued reaction. The deferred list is written only by a
    // worker executing a reaction, and this function runs only when every worker is idle. The
    // idle-count updates are full barriers, so a deferral made before that worker went idle is
    // visible here, and the empty check needs no lock. Hold the mutex across a resume so a
    // continuation cannot finish and rejoin the idle count before this worker has left it.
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

/**
 * @brief If there is work to be done, notify workers individually.
 *
 * This assumes that the caller is not holding any thread mutexes.
 */
static void _lf_sched_notify_workers(lf_scheduler_t* scheduler) {
  // Calculate the number of workers that we need to wake up, which is the
  // number of reactions enabled at this level.
  // Note: All threads are idle, unless this worker already left the idle count in order to
  // release an lf_async() continuation at this level.
  // There is no need to lock the mutex while accessing the index for the current level.
  int number_of_idle_workers = LF_WORKER_COUNTS_IDLE(_lf_sched_load_worker_counts(scheduler));
  size_t reactions_at_level = (size_t)scheduler->indexes[scheduler->custom_data->next_reaction_level - 1];
  size_t workers_to_awaken;
  if (scheduler->custom_data->caller_accounted_busy) {
    // This worker will try to run one reaction. Wake one idle worker per remaining reaction.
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

  // The awakened workers, including the caller, are no longer idle.
  lf_atomic_fetch_add64(&scheduler->custom_data->worker_counts, -(int64_t)workers_to_awaken);
  LF_PRINT_DEBUG("Scheduler: New number of idle workers: %zu.", (size_t)number_of_idle_workers - workers_to_awaken);

  if (workers_to_awaken > 1) {
    // Notify all the workers except the worker thread that has called this
    // function.
    lf_semaphore_release(scheduler->custom_data->semaphore, (workers_to_awaken - 1));
  }
}

/**
 * @brief Signal all worker threads that it is time to stop.
 *
 */
static void _lf_sched_signal_stop(lf_scheduler_t* scheduler) {
  scheduler->should_stop = true;
  int number_of_workers = LF_WORKER_COUNTS_WORKERS(_lf_sched_load_worker_counts(scheduler));
  lf_semaphore_release(scheduler->custom_data->semaphore, number_of_workers - 1);
}

/**
 * @brief Advance tag or distribute reactions to worker threads.
 *
 * Advance tag if there are no reactions in the array of reaction vectors. If
 * there are such reactions, distribute them to worker threads.
 *
 * This function assumes the caller does not hold the mutex lock.
 */
static void _lf_scheduler_try_advance_tag_and_distribute(lf_scheduler_t* scheduler) {
  // Reset the index
  environment_t* env = scheduler->env;
  scheduler->indexes[scheduler->custom_data->next_reaction_level - 1] = 0;

  // Loop until it's time to stop or work has been distributed
  while (true) {
    if (scheduler->custom_data->next_reaction_level == (scheduler->max_reaction_level + 1)) {
      scheduler->custom_data->next_reaction_level = 0;
      LF_MUTEX_LOCK(&env->mutex);
      // Nothing more happening at this tag.
      LF_PRINT_DEBUG("Scheduler: Advancing tag.");
      // This worker thread will take charge of advancing tag.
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

/**
 * @brief Wait until the scheduler assigns work.
 *
 * If the calling worker thread is the last to become idle, it will call on the
 * scheduler to distribute work. Otherwise, it will wait on
 * 'scheduler->custom_data->semaphore'.
 *
 * @param worker_number The worker number of the worker thread asking for work
 * to be assigned to it.
 */
static void _lf_sched_wait_for_work(lf_scheduler_t* scheduler, size_t worker_number) {
  // Increment the number of idle workers by 1 and check if this is the last
  // worker thread to become idle. The number of workers is read in the same
  // atomic operation, so this decision is consistent with any concurrent change
  // to the number of workers by lf_sched_add_worker() or lf_sched_remove_worker().
  int64_t counts = lf_atomic_add_fetch64(&scheduler->custom_data->worker_counts, 1);
  if (LF_WORKER_COUNTS_IDLE(counts) == LF_WORKER_COUNTS_WORKERS(counts)) {
    // Last thread to go idle
    LF_PRINT_DEBUG("Scheduler: Worker %zu is the last idle thread.", worker_number);
    // Call on the scheduler to distribute work or advance tag.
    _lf_scheduler_try_advance_tag_and_distribute(scheduler);
  } else {
    // Not the last thread to become idle. Wait for work to be released.
    LF_PRINT_DEBUG("Scheduler: Worker %zu is trying to acquire the scheduling semaphore.", worker_number);
    lf_semaphore_acquire(scheduler->custom_data->semaphore);
    LF_PRINT_DEBUG("Scheduler: Worker %zu acquired the scheduling semaphore.", worker_number);
  }
}

///////////////////// Scheduler Init and Destroy API /////////////////////////

/**
 * @brief Initialize the scheduler.
 *
 * This has to be called before other functions of the scheduler can be used.
 * If the scheduler is already initialized, this will be a no-op.
 *
 * @param env Environment within which we are executing.
 * @param number_of_workers Indicate how many workers this scheduler will be
 *  managing.
 * @param option Pointer to a `sched_params_t` struct containing additional
 *  scheduler parameters.
 */
```

## reactor-c core/threaded/scheduler_NP.c (lines 370-460)

```c

///////////////////// Scheduler Worker API (public) /////////////////////////
/**
 * @brief Ask the scheduler for one more reaction.
 *
 * This function blocks until it can return a ready reaction for worker thread
 * 'worker_number' or it is time for the worker thread to stop and exit (where a
 * NULL value would be returned).
 *
 * @param worker_number
 * @return reaction_t* A reaction for the worker to execute. NULL if the calling
 * worker thread should exit.
 */
reaction_t* lf_sched_get_ready_reaction(lf_scheduler_t* scheduler, int worker_number) {
  // If the enclave has no reactions, return NULL.
  if (scheduler->custom_data == NULL)
    return NULL;

  // Iterate until the stop tag is reached or reaction vectors are empty
  while (!scheduler->should_stop) {
    // Calculate the current level of reactions to execute
    size_t current_level = scheduler->custom_data->next_reaction_level - 1;
    reaction_t* reaction_to_return = NULL;
#ifdef FEDERATED
    // Need to lock the mutex because federate.c could trigger reactions at
    // the current level (if there is a causality loop)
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
      // Got a reaction
      return reaction_to_return;
    }

    LF_PRINT_DEBUG("Worker %d is out of ready reactions.", worker_number);

    // Ask the scheduler for more work and wait
    tracepoint_worker_wait_starts(scheduler->env, worker_number);
    _lf_sched_wait_for_work(scheduler, worker_number);
    tracepoint_worker_wait_ends(scheduler->env, worker_number);
  }

  // It's time for the worker thread to stop and exit.
  return NULL;
}

/**
 * @brief Inform the scheduler that worker thread 'worker_number' is done
 * executing the 'done_reaction'.
 *
 * @param worker_number The worker number for the worker thread that has
 * finished executing 'done_reaction'.
 * @param done_reaction The reaction that is done.
 */
void lf_sched_done_with_reaction(size_t worker_number, reaction_t* done_reaction) {
  (void)worker_number;
  if (!lf_atomic_bool_compare_and_swap((int*)&done_reaction->status, queued, inactive)) {
    lf_print_error_and_exit("Unexpected reaction status: %d. Expected %d.", done_reaction->status, queued);
  }
}

/**
 * @brief Inform the scheduler that worker thread 'worker_number' would like to
 * trigger 'reaction' at the current tag.
 *
 * If a worker number is not available (e.g., this function is not called by a
 * worker thread), -1 should be passed as the 'worker_number'.
 *
 * This scheduler ignores the worker number.
 *
 * The scheduler will ensure that the same reaction is not triggered twice in
 * the same tag.
 *
 * @param reaction The reaction to trigger at the current tag.
 * @param worker_number The ID of the worker that is making this call. 0 should
 *  be used if there is only one worker (e.g., when the program is using the
 *  single-threaded C runtime). -1 is used for an anonymous call in a context where a
 *  worker number does not make sense (e.g., the caller is not a worker thread).
 *
 */
```

## reactor-cpp lib/scheduler.cc (lines 25-145)

```cpp

namespace reactor {

// NOLINTNEXTLINE(cppcoreguidelines-avoid-non-const-global-variables)
thread_local const Worker* Worker::current_worker = nullptr;

void Worker::work() const {
  // initialize the current worker thread local variable
  current_worker = this;

  log_.debug() << "Starting";

  if (identity_ == 0) {
    log_.debug() << "do the initial scheduling";
    scheduler_->schedule();
  }

  while (true) {
    // wait for a ready reaction
    auto* reaction = scheduler_->ready_queue_.pop();

    // receiving a nullptr indicates that the worker should terminate
    if (reaction == nullptr) {
      break;
    }

    // execute the reaction
    execute_reaction(reaction);

    // was this the very last reaction?
    if (scheduler_->reactions_to_process_.fetch_sub(1, std::memory_order_acq_rel) == 1) {
      // Yes, then schedule. The atomic decrement above ensures that only one
      // thread enters this block.
      scheduler_->schedule();
    }
    // continue otherwise
  }

  log_.debug() << "terminates";
}

void Worker::execute_reaction(Reaction* reaction) const {
  log_.debug() << "execute reaction " << reaction->fqn();

  tracepoint(reactor_cpp, reaction_execution_starts, identity_, reaction->fqn(), scheduler_->logical_time());
  reaction->trigger();
  tracepoint(reactor_cpp, reaction_execution_finishes, identity_, reaction->fqn(), scheduler_->logical_time());

  Statistics::increment_processed_reactions();
}

void Scheduler::schedule() noexcept {
  bool found_ready_reactions = schedule_ready_reactions();

  while (!found_ready_reactions) {
    if (!continue_execution_ && !found_ready_reactions) {
      // Cleanup and let all workers know that they should terminate.
      cleanup_after_tag();
      terminate_all_workers();
      break;
    }

    log_.debug() << "call next()";
    next();
    reaction_queue_pos_ = 0;

    found_ready_reactions = schedule_ready_reactions();
  }
}

auto ReadyQueue::pop() -> Reaction* {
  auto old_size = size_.fetch_sub(1, std::memory_order_acq_rel);

  // If there is no ready reaction available, wait until there is one.
  while (old_size <= 0) {
    log_.debug() << "Worker " << Worker::current_worker_id() << " now waits for work";
    sem_.acquire();
    log_.debug() << "Worker " << Worker::current_worker_id() << " wakes up";
    old_size = size_.fetch_sub(1, std::memory_order_acq_rel);
    // FIXME: Protect against underflow?
  }

  auto pos = old_size - 1;
  return queue_[pos];
}

void ReadyQueue::fill_up(std::vector<Reaction*>& ready_reactions) {
  // clear the internal queue and swap contents
  queue_.clear();
  queue_.swap(ready_reactions);

  // update the atomic size counter and release the semaphore to wake up
  // waiting worker threads
  auto new_size = static_cast<std::ptrdiff_t>(queue_.size());
  auto old_size = size_.exchange(new_size, std::memory_order_acq_rel);

  // calculate how many workers to wake up. -old_size indicates the number of
  // workers who started waiting since the last update.
  // We want to wake up at most all the waiting workers. If we would release
  // more, other workers that are out of work would not block when acquiring
  // the semaphore.
  // Also, we do not want to wake up more workers than there is work. new_size
  // indicates the number of ready reactions. Since there is always at least
  // one worker running running, new_size - running_workers indicates the
  // number of additional workers needed to process all reactions.
  waiting_workers_ += -old_size;
  std::ptrdiff_t running_workers{num_workers_ - waiting_workers_};
  auto workers_to_wakeup = std::min(waiting_workers_, new_size - running_workers);

  // wakeup other workers_
  if (workers_to_wakeup > 0) {
    waiting_workers_ -= workers_to_wakeup;
    log_.debug() << "Wakeup " << workers_to_wakeup << " workers";
    sem_.release(static_cast<int>(workers_to_wakeup));
  }
}

void EventQueue::fill_action_list_pool() {
  for (std::size_t i{0}; i < action_list_pool_increment_; i++) {
    action_list_pool_.emplace_back(std::make_unique<ActionList>());
  }
```

## reactor-cpp lib/scheduler.cc (lines 215-240, 425-445)

```cpp
    if (!reactions.empty()) {
      log_.debug() << "Process reactions of priority " << reaction_queue_pos_;

      // Make sure that any reaction is only executed once even if it
      // was triggered multiple times.
      std::sort(reactions.begin(), reactions.end());
      reactions.erase(std::unique(reactions.begin(), reactions.end()), reactions.end());

      if constexpr (log::debug_enabled || tracing_enabled) {
        for (auto* reaction : reactions) {
          log_.debug() << "Reaction " << reaction->fqn() << " is ready for execution";
          tracepoint(reactor_cpp, trigger_reaction, reaction->container()->fqn(), reaction->name(), logical_time_);
        }
      }

      reactions_to_process_.store(static_cast<std::ptrdiff_t>(reactions.size()), std::memory_order_release);
      ready_queue_.fill_up(reactions);

      // break out of the loop and return
      return true;
    }
  }

  log_.debug() << "Reached end of reaction queue";
  return false;
}
...
    log_.debug() << "Action " << action->fqn();
    Statistics::increment_triggered_actions();
    action->setup();
    for (auto* reaction : action->triggers()) {
      // There is no need to acquire the mutex. At this point the scheduler
      // should be the only thread accessing the reaction queue as none of the
      // workers_ are running
      log_.debug() << "insert reaction " << reaction->fqn() << " with index " << reaction->index();
      reaction_queue_[reaction->index()].push_back(reaction);
    }
  }
}

Scheduler::Scheduler(Environment* env)
    : using_workers_(env->num_workers() > 1)
    , environment_(env)
    , log_("Scheduler " + env->name())
    , ready_queue_(log_, env->num_workers()) {}

Scheduler::~Scheduler() = default;

```
