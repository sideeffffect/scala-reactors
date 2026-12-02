# reactor-uc (micro-LF) runtime: source excerpts

> Source: https://github.com/lf-lang/reactor-uc (commit a1896292a1206467d870e6164947c12a16a7c786)
> Collected: 2026-12-02
> Published: Unknown (repository HEAD as of 2026-11-30)

Verbatim excerpts. Comments and blank lines are removed with `gcc -fpreprocessed -E` (except the README excerpt); code is otherwise unchanged. License: BSD-3-Clause.

## README.md (first part, verbatim)

# micro-LF

![banner](./doc/assets/header.svg)

**Documentation:** <https://micro-lf.org/>

---

`reactor-uc` is the embedded runtime for [micro-LF](https://micro-lf.org/), bringing the reactor model of computation to microcontrollers and resource-constrained systems. It is built on [Lingua Franca](https://lf-lang.org), a coordination language for deterministic concurrent systems.

Programs written in Lingua Franca compile to C and run on `reactor-uc`, giving you deterministic scheduling, pre-allocated memory (no heap allocation at runtime), and the ability to distribute work across multiple nodes through federated execution.


For more background on reactor-oriented programming see the [Lingua Franca Handbook](https://www.lf-lang.org/docs/). For `reactor-uc`-specific docs see [micro-lf.org](https://micro-lf.org/).

---

## Getting started

### Requirements

## include/reactor-uc/queues.h

```c
#ifndef REACTOR_UC_QUEUES_H
#define REACTOR_UC_QUEUES_H 
#include <stdint.h>
#include "reactor-uc/error.h"
#include "reactor-uc/event.h"
#include "reactor-uc/reaction.h"
#include "reactor-uc/tag.h"
#include "reactor-uc/trigger.h"
#include "reactor-uc/platform.h"
typedef struct EventQueue EventQueue;
typedef struct ReactionQueue ReactionQueue;
#if defined(UINTPTR_MAX) && UINTPTR_MAX <= 0xFFFFFFFFu
typedef uint32_t lf_level_word_t;
#else
typedef uint64_t lf_level_word_t;
#endif
#define LF_LEVEL_WORD_BITS ((int)(sizeof(lf_level_word_t) * 8))
#define LF_LEVEL_WORDS(capacity) (((capacity) + LF_LEVEL_WORD_BITS - 1) / LF_LEVEL_WORD_BITS)
static inline int lf_level_word_ctz(lf_level_word_t word) {
  if (sizeof(lf_level_word_t) == sizeof(unsigned int)) {
    return __builtin_ctz((unsigned int)word);
  }
  return __builtin_ctzll((unsigned long long)word);
}
struct EventQueue {
  tag_t (*next_tag)(EventQueue* self);
  lf_ret_t (*insert)(EventQueue* self, AbstractEvent* event);
  lf_ret_t (*pop)(EventQueue* self, AbstractEvent* event);
  bool (*empty)(EventQueue* self);
  void (*build_heap)(EventQueue* self);
  void (*heapify)(EventQueue* self, size_t idx);
  void (*shift_all_tags)(EventQueue* self, interval_t step);
  ArbitraryEvent* (*find_equal_same_tag)(EventQueue* self, AbstractEvent* event);
  lf_ret_t (*remove)(EventQueue* self, AbstractEvent* event);
  lf_ret_t (*remove_matching)(EventQueue* self, AbstractEvent* key, void** out_payload);
  lf_ret_t (*replace_payload)(EventQueue* self, AbstractEvent* key, const void* new_value, size_t payload_size);
  size_t size;
  size_t capacity;
  ArbitraryEvent* array;
  MUTEX_T mutex;
};
void EventQueue_ctor(EventQueue* self, ArbitraryEvent* array, size_t capacity);
struct ReactionQueue {
  lf_ret_t (*insert)(ReactionQueue* self, Reaction* reaction);
  Reaction* (*pop)(ReactionQueue* self);
  bool (*empty)(ReactionQueue* self);
  void (*reset)(ReactionQueue* self);
  Reaction** level_tail;
  Reaction* curr_last;
  int curr_level;
  size_t remaining;
  int min_active_level;
  int max_active_level;
  lf_level_word_t* level_occupied;
  size_t capacity;
};
void ReactionQueue_ctor(ReactionQueue* self, Reaction** level_tail, lf_level_word_t* level_occupied, size_t capacity);
#endif
```

## include/reactor-uc/reaction.h

```c
#ifndef REACTOR_UC_REACTION_H
#define REACTOR_UC_REACTION_H 
#include "reactor-uc/tag.h"
#include <stdbool.h>
typedef struct Reaction Reaction;
typedef struct Reactor Reactor;
typedef struct Trigger Trigger;
struct Reaction {
  Reactor* parent;
  void (*body)(Reaction* self);
  void (*deadline_violation_handler)(Reaction* self);
  void (*stp_violation_handler)(Reaction* self);
  bool is_stp_violated;
  interval_t deadline;
  int level;
  Reaction* _next_in_level;
  size_t index;
  Trigger** effects;
  size_t effects_size;
  size_t effects_registered;
  size_t (*calculate_level)(Reaction* self);
  size_t (*get_level)(Reaction* self);
};
void Reaction_ctor(Reaction* self, Reactor* parent, void (*body)(Reaction* self), Trigger** effects,
                   size_t effects_size, size_t index, void (*deadline_violation_handler)(Reaction*),
                   interval_t deadline, void (*stp_violation_handler)(Reaction*));
#endif
```

## include/reactor-uc/event.h

```c
#ifndef REACTOR_UC_EVENT_H
#define REACTOR_UC_EVENT_H 
#include "reactor-uc/error.h"
#include "reactor-uc/tag.h"
#include "reactor-uc/platform.h"
#include <stdbool.h>
#define EVENT_INIT(Tag,Trigger,Payload) \
  {.super.type = EVENT, .super.tag = Tag, .intended_tag = Tag, .trigger = Trigger, .super.payload = Payload}
#define SYSTEM_EVENT_INIT(Tag,Handler,Payload) \
  {.super.type = SYSTEM_EVENT, .super.tag = Tag, .super.payload = Payload, .handler = Handler}
typedef struct Trigger Trigger;
typedef struct SystemEventHandler SystemEventHandler;
typedef struct EventPayloadPool EventPayloadPool;
typedef enum { EVENT, SYSTEM_EVENT } EventType;
typedef struct {
  EventType type;
  tag_t tag;
  void* payload;
} AbstractEvent;
typedef struct {
  AbstractEvent super;
  tag_t intended_tag;
  Trigger* trigger;
} Event;
typedef struct {
  AbstractEvent super;
  SystemEventHandler* handler;
} SystemEvent;
typedef struct {
  union {
    Event event;
    SystemEvent system_event;
  };
} ArbitraryEvent;
struct EventPayloadPool {
  char* buffer;
  bool* used;
  size_t payload_size;
  size_t capacity;
  size_t reserved;
  MUTEX_T mutex;
  lf_ret_t (*allocate)(EventPayloadPool* self, void** payload);
  lf_ret_t (*allocate_reserved)(EventPayloadPool* self, void** payload);
  lf_ret_t (*free)(EventPayloadPool* self, void* payload);
};
struct SystemEventHandler {
  void (*handle)(SystemEventHandler* self, SystemEvent* event);
  EventPayloadPool payload_pool;
};
void EventPayloadPool_ctor(EventPayloadPool* self, char* buffer, bool* used, size_t element_size, size_t capacity,
                           size_t reserved);
static inline tag_t get_tag(ArbitraryEvent* arbitrary_event) { return arbitrary_event->event.super.tag; }
static inline bool events_same_tag(ArbitraryEvent* evt1, ArbitraryEvent* evt2) {
  return lf_tag_compare(get_tag(evt1), get_tag(evt2)) == 0;
}
static inline bool events_same_trigger(ArbitraryEvent* evt1, ArbitraryEvent* evt2) {
  if (evt1->event.super.type != EVENT || evt2->event.super.type != EVENT) {
    return false;
  }
  Event* event1 = &evt1->event;
  Event* event2 = &evt2->event;
  return event1->trigger == event2->trigger;
}
static inline bool events_same_handler(ArbitraryEvent* evt1, ArbitraryEvent* evt2) {
  if (evt1->event.super.type != SYSTEM_EVENT || evt2->event.super.type != SYSTEM_EVENT) {
    return false;
  }
  SystemEvent* event1 = &evt1->system_event;
  SystemEvent* event2 = &evt2->system_event;
  return event1->handler == event2->handler;
}
static inline bool events_same_tag_and_trigger(ArbitraryEvent* evt1, ArbitraryEvent* evt2) {
  return (events_same_tag(evt1, evt2) && events_same_trigger(evt1, evt2)) != 0;
}
static inline bool events_same_tag_and_handler(ArbitraryEvent* evt1, ArbitraryEvent* evt2) {
  return (events_same_tag(evt1, evt2) && events_same_handler(evt1, evt2)) != 0;
}
#endif
```

## src/reaction.c

```c
#include "reactor-uc/reaction.h"
#include "reactor-uc/logging.h"
#include "reactor-uc/port.h"
#include "reactor-uc/trigger.h"
size_t Reaction_get_level(Reaction* self) {
  if (self->level < 0) {
    self->level = (int)self->calculate_level(self);
  }
  return self->level;
}
int calculate_port_level(Port* port) {
  int current = -1;
  if (port->conn_in) {
    Port* final_upstream_port = port->conn_in->get_final_upstream(port->conn_in);
    if (final_upstream_port) {
      for (size_t k = 0; k < final_upstream_port->sources.size; k++) {
        Reaction* upstream = final_upstream_port->sources.reactions[k];
        int upstream_level = upstream->get_level(upstream);
        if (upstream_level > current) {
          current = upstream_level;
        }
      }
    }
  }
  for (size_t i = 0; i < port->sources.size; i++) {
    Reaction* source = port->sources.reactions[i];
    validate(source);
    int source_level = source->get_level(source);
    if (source_level > current) {
      current = source_level;
    }
  }
  LF_DEBUG(ENV, "Input port %p has level %d", port, current);
  return current;
}
size_t Reaction_calculate_trigger_level(Reaction* self, Trigger* trigger) {
  int max_level = 0;
  if (trigger->type == TRIG_INPUT || trigger->type == TRIG_OUTPUT) {
    Port* port = (Port*)trigger;
    for (size_t j = 0; j < port->effects.size; j++) {
      if (port->effects.reactions[j] == self) {
        int level_from_port = calculate_port_level(port) + 1;
        if (level_from_port > max_level) {
          max_level = level_from_port;
        }
      }
    }
    for (size_t j = 0; j < port->observers.size; j++) {
      if (port->observers.reactions[j] == self) {
        int level_from_port = calculate_port_level(port) + 1;
        if (level_from_port > max_level) {
          max_level = level_from_port;
        }
      }
    }
  }
  return max_level;
}
size_t Reaction_calculate_level(Reaction* self) {
  size_t max_level = 0;
  if (self->index >= 1) {
    Reaction* reaction_prev_index = self->parent->reactions[self->index - 1];
    size_t prev_level = reaction_prev_index->get_level(reaction_prev_index) + 1;
    if (prev_level > max_level) {
      max_level = prev_level;
    }
  }
  for (size_t i = 0; i < self->parent->triggers_size; i++) {
    Trigger* trigger = self->parent->triggers[i];
    size_t trigger_from_level = Reaction_calculate_trigger_level(self, trigger);
    if (trigger_from_level > max_level) {
      max_level = trigger_from_level;
    }
  }
  for (size_t i = 0; i < self->parent->children_size; i++) {
    Reactor* child = self->parent->children[i];
    for (size_t j = 0; j < child->triggers_size; j++) {
      Trigger* trigger = child->triggers[j];
      size_t trigger_from_level = Reaction_calculate_trigger_level(self, trigger);
      if (trigger_from_level > max_level) {
        max_level = trigger_from_level;
      }
    }
  }
  return max_level;
}
void Reaction_ctor(Reaction* self, Reactor* parent, void (*body)(Reaction* self), Trigger** effects,
                   size_t effects_size, size_t index, void (*deadline_violation_handler)(Reaction*),
                   interval_t deadline, void (*stp_violation_handler)(Reaction*)) {
  self->body = body;
  self->parent = parent;
  self->effects = effects;
  self->effects_size = effects_size;
  self->effects_registered = 0;
  self->calculate_level = Reaction_calculate_level;
  self->get_level = Reaction_get_level;
  self->index = index;
  self->level = -1;
  self->_next_in_level = NULL;
  self->deadline_violation_handler = deadline_violation_handler;
  self->deadline = deadline;
  self->stp_violation_handler = stp_violation_handler;
  self->is_stp_violated = false;
}
```

## src/queues.c

```c
#include "reactor-uc/queues.h"
#include "assert.h"
#include "reactor-uc/logging.h"
#include <string.h>
static inline size_t lchild_idx(size_t parent_idx) { return (parent_idx * 2) + 1; }
static inline size_t rchild_idx(size_t parent_idx) { return lchild_idx(parent_idx) + 1; }
static inline size_t parent_idx(size_t child_idx) { return (child_idx - 1) / 2; }
static void swap(ArbitraryEvent* ev1, ArbitraryEvent* ev2) {
  ArbitraryEvent temp = *ev2;
  *ev2 = *ev1;
  *ev1 = temp;
}
static tag_t EventQueue_next_tag(EventQueue* self) {
  MUTEX_LOCK(self->mutex);
  tag_t ret = FOREVER_TAG;
  if (self->size > 0) {
    ret = get_tag(&self->array[0]);
  }
  MUTEX_UNLOCK(self->mutex);
  return ret;
}
static lf_ret_t EventQueue_insert(EventQueue* self, AbstractEvent* event) {
  LF_DEBUG(QUEUE, "Inserting event with tag " PRINTF_TAG " into EventQueue", event->tag);
  MUTEX_LOCK(self->mutex);
  if (self->size >= self->capacity) {
    LF_ERR(QUEUE, "EventQueue is full has size %zu", self->size);
    MUTEX_UNLOCK(self->mutex);
    return LF_EVENT_QUEUE_FULL;
  }
  size_t event_size;
  switch (event->type) {
  case EVENT:
    event_size = sizeof(Event);
    break;
  case SYSTEM_EVENT:
    event_size = sizeof(SystemEvent);
    break;
  default:
    LF_ERR(QUEUE, "Unknown event type %d", event->type);
    MUTEX_UNLOCK(self->mutex);
    return LF_ERR;
  }
  memcpy(&self->array[self->size], event, event_size);
  size_t idx = self->size++;
  tag_t event_tag = get_tag(&self->array[idx]);
  while (idx > 0) {
    size_t p_idx = parent_idx(idx);
    if (lf_tag_compare(event_tag, get_tag(&self->array[p_idx])) >= 0) {
      break;
    }
    swap(&self->array[idx], &self->array[p_idx]);
    idx = p_idx;
  };
  MUTEX_UNLOCK(self->mutex);
  return LF_OK;
}
static void heapify(EventQueue* self, size_t idx) {
  LF_DEBUG(QUEUE, "Heapifying EventQueue, starting at index %zu", idx);
  while (idx < self->size) {
    LF_DEBUG(QUEUE, "Heapifying EventQueue at index %zu", idx);
    size_t left = lchild_idx(idx);
    size_t right = rchild_idx(idx);
    size_t smallest = idx;
    if (left < self->size && (lf_tag_compare(get_tag(&self->array[left]), get_tag(&self->array[smallest])) < 0)) {
      smallest = left;
    }
    if (right < self->size && (lf_tag_compare(get_tag(&self->array[right]), get_tag(&self->array[smallest])) < 0)) {
      smallest = right;
    }
    if (smallest == idx) {
      break;
    }
    swap(&self->array[idx], &self->array[smallest]);
    idx = smallest;
  }
}
static void build_heap(EventQueue* self) {
  for (size_t i = self->size / 2; i-- > 0;) {
    heapify(self, i);
  }
}
static void EventQueue_heapify(EventQueue* self, size_t idx) {
  MUTEX_LOCK(self->mutex);
  heapify(self, idx);
  MUTEX_UNLOCK(self->mutex);
}
static void EventQueue_build_heap(EventQueue* self) {
  MUTEX_LOCK(self->mutex);
  build_heap(self);
  MUTEX_UNLOCK(self->mutex);
}
static void EventQueue_shift_all_tags(EventQueue* self, interval_t step) {
  MUTEX_LOCK(self->mutex);
  for (size_t i = 0; i < self->size; i++) {
    AbstractEvent* event = &self->array[i].event.super;
    instant_t new_tag = lf_time_add(event->tag.time, step);
    if (new_tag < 0) {
      new_tag = 0;
    }
    event->tag.time = new_tag;
  }
  build_heap(self);
  MUTEX_UNLOCK(self->mutex);
}
static int find_matching_event_idx(EventQueue* self, AbstractEvent* event,
                                   bool (*match_fn)(ArbitraryEvent*, ArbitraryEvent*)) {
  for (size_t i = 0; i < self->size; i++) {
    ArbitraryEvent* current_event = &self->array[i];
    if (match_fn(current_event, (ArbitraryEvent*)event)) {
      return i;
    }
  }
  return -1;
}
static int find_equal_same_tag_idx(EventQueue* self, AbstractEvent* event) {
  if (event->type == EVENT) {
    return find_matching_event_idx(self, event, events_same_tag_and_trigger);
  }
  validate(event->type == SYSTEM_EVENT);
  return find_matching_event_idx(self, event, events_same_tag_and_handler);
}
static ArbitraryEvent* EventQueue_find_equal_same_tag(EventQueue* self, AbstractEvent* event) {
  MUTEX_LOCK(self->mutex);
  int event_idx = find_equal_same_tag_idx(self, event);
  ArbitraryEvent* found = NULL;
  if (event_idx >= 0) {
    found = &self->array[event_idx];
  }
  MUTEX_UNLOCK(self->mutex);
  return found;
}
static void sift_up(EventQueue* self, size_t idx) {
  while (idx > 0) {
    size_t p_idx = parent_idx(idx);
    if (lf_tag_compare(get_tag(&self->array[idx]), get_tag(&self->array[p_idx])) >= 0) {
      break;
    }
    swap(&self->array[idx], &self->array[p_idx]);
    idx = p_idx;
  }
}
static lf_ret_t EventQueue_remove_matching(EventQueue* self, AbstractEvent* key, void** out_payload) {
  MUTEX_LOCK(self->mutex);
  int event_idx = find_equal_same_tag_idx(self, key);
  if (event_idx < 0) {
    MUTEX_UNLOCK(self->mutex);
    return LF_EVENT_NOT_FOUND;
  }
  if (out_payload != NULL) {
    *out_payload = self->array[event_idx].event.super.payload;
  }
  swap(&self->array[event_idx], &self->array[self->size - 1]);
  self->size--;
  if (event_idx < (int)self->size) {
    heapify(self, event_idx);
    sift_up(self, event_idx);
  }
  MUTEX_UNLOCK(self->mutex);
  return LF_OK;
}
static lf_ret_t EventQueue_remove(EventQueue* self, AbstractEvent* event) {
  return EventQueue_remove_matching(self, event, NULL);
}
static lf_ret_t EventQueue_replace_payload(EventQueue* self, AbstractEvent* key, const void* new_value,
                                           size_t payload_size) {
  if (new_value == NULL) {
    return LF_INVALID_VALUE;
  }
  MUTEX_LOCK(self->mutex);
  int event_idx = find_equal_same_tag_idx(self, key);
  if (event_idx < 0) {
    MUTEX_UNLOCK(self->mutex);
    return LF_EVENT_NOT_FOUND;
  }
  void* payload = self->array[event_idx].event.super.payload;
  if (payload == NULL) {
    MUTEX_UNLOCK(self->mutex);
    return LF_INVALID_VALUE;
  }
  memcpy(payload, new_value, payload_size);
  MUTEX_UNLOCK(self->mutex);
  return LF_OK;
}
static lf_ret_t EventQueue_pop(EventQueue* self, AbstractEvent* event) {
  LF_DEBUG(QUEUE, "Popping event from EventQueue");
  MUTEX_LOCK(self->mutex);
  if (self->size == 0) {
    LF_ERR(QUEUE, "EventQueue is empty");
    MUTEX_UNLOCK(self->mutex);
    return LF_EVENT_QUEUE_EMPTY;
  }
  ArbitraryEvent ret = self->array[0];
  swap(&self->array[0], &self->array[self->size - 1]);
  self->size--;
  heapify(self, 0);
  size_t event_size;
  switch (ret.event.super.type) {
  case EVENT:
    event_size = sizeof(Event);
    break;
  case SYSTEM_EVENT:
    event_size = sizeof(SystemEvent);
    break;
  default:
    LF_ERR(QUEUE, "Unknown event type %d", ret.event.super.type);
    MUTEX_UNLOCK(self->mutex);
    return LF_ERR;
  }
  memcpy(event, &ret, event_size);
  MUTEX_UNLOCK(self->mutex);
  return LF_OK;
}
static bool EventQueue_empty(EventQueue* self) {
  MUTEX_LOCK(self->mutex);
  bool ret = self->size == 0;
  MUTEX_UNLOCK(self->mutex);
  return ret;
}
void EventQueue_ctor(EventQueue* self, ArbitraryEvent* array, size_t capacity) {
  self->insert = EventQueue_insert;
  self->pop = EventQueue_pop;
  self->empty = EventQueue_empty;
  self->build_heap = EventQueue_build_heap;
  self->heapify = EventQueue_heapify;
  self->shift_all_tags = EventQueue_shift_all_tags;
  self->find_equal_same_tag = EventQueue_find_equal_same_tag;
  self->remove = EventQueue_remove;
  self->remove_matching = EventQueue_remove_matching;
  self->replace_payload = EventQueue_replace_payload;
  self->next_tag = EventQueue_next_tag;
  self->size = 0;
  self->capacity = capacity;
  self->array = array;
  Mutex_ctor(&self->mutex.super);
}
static lf_ret_t ReactionQueue_insert(ReactionQueue* self, Reaction* reaction) {
  validate(reaction);
  validate(reaction->level < (int)self->capacity);
  validate(reaction->level >= 0);
  validate(self->curr_level <= reaction->level);
  const Reaction* const level_tail = self->level_tail[reaction->level];
  if (level_tail != NULL) {
    const Reaction* node = level_tail;
    do {
      node = node->_next_in_level;
      if (node == reaction) {
        return LF_OK;
      }
    } while (node != level_tail);
  }
  Reaction* tail = self->level_tail[reaction->level];
  if (tail == NULL) {
    reaction->_next_in_level = reaction;
  } else {
    reaction->_next_in_level = tail->_next_in_level;
    tail->_next_in_level = reaction;
  }
  self->level_tail[reaction->level] = reaction;
  if (reaction->level > self->max_active_level) {
    self->max_active_level = reaction->level;
  }
  if (self->min_active_level < 0 || reaction->level < self->min_active_level) {
    self->min_active_level = reaction->level;
  }
  self->level_occupied[reaction->level / LF_LEVEL_WORD_BITS] |= ((lf_level_word_t)1)
                                                                << (reaction->level % LF_LEVEL_WORD_BITS);
  self->remaining++;
  return LF_OK;
}
static Reaction* ReactionQueue_level_next(const ReactionQueue* self) {
  if (self->curr_level < 0) {
    return NULL;
  }
  Reaction* const tail = self->level_tail[self->curr_level];
  if (tail == NULL) {
    return NULL;
  }
  if (self->curr_last == NULL) {
    return tail->_next_in_level;
  }
  return self->curr_last == tail ? NULL : self->curr_last->_next_in_level;
}
static int ReactionQueue_next_occupied(const ReactionQueue* self, int from) {
  if (from < 0) {
    from = 0;
  }
  if (self->max_active_level < 0 || from > self->max_active_level) {
    return -1;
  }
  int word_idx = from / LF_LEVEL_WORD_BITS;
  const int last_word = self->max_active_level / LF_LEVEL_WORD_BITS;
  lf_level_word_t word = self->level_occupied[word_idx] & (~(lf_level_word_t)0 << (from % LF_LEVEL_WORD_BITS));
  while (word == 0) {
    if (++word_idx > last_word) {
      return -1;
    }
    word = self->level_occupied[word_idx];
  }
  const int level = word_idx * LF_LEVEL_WORD_BITS + lf_level_word_ctz(word);
  return level > self->max_active_level ? -1 : level;
}
static Reaction* ReactionQueue_pop(ReactionQueue* self) {
  if (self->remaining == 0) {
    return NULL;
  }
  while (1) {
    Reaction* next_at_level = ReactionQueue_level_next(self);
    if (next_at_level != NULL) {
      self->curr_last = next_at_level;
      self->remaining--;
      return next_at_level;
    }
    const int next = ReactionQueue_next_occupied(self, self->curr_level + 1);
    if (next < 0) {
      self->curr_level = self->max_active_level + 1;
      return NULL;
    }
    self->curr_level = next;
    self->curr_last = NULL;
  }
}
static bool ReactionQueue_empty(ReactionQueue* self) { return self->remaining == 0; }
static void ReactionQueue_reset(ReactionQueue* self) {
  self->curr_level = -1;
  self->curr_last = NULL;
  self->remaining = 0;
  if (self->min_active_level >= 0) {
    int word = self->min_active_level / LF_LEVEL_WORD_BITS;
    while (word <= self->max_active_level / LF_LEVEL_WORD_BITS) {
      lf_level_word_t bits = self->level_occupied[word];
      while (bits != 0) {
        self->level_tail[word * LF_LEVEL_WORD_BITS + lf_level_word_ctz(bits)] = NULL;
        bits &= bits - 1;
      }
      self->level_occupied[word] = 0;
      word++;
    }
  }
  self->max_active_level = -1;
  self->min_active_level = -1;
}
void ReactionQueue_ctor(ReactionQueue* self, Reaction** level_tail, lf_level_word_t* level_occupied, size_t capacity) {
  self->insert = ReactionQueue_insert;
  self->pop = ReactionQueue_pop;
  self->empty = ReactionQueue_empty;
  self->reset = ReactionQueue_reset;
  self->curr_last = NULL;
  self->curr_level = -1;
  self->remaining = 0;
  self->max_active_level = -1;
  self->min_active_level = -1;
  self->level_occupied = level_occupied;
  for (size_t i = 0; i < LF_LEVEL_WORDS(capacity); i++) {
    self->level_occupied[i] = 0;
  }
  self->capacity = capacity;
  self->level_tail = level_tail;
  for (size_t i = 0; i < capacity; i++) {
    self->level_tail[i] = NULL;
  }
}
```

## src/schedulers/dynamic/scheduler.c

```c
#include <string.h>
#include "reactor-uc/schedulers/dynamic/scheduler.h"
#include "reactor-uc/port.h"
#include "reactor-uc/scheduler.h"
#include "reactor-uc/environment.h"
#include "reactor-uc/logging.h"
#include "reactor-uc/timer.h"
#include "reactor-uc/tag.h"
static void Scheduler_prepare_builtin(Event* event) {
  Trigger* trigger = event->trigger;
  do {
    trigger->prepare(trigger, event);
    trigger = (Trigger*)((BuiltinTrigger*)trigger)->next;
  } while (trigger);
}
static void Scheduler_pop_system_events_and_handle(Scheduler* untyped_self, tag_t next_tag) {
  DynamicScheduler* self = (DynamicScheduler*)untyped_self;
  lf_ret_t ret;
  validate(self->system_event_queue);
  validate(self->system_event_queue->empty(self->system_event_queue) == false);
  tag_t head_tag = self->system_event_queue->next_tag(self->system_event_queue);
  if (lf_tag_compare(head_tag, next_tag) != 0) {
    LF_WARN(SCHED,
            "System event queue head tag (" PRINTF_TAG ") does not match expected tag (" PRINTF_TAG
            "). Releasing lock and re-evaluating.",
            head_tag, next_tag);
    return;
  }
  do {
    ArbitraryEvent _event;
    SystemEvent* system_event = &_event.system_event;
    ret = self->system_event_queue->pop(self->system_event_queue, &system_event->super);
    validate(ret == LF_OK);
    validate(system_event->super.type == SYSTEM_EVENT);
    LF_DEBUG(SCHED, "Popped system event %p with tag" PRINTF_TAG "next tag" PRINTF_TAG, system_event,
             system_event->super.tag, next_tag);
    assert(lf_tag_compare(system_event->super.tag, next_tag) == 0);
    LF_DEBUG(SCHED, "Handling system event %p for tag " PRINTF_TAG, system_event, system_event->super.tag);
    system_event->handler->handle(system_event->handler, system_event);
  } while (lf_tag_compare(next_tag, self->system_event_queue->next_tag(self->system_event_queue)) == 0);
}
static void Scheduler_pop_events_and_prepare(Scheduler* untyped_self, tag_t next_tag) {
  DynamicScheduler* self = (DynamicScheduler*)untyped_self;
  lf_ret_t ret;
  if (lf_tag_compare(next_tag, self->event_queue->next_tag(self->event_queue)) != 0) {
    return;
  }
  do {
    ArbitraryEvent _event;
    Event* event = &_event.event;
    ret = self->event_queue->pop(self->event_queue, &event->super);
    validate(ret == LF_OK);
    validate(event->super.type == EVENT);
    assert(lf_tag_compare(event->super.tag, next_tag) == 0);
    LF_DEBUG(SCHED, "Handling event %p for tag " PRINTF_TAG, event, event->super.tag);
    Trigger* trigger = event->trigger;
    if (trigger->type == TRIG_STARTUP || trigger->type == TRIG_SHUTDOWN) {
      Scheduler_prepare_builtin(event);
    } else {
      trigger->prepare(trigger, event);
    }
  } while (lf_tag_compare(next_tag, self->event_queue->next_tag(self->event_queue)) == 0);
}
void Scheduler_register_for_cleanup(Scheduler* untyped_self, Trigger* trigger) {
  DynamicScheduler* self = (DynamicScheduler*)untyped_self;
  LF_DEBUG(SCHED, "Registering trigger %p for cleanup", trigger);
  if (trigger->is_registered_for_cleanup) {
    return;
  }
  if (self->cleanup_ll_head == NULL) {
    assert(self->cleanup_ll_tail == NULL);
    self->cleanup_ll_head = trigger;
    self->cleanup_ll_tail = trigger;
  } else {
    self->cleanup_ll_tail->next = trigger;
    self->cleanup_ll_tail = trigger;
  }
  trigger->is_registered_for_cleanup = true;
}
void Scheduler_prepare_timestep(Scheduler* untyped_self, tag_t tag) {
  DynamicScheduler* self = (DynamicScheduler*)untyped_self;
  MUTEX_LOCK(self->mutex);
  self->current_tag = tag;
  MUTEX_UNLOCK(self->mutex);
  self->reaction_queue->reset(self->reaction_queue);
}
void Scheduler_clean_up_timestep(Scheduler* untyped_self) {
  DynamicScheduler* self = (DynamicScheduler*)untyped_self;
  assert(self->reaction_queue->empty(self->reaction_queue));
  LF_DEBUG(SCHED, "Cleaning up timestep for tag " PRINTF_TAG, self->current_tag);
  Trigger* cleanup_trigger = self->cleanup_ll_head;
  while (cleanup_trigger) {
    Trigger* this = cleanup_trigger;
    assert(!(this->next == NULL && this != self->cleanup_ll_tail));
    this->cleanup(this);
    this->is_registered_for_cleanup = false;
    cleanup_trigger = this->next;
    this->next = NULL;
  }
  self->cleanup_ll_head = NULL;
  self->cleanup_ll_tail = NULL;
}
static bool _Scheduler_stp_violated(DynamicScheduler* self, Reaction* reaction) {
  const Reactor* parent = reaction->parent;
  for (size_t i = 0; i < parent->triggers_size; i++) {
    Trigger* trigger = parent->triggers[i];
    if (trigger->type == TRIG_INPUT && trigger->is_present) {
      const Port* port = (Port*)trigger;
      LF_DEBUG(SCHED, "Intended Tag: " PRINTF_TAG, port->intended_tag);
      LF_DEBUG(SCHED, "Current Tag: " PRINTF_TAG, self->current_tag);
      if (lf_tag_compare(port->intended_tag, self->current_tag) == 0) {
        continue;
      }
      for (size_t j = 0; j < port->effects.size; j++) {
        if (port->effects.reactions[j] == reaction) {
          return true;
        }
      }
      for (size_t j = 0; j < port->observers.size; j++) {
        if (port->observers.reactions[j] == reaction) {
          return true;
        }
      }
    }
  }
  return false;
}
static bool _Scheduler_check_and_handle_deadline_violations(DynamicScheduler* self, Reaction* reaction) {
  if (self->env->get_lag(self->env) >= reaction->deadline) {
    LF_WARN(SCHED, "Deadline violation detected for %s->reaction_%d", reaction->parent->name, reaction->index);
    reaction->deadline_violation_handler(reaction);
    return true;
  }
  return false;
}
void Scheduler_run_timestep(Scheduler* untyped_self) {
  DynamicScheduler* self = (DynamicScheduler*)untyped_self;
  while (!self->reaction_queue->empty(self->reaction_queue)) {
    Reaction* reaction = self->reaction_queue->pop(self->reaction_queue);
    reaction->is_stp_violated = _Scheduler_stp_violated(self, reaction);
    if (reaction->is_stp_violated) {
      if (reaction->stp_violation_handler != NULL) {
        LF_WARN(SCHED, "STP violation on %s->reaction_%d, invoking handler", reaction->parent->name, reaction->index);
        reaction->stp_violation_handler(reaction);
        reaction->is_stp_violated = false;
        continue;
      }
      LF_WARN(SCHED, "STP violation on %s->reaction_%d and no handler declared. Executing with a late input",
              reaction->parent->name, reaction->index);
    }
    if (reaction->deadline_violation_handler != NULL) {
      if (_Scheduler_check_and_handle_deadline_violations(self, reaction)) {
        continue;
      }
    }
    LF_DEBUG(SCHED, "Executing %s->reaction_%d", reaction->parent->name, reaction->index);
    reaction->body(reaction);
  }
}
void Scheduler_do_shutdown(Scheduler* untyped_self, tag_t shutdown_tag) {
  DynamicScheduler* self = (DynamicScheduler*)untyped_self;
  LF_INFO(SCHED, "Scheduler terminating at tag " PRINTF_TAG, shutdown_tag);
  self->super.prepare_timestep(untyped_self, shutdown_tag);
  Scheduler_pop_events_and_prepare(untyped_self, shutdown_tag);
  Trigger* shutdown = &self->env->shutdown->super;
  Event event = EVENT_INIT(shutdown_tag, shutdown, NULL);
  if (shutdown) {
    Scheduler_prepare_builtin(&event);
    self->run_timestep(untyped_self);
    self->clean_up_timestep(untyped_self);
  }
}
void Scheduler_set_and_schedule_start_tag(Scheduler* untyped_self, instant_t start_time) {
  DynamicScheduler* self = (DynamicScheduler*)untyped_self;
  MUTEX_LOCK(self->mutex);
  tag_t stop_tag = {.time = lf_time_add(start_time, untyped_self->duration), .microstep = 0};
  untyped_self->start_time = start_time;
  self->stop_tag = stop_tag;
  self->super.running = true;
  MUTEX_UNLOCK(self->mutex);
}
void Scheduler_run(Scheduler* untyped_self) {
  DynamicScheduler* self = (DynamicScheduler*)untyped_self;
  Environment* env = self->env;
  lf_ret_t res = LF_OK;
  tag_t start_tag = {.time = untyped_self->start_time, .microstep = 0};
  tag_t next_tag = NEVER_TAG;
  tag_t next_system_tag = FOREVER_TAG;
  bool going_to_shutdown = false;
  bool next_event_is_system_event = false;
  LF_DEBUG(SCHED, "Scheduler running with keep_alive=%d", self->super.keep_alive);
  while (self->super.keep_alive || !self->event_queue->empty(self->event_queue) || untyped_self->start_time == NEVER) {
    LF_DEBUG(SCHED, "Beginning scheduler loop iteration");
    if (env->poll_network_channels) {
      LF_DEBUG(SCHED, "Polling network channels");
      do {
        res = env->poll_network_channels(env);
        LF_DEBUG(SCHED, "Poll returned %d", res);
        if (res == LF_NETWORK_CHANNEL_RETRY) {
          LF_DEBUG(SCHED, "More messages to process from network channels");
          continue;
        } else if (res == LF_NETWORK_CHANNEL_EMPTY) {
          LF_DEBUG(SCHED, "No more messages to process from network channels");
          break;
        } else if (res == LF_ERR) {
          LF_WARN(SCHED, "Polling network channels returned an error");
          break;
        } else {
          break;
        }
      } while (true);
    }
    next_tag = self->event_queue->next_tag(self->event_queue);
    if (lf_tag_compare(next_tag, start_tag) < 0) {
      LF_WARN(SCHED, "Dropping event with tag " PRINTF_TAG " because it is before start tag " PRINTF_TAG, next_tag,
              start_tag);
      ArbitraryEvent e;
      self->event_queue->pop(self->event_queue, (AbstractEvent*)&e);
      e.event.trigger->payload_pool->free(e.event.trigger->payload_pool, e.event.super.payload);
      continue;
    }
    if (self->system_event_queue) {
      next_system_tag = self->system_event_queue->next_tag(self->system_event_queue);
    }
    if (lf_tag_compare(next_tag, next_system_tag) > 0) {
      next_tag = next_system_tag;
      next_event_is_system_event = true;
      LF_DEBUG(SCHED, "Next event is a system_event at " PRINTF_TAG, next_tag);
    } else {
      next_event_is_system_event = false;
      LF_DEBUG(SCHED, "Next event is at " PRINTF_TAG, next_tag);
    }
    if (lf_tag_compare(next_tag, self->stop_tag) > 0) {
      LF_DEBUG(SCHED, "Next event is beyond stop tag: " PRINTF_TAG, self->stop_tag);
      next_tag = self->stop_tag;
      going_to_shutdown = true;
      next_event_is_system_event = false;
    }
    LF_DEBUG(SCHED, "sleeping for " PRINTF_TAG, next_tag.time);
    res = self->env->wait_until(self->env, next_tag.time);
    if (res == LF_SLEEP_INTERRUPTED) {
      LF_DEBUG(SCHED, "Sleep interrupted before completion");
      going_to_shutdown = false;
      continue;
    } else if (res != LF_OK) {
      throw("Sleep failed");
    }
    if (next_event_is_system_event) {
      LF_DEBUG(SCHED, "handling the system event!");
      Scheduler_pop_system_events_and_handle(untyped_self, next_tag);
      continue;
    }
    if (self->env->acquire_tag) {
      res = self->env->acquire_tag(self->env, next_tag);
      if (res == LF_SLEEP_INTERRUPTED) {
        LF_DEBUG(SCHED, "Sleep interrupted while waiting for federated input to resolve.");
        going_to_shutdown = false;
        continue;
      }
    }
    if (lf_tag_compare(next_tag, self->stop_tag) == 0 && going_to_shutdown) {
      break;
    }
    self->super.prepare_timestep(untyped_self, next_tag);
    Scheduler_pop_events_and_prepare(untyped_self, next_tag);
    LF_DEBUG(SCHED, "Acquired tag %" PRINTF_TAG, next_tag);
    self->run_timestep(untyped_self);
    self->clean_up_timestep(untyped_self);
  }
  tag_t shutdown_tag;
  if (lf_tag_compare(self->stop_tag, self->current_tag) == 0) {
    LF_DEBUG(SCHED, "Shutting down because we reached the stop tag.");
    shutdown_tag = self->stop_tag;
  } else if (!self->super.keep_alive && self->event_queue->empty(self->event_queue)) {
    LF_DEBUG(SCHED, "Shutting down due to starvation.");
    shutdown_tag = lf_delay_tag(self->current_tag, 0);
  } else {
    shutdown_tag = self->stop_tag;
  }
  self->super.do_shutdown(untyped_self, shutdown_tag);
}
lf_ret_t Scheduler_schedule_at(Scheduler* super, Event* event) {
  DynamicScheduler* self = (DynamicScheduler*)super;
  lf_ret_t ret;
  MUTEX_LOCK(self->mutex);
  if (lf_tag_compare(event->super.tag, self->stop_tag) > 0) {
    LF_DEBUG(SCHED, "Dropping event at tag " PRINTF_TAG " past stop tag " PRINTF_TAG, event->super.tag, self->stop_tag);
    ret = LF_AFTER_STOP_TAG;
    goto unlock_and_return;
  }
  if (lf_tag_compare(event->super.tag, self->current_tag) <= 0) {
    LF_WARN(SCHED, "Trying to schedule event into the past at tag: " PRINTF_TAG, event->super.tag);
    LF_WARN(SCHED, "Current tag: " PRINTF_TAG, self->current_tag);
    ret = LF_PAST_TAG;
    goto unlock_and_return;
  }
  if (self->super.start_time > 0) {
    tag_t start_tag = {.time = self->super.start_time, .microstep = 0};
    if (lf_tag_compare(event->super.tag, start_tag) < 0 || self->super.start_time == NEVER) {
      LF_WARN(SCHED, "Trying to schedule event at tag " PRINTF_TAG " which is before start tag", event->super.tag);
      ret = LF_INVALID_TAG;
      goto unlock_and_return;
    }
  }
  ret = self->event_queue->insert(self->event_queue, (AbstractEvent*)event);
  if (ret != LF_OK) {
    LF_WARN(SCHED, "Event queue rejected event at tag " PRINTF_TAG " (%d); dropping", event->super.tag, ret);
    goto unlock_and_return;
  }
  self->env->platform->notify(self->env->platform);
unlock_and_return:
  MUTEX_UNLOCK(self->mutex);
  return ret;
}
lf_ret_t Scheduler_schedule_system_event_at(Scheduler* super, SystemEvent* event) {
  DynamicScheduler* self = (DynamicScheduler*)super;
  lf_ret_t ret;
  MUTEX_LOCK(self->mutex);
  ret = self->system_event_queue->insert(self->system_event_queue, (AbstractEvent*)event);
  validate(ret == LF_OK);
  MUTEX_UNLOCK(self->mutex);
  self->env->platform->notify(self->env->platform);
  return LF_OK;
}
void Scheduler_set_duration(Scheduler* self, interval_t duration) { self->duration = duration; }
void Scheduler_request_shutdown(Scheduler* untyped_self, tag_t shutdown_time, bool overwrite) {
  DynamicScheduler* self = (DynamicScheduler*)untyped_self;
  Environment* env = self->env;
  MUTEX_LOCK(self->mutex);
  if (lf_tag_compare(self->stop_tag, FOREVER_TAG) == 0 || !self->shutdown_requested) {
    self->stop_tag = shutdown_time;
    LF_INFO(SCHED, "Shutdown requested, will stop at tag" PRINTF_TAG, self->stop_tag);
  } else {
    LF_ERR(SCHED, "Wanting to overwrite already set stop tag - dropping!");
  }
  if (overwrite) {
    self->shutdown_requested = false;
  } else {
    self->shutdown_requested = true;
  }
  env->platform->notify(env->platform);
  MUTEX_UNLOCK(self->mutex);
}
static void Scheduler_step_clock(Scheduler* _self, interval_t step) {
  DynamicScheduler* self = (DynamicScheduler*)_self;
  EventQueue* queue = self->system_event_queue;
  queue->shift_all_tags(queue, step);
}
lf_ret_t Scheduler_add_to_reaction_queue(Scheduler* untyped_self, Reaction* reaction) {
  DynamicScheduler* self = (DynamicScheduler*)untyped_self;
  return self->reaction_queue->insert(self->reaction_queue, reaction);
}
tag_t Scheduler_current_tag(Scheduler* untyped_self) { return ((DynamicScheduler*)untyped_self)->current_tag; }
lf_ret_t Scheduler_cancel_event(Scheduler* self, Trigger* trigger, instant_t event_time) {
  DynamicScheduler* scheduler = (DynamicScheduler*)self;
  tag_t event_tag = {.time = event_time, .microstep = 0};
  Event key = EVENT_INIT(event_tag, trigger, NULL);
  void* payload = NULL;
  lf_ret_t ret = scheduler->event_queue->remove_matching(scheduler->event_queue, (AbstractEvent*)&key, &payload);
  if (ret != LF_OK) {
    LF_DEBUG(SCHED, "Could not find event to cancel for trigger %p at time " PRINTF_TIME, trigger, event_time);
    return LF_EVENT_NOT_FOUND;
  }
  LF_DEBUG(SCHED, "Cancelled event for trigger %p at time " PRINTF_TIME, trigger, event_time);
  trigger->payload_pool->free(trigger->payload_pool, payload);
  return LF_OK;
}
lf_ret_t Scheduler_replace_event_payload(Scheduler* self, Trigger* trigger, instant_t event_time,
                                         const void* new_value) {
  DynamicScheduler* scheduler = (DynamicScheduler*)self;
  validate(new_value != NULL);
  tag_t event_tag = {.time = event_time, .microstep = 0};
  Event key = EVENT_INIT(event_tag, trigger, NULL);
  lf_ret_t ret = scheduler->event_queue->replace_payload(scheduler->event_queue, (AbstractEvent*)&key, new_value,
                                                         trigger->payload_pool->payload_size);
  if (ret == LF_EVENT_NOT_FOUND) {
    LF_DEBUG(SCHED, "Could not find event to replace payload for trigger %p at time " PRINTF_TIME, trigger, event_time);
    return LF_EVENT_NOT_FOUND;
  }
  if (ret != LF_OK) {
    return ret;
  }
  LF_DEBUG(SCHED, "Replaced payload of event for trigger %p at time " PRINTF_TIME, trigger, event_time);
  return LF_OK;
}
void DynamicScheduler_ctor(DynamicScheduler* self, Environment* env, EventQueue* event_queue,
                           EventQueue* system_event_queue, ReactionQueue* reaction_queue, interval_t duration,
                           bool keep_alive) {
  self->env = env;
  self->super.keep_alive = keep_alive;
  self->super.duration = duration;
  self->stop_tag = FOREVER_TAG;
  self->shutdown_requested = false;
  self->current_tag = NEVER_TAG;
  self->cleanup_ll_head = NULL;
  self->cleanup_ll_tail = NULL;
  self->event_queue = event_queue;
  self->reaction_queue = reaction_queue;
  self->system_event_queue = system_event_queue;
  self->super.start_time = NEVER;
  self->super.running = false;
  self->super.run = Scheduler_run;
  self->clean_up_timestep = Scheduler_clean_up_timestep;
  self->run_timestep = Scheduler_run_timestep;
  self->super.prepare_timestep = Scheduler_prepare_timestep;
  self->super.do_shutdown = Scheduler_do_shutdown;
  self->super.schedule_at = Scheduler_schedule_at;
  self->super.schedule_system_event_at = Scheduler_schedule_system_event_at;
  self->super.register_for_cleanup = Scheduler_register_for_cleanup;
  self->super.request_shutdown = Scheduler_request_shutdown;
  self->super.set_and_schedule_start_tag = Scheduler_set_and_schedule_start_tag;
  self->super.add_to_reaction_queue = Scheduler_add_to_reaction_queue;
  self->super.current_tag = Scheduler_current_tag;
  self->super.step_clock = Scheduler_step_clock;
  self->super.cancel_event = Scheduler_cancel_event;
  self->super.replace_event_payload = Scheduler_replace_event_payload;
  Mutex_ctor(&self->mutex.super);
}
```

## include/reactor-uc/schedulers/static/scheduler_instructions.h

```c
#ifndef SCHEDULER_INSTRUCTIONS_H
#define SCHEDULER_INSTRUCTIONS_H 
#include "reactor-uc/reaction.h"
#include "reactor-uc/platform.h"
typedef enum {
  ADD,
  ADDI,
  ADV,
  ADVI,
  BEQ,
  BGE,
  BLT,
  BNE,
  DU,
  EXE,
  JAL,
  JALR,
  STP,
  WLT,
  WU,
} opcode_t;
typedef volatile uint64_t reg_t;
typedef uint64_t imm_t;
typedef union {
  reg_t* reg;
  imm_t imm;
} operand_t;
typedef void (*function_virtual_instruction_t)(Platform* platform, size_t worker_number, operand_t op1, operand_t op2,
                                               operand_t op3, bool debug, size_t* program_counter,
                                               Reaction** returned_reaction, bool* exit_loop);
typedef struct inst_t {
  function_virtual_instruction_t func;
  opcode_t opcode;
  operand_t op1;
  operand_t op2;
  operand_t op3;
  bool debug;
} inst_t;
#endif
```

## src/schedulers/static/scheduler.c

```c
#include "reactor-uc/scheduler.h"
#include "reactor-uc/schedulers/static/instructions.h"
#include "reactor-uc/schedulers/static/scheduler.h"
Reaction* lf_sched_get_ready_reaction(StaticScheduler* scheduler, int worker_number) {
  LF_PRINT_DEBUG("Worker %d inside lf_sched_get_ready_reaction", worker_number);
  const inst_t* current_schedule = scheduler->static_schedule[worker_number];
  Reaction* returned_reaction = NULL;
  bool exit_loop = false;
  size_t* pc = &scheduler->pc[worker_number];
  function_virtual_instruction_t func;
  operand_t op1;
  operand_t op2;
  operand_t op3;
  bool debug;
  while (!exit_loop) {
    func = current_schedule[*pc].func;
    op1 = current_schedule[*pc].op1;
    op2 = current_schedule[*pc].op2;
    op3 = current_schedule[*pc].op3;
    debug = current_schedule[*pc].debug;
    func(scheduler->env->platform, worker_number, op1, op2, op3, debug, pc, &returned_reaction, &exit_loop);
  }
  LF_PRINT_DEBUG("Worker %d leaves lf_sched_get_ready_reaction", worker_number);
  return returned_reaction;
}
void StaticScheduler_ctor(StaticScheduler* self, Environment* env, const inst_t** static_schedule) {
  self->env = env;
  self->static_schedule = static_schedule;
  self->super->run = Scheduler_run;
  self->super->do_shutdown_locked = Scheduler_do_shutdown_locked;
  self->super->schedule_at = Scheduler_schedule_at;
  self->super->schedule_at_locked = Scheduler_schedule_at_locked;
  self->super->register_for_cleanup = Scheduler_register_for_cleanup;
  self->super->request_shutdown = Scheduler_request_shutdown;
  self->super->set_and_schedule_start_tag = Scheduler_set_and_schedule_start_tag;
}
```

## src/schedulers/static/instructions.c

```c
#define REACTOR_LOCAL_TIME 
#include <assert.h>
#include <stdbool.h>
#include <stdio.h>
#include "reactor-uc/schedulers/static/instructions.h"
#include "reactor-uc/schedulers/static/scheduler_instructions.h"
#include "reactor-uc/tag.h"
#include "reactor-uc/reaction.h"
#ifndef TRACE_ALL_INSTRUCTIONS
#define TRACE_ALL_INSTRUCTIONS false
#endif
#define SPIN_WAIT_THRESHOLD SEC(1)
const void* zero;
void execute_inst_ADD(Platform* platform, size_t worker_number, operand_t op1, operand_t op2,
                      operand_t op3, bool debug, size_t* program_counter, Reaction** returned_reaction,
                      bool* exit_loop) {
  (void)worker_number;
  (void)debug;
  (void)returned_reaction;
  (void)exit_loop;
  (void)platform;
  reg_t* dst = op1.reg;
  reg_t* src = op2.reg;
  reg_t* src2 = op3.reg;
  *dst = *src + *src2;
  *program_counter += 1;
}
void execute_inst_ADDI(Platform* platform, size_t worker_number, operand_t op1, operand_t op2, operand_t op3,
                       bool debug, size_t* program_counter, Reaction** returned_reaction, bool* exit_loop) {
  (void)worker_number;
  (void)debug;
  (void)returned_reaction;
  (void)exit_loop;
  (void)platform;
  reg_t* dst = op1.reg;
  reg_t* src = op2.reg;
  *dst = *src + op3.imm;
  *program_counter += 1;
}
void execute_inst_BEQ(Platform* platform, size_t worker_number, operand_t op1, operand_t op2, operand_t op3, bool debug,
                      size_t* program_counter, Reaction** returned_reaction, bool* exit_loop) {
  (void)worker_number;
  (void)debug;
  (void)returned_reaction;
  (void)exit_loop;
  (void)platform;
  reg_t* _op1 = op1.reg;
  reg_t* _op2 = op2.reg;
  if (_op1 != NULL && _op2 != NULL && *_op1 == *_op2)
    *program_counter = op3.imm;
  else
    *program_counter += 1;
}
void execute_inst_BGE(Platform* platform, size_t worker_number, operand_t op1, operand_t op2, operand_t op3, bool debug,
                      size_t* program_counter, Reaction** returned_reaction, bool* exit_loop) {
  (void)worker_number;
  (void)debug;
  (void)returned_reaction;
  (void)exit_loop;
  (void)platform;
  reg_t* _op1 = op1.reg;
  reg_t* _op2 = op2.reg;
  if (_op1 != NULL && _op2 != NULL && *_op1 >= *_op2)
    *program_counter = op3.imm;
  else
    *program_counter += 1;
}
void execute_inst_BLT(Platform* platform, size_t worker_number, operand_t op1, operand_t op2, operand_t op3, bool debug,
                      size_t* program_counter, Reaction** returned_reaction, bool* exit_loop) {
  (void)worker_number;
  (void)debug;
  (void)returned_reaction;
  (void)exit_loop;
  (void)platform;
  reg_t* _op1 = op1.reg;
  reg_t* _op2 = op2.reg;
  if (_op1 != NULL && _op2 != NULL && *_op1 < *_op2)
    *program_counter = op3.imm;
  else
    *program_counter += 1;
}
void execute_inst_BNE(Platform* platform, size_t worker_number, operand_t op1, operand_t op2, operand_t op3, bool debug,
                      size_t* program_counter, Reaction** returned_reaction, bool* exit_loop) {
  (void)worker_number;
  (void)debug;
  (void)returned_reaction;
  (void)exit_loop;
  (void)platform;
  reg_t* _op1 = op1.reg;
  reg_t* _op2 = op2.reg;
  if (_op1 != NULL && _op2 != NULL && *_op1 != *_op2)
    *program_counter = op3.imm;
  else
    *program_counter += 1;
}
void execute_inst_DU(Platform* platform, size_t worker_number, operand_t op1, operand_t op2, operand_t op3, bool debug,
                     size_t* program_counter, Reaction** returned_reaction, bool* exit_loop) {
  (void)worker_number;
  (void)op3;
  (void)debug;
  (void)returned_reaction;
  (void)exit_loop;
  (void)platform;
  reg_t* src = op1.reg;
  instant_t current_time = platform->get_physical_time(platform);
  instant_t wakeup_time = *src + op2.imm;
  instant_t wait_interval = wakeup_time - current_time;
  if (wait_interval > 0) {
    if (wait_interval < SPIN_WAIT_THRESHOLD) {
      while (platform->get_physical_time(platform) < wakeup_time)
        ;
    } else {
    }
  }
  *program_counter += 1;
}
void execute_inst_EXE(Platform* platform, size_t worker_number, operand_t op1, operand_t op2, operand_t op3, bool debug,
                      size_t* program_counter, Reaction** returned_reaction, bool* exit_loop) {
  (void)worker_number;
  (void)op3;
  (void)debug;
  (void)returned_reaction;
  (void)exit_loop;
  (void)platform;
  void (*function)(Reaction*);
  function = (void (*)(Reaction*))(uintptr_t)op1.reg;
  Reaction* args = (Reaction*)op2.reg;
  function(args);
  *program_counter += 1;
}
void execute_inst_WLT(Platform* platform, size_t worker_number, operand_t op1, operand_t op2, operand_t op3, bool debug,
                      size_t* program_counter, Reaction** returned_reaction, bool* exit_loop) {
  (void)worker_number;
  (void)op3;
  (void)debug;
  (void)returned_reaction;
  (void)exit_loop;
  (void)platform;
  reg_t* var = op1.reg;
  while (*var >= op2.imm)
    ;
  *program_counter += 1;
}
void execute_inst_WU(Platform* platform, size_t worker_number, operand_t op1, operand_t op2, operand_t op3, bool debug,
                     size_t* program_counter, Reaction** returned_reaction, bool* exit_loop) {
  (void)worker_number;
  (void)op3;
  (void)debug;
  (void)returned_reaction;
  (void)exit_loop;
  (void)platform;
  reg_t* var = op1.reg;
  while (*var < op2.imm)
    ;
  *program_counter += 1;
}
void execute_inst_JAL(Platform* platform, size_t worker_number, operand_t op1, operand_t op2, operand_t op3, bool debug,
                      size_t* program_counter, Reaction** returned_reaction, bool* exit_loop) {
  (void)worker_number;
  (void)debug;
  (void)returned_reaction;
  (void)exit_loop;
  (void)platform;
  reg_t* destReg = op1.reg;
  if (destReg != zero) {
    *destReg = *program_counter + 1;
  }
  *program_counter = op2.imm + op3.imm;
}
void execute_inst_JALR(Platform* platform, size_t worker_number, operand_t op1, operand_t op2, operand_t op3,
                       bool debug, size_t* program_counter, Reaction** returned_reaction, bool* exit_loop) {
  (void)worker_number;
  (void)debug;
  (void)returned_reaction;
  (void)exit_loop;
  (void)platform;
  reg_t* destReg = op1.reg;
  if (destReg != zero)
    *destReg = *program_counter + 1;
  reg_t* baseAddr = op2.reg;
  *program_counter = *baseAddr + op3.imm;
}
void execute_inst_STP(Platform* platform, size_t worker_number, operand_t op1, operand_t op2, operand_t op3, bool debug,
                      size_t* program_counter, Reaction** returned_reaction, bool* exit_loop) {
  (void)worker_number;
  (void)debug;
  (void)returned_reaction;
  (void)exit_loop;
  (void)program_counter;
  (void)op1;
  (void)op2;
  (void)op3;
  (void)platform;
  *exit_loop = true;
}
```

## examples/common/timer_source.h

```c
#include "reactor-uc/reactor-uc.h"
#include "reactor-uc/schedulers/dynamic/scheduler.h"
LF_DEFINE_REACTION_STRUCT(TimerSource, s, 0);
LF_DEFINE_REACTION_STRUCT(TimerSource, r, 0);
LF_DEFINE_TIMER_STRUCT(TimerSource, t, 1, 0);
LF_DEFINE_STARTUP_STRUCT(TimerSource, 1, 0);
typedef struct {
  Reactor super;
  LF_TIMER_INSTANCE(TimerSource, t);
  LF_REACTION_INSTANCE(TimerSource, r);
  LF_REACTION_INSTANCE(TimerSource, s);
  LF_STARTUP_INSTANCE(TimerSource);
  LF_REACTOR_BOOKKEEPING_INSTANCES(2,2,0);
} TimerSource;
LF_DEFINE_REACTION_CTOR(TimerSource, s, 0, NULL, NULL);
LF_DEFINE_REACTION_CTOR(TimerSource, r, 1, NULL, NULL);
LF_DEFINE_STARTUP_CTOR(TimerSource);
LF_DEFINE_TIMER_CTOR(TimerSource, t, 1, 0);
LF_REACTOR_CTOR_SIGNATURE(TimerSource) {
  LF_REACTOR_CTOR_PREAMBLE();
  LF_REACTOR_CTOR(TimerSource);
  LF_INITIALIZE_TIMER(TimerSource, t, MSEC(0), MSEC(500));
  LF_INITIALIZE_STARTUP(TimerSource);
  LF_INITIALIZE_REACTION(TimerSource, s, NEVER);
  LF_STARTUP_REGISTER_EFFECT(self->s);
  LF_INITIALIZE_REACTION(TimerSource, r, NEVER);
  LF_TIMER_REGISTER_EFFECT(self->t, self->r);
}
LF_ENTRY_POINT(TimerSource,32,32, SEC(1), false, false);
```

## examples/posix/hello/hello.c

```c
#include "reactor-uc/reactor-uc.h"
#include "../../common/timer_source.h"
LF_DEFINE_REACTION_BODY(TimerSource, r) {
  LF_SCOPE_SELF(TimerSource);
  LF_SCOPE_ENV();
  printf("TimerSource World @ " PRINTF_TIME "\n", env->get_elapsed_logical_time(env));
}
LF_DEFINE_REACTION_BODY(TimerSource, s) {
  LF_SCOPE_SELF(TimerSource);
  LF_SCOPE_ENV();
  LF_SCOPE_STARTUP(TimerSource);
  printf("TimerSource Startup @ " PRINTF_TIME "\n", env->get_elapsed_logical_time(env));
}
int main() {
  lf_start();
}
```
