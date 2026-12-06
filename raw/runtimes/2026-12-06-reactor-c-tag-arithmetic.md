# reactor-c: time and tag arithmetic (lf_time_add, lf_time_subtract, lf_tag_add, lf_delay_tag)

> Source: https://github.com/lf-lang/reactor-c/blob/main/core/tag.c (lines 48-166) and
> https://github.com/lf-lang/reactor-c/blob/main/tag/api/tag.h (lines 55-76); last commit to
> core/tag.c e2f3a66f561db0c0be7fd14dcac57c8feddc85c2 (2026-08-07)
> Collected: 2026-12-06
> Published: 2026-08-07

Excerpt only: the saturating arithmetic on times and tags.

## tag/api/tag.h constants

```c
/*! @brief Time earlier than all other times @ingroup Constants */
#define NEVER ((interval_t)LLONG_MIN)
/*! @brief Smallest microstep @ingroup Constants */
#define NEVER_MICROSTEP 0u
/*! @brief Time greater than all other times @ingroup Constants */
#define FOREVER ((interval_t)LLONG_MAX)
/*! @brief Largest microstep @ingroup Constants */
#define FOREVER_MICROSTEP UINT_MAX
/*! @brief Tag earlier than all other tags @ingroup Constants */
#define NEVER_TAG                                                                                                      \
  (tag_t) { .time = NEVER, .microstep = NEVER_MICROSTEP }
// Need a separate initializer expression to comply with some C compilers
/*! @brief Initializer for tag earlier than all other tags @ingroup Constants */
#define NEVER_TAG_INITIALIZER {NEVER, NEVER_MICROSTEP}
/*! @brief Tag later than all other tags @ingroup Constants */
#define FOREVER_TAG                                                                                                    \
  (tag_t) { .time = FOREVER, .microstep = FOREVER_MICROSTEP }
// Need a separate initializer expression to comply with some C compilers
/*! @brief Initializer for tag later than all other tags @ingroup Constants */
#define FOREVER_TAG_INITIALIZER {FOREVER, FOREVER_MICROSTEP}
/*! @brief Zero tag @ingroup Constants */
#define ZERO_TAG (tag_t){.time = 0LL, .microstep = 0u}
```

## core/tag.c

```c
instant_t lf_time_add(instant_t a, interval_t b) {
  if (a == NEVER || b == NEVER) {
    return NEVER;
  }
  if (a == FOREVER || b == FOREVER) {
    return FOREVER;
  }
  instant_t res = a + b;
  // Check for overflow
  if (res < a && b > 0) {
    return FOREVER;
  }
  // Check for underflow
  if (res > a && b < 0) {
    return NEVER;
  }
  return res;
}

instant_t lf_time_subtract(instant_t a, interval_t b) {
  if (a == NEVER || b == FOREVER) {
    return NEVER;
  }
  if (a == FOREVER || b == NEVER) {
    return FOREVER;
  }
  instant_t res = a - b;
  // Check for overflow
  if (res < a && b < 0) {
    return FOREVER;
  }
  // Check for underflow
  if (res > a && b > 0) {
    return NEVER;
  }
  return res;
}

tag_t lf_tag_add(tag_t a, tag_t b) {
  instant_t res = lf_time_add(a.time, b.time);
  if (res == FOREVER) {
    return FOREVER_TAG;
  }
  if (res == NEVER) {
    return NEVER_TAG;
  }

  if (b.time > 0) {
    // NOTE: The reason for handling this case is to "reset" the microstep counter at each after delay.
    a.microstep = 0; // Ignore microstep of first arg if time of second is > 0.
  }
  tag_t result = {.time = res, .microstep = a.microstep + b.microstep};

  // If microsteps overflows
  // FIXME: What should be the resulting tag in case of microstep overflow.
  //  see https://github.com/lf-lang/reactor-c/issues/430
  if (result.microstep < a.microstep) {
    return FOREVER_TAG;
  }
  return result;
}

int lf_tag_compare(tag_t tag1, tag_t tag2) {
  if (tag1.time < tag2.time) {
    return -1;
  } else if (tag1.time > tag2.time) {
    return 1;
  } else if (tag1.microstep < tag2.microstep) {
    return -1;
  } else if (tag1.microstep > tag2.microstep) {
    return 1;
  } else {
    return 0;
  }
}

tag_t lf_tag_max(tag_t tag1, tag_t tag2) {
  if (lf_tag_compare(tag1, tag2) < 0) {
    return tag2;
  } else {
    return tag1;
  }
}

tag_t lf_tag_min(tag_t tag1, tag_t tag2) {
  if (lf_tag_compare(tag1, tag2) < 0) {
    return tag1;
  } else {
    return tag2;
  }
}

tag_t lf_delay_tag(tag_t tag, interval_t interval) {
  if (tag.time == NEVER || interval < 0LL)
    return tag;
  // Note that overflow in C is undefined for signed variables.
  if (tag.time >= FOREVER - interval)
    return FOREVER_TAG; // Overflow.
  tag_t result = tag;
  if (interval == 0LL) {
    // Note that unsigned variables will wrap on overflow.
    // This is probably the only reasonable thing to do with overflowing
    // microsteps.
    result.microstep++;
  } else {
    result.time += interval;
    result.microstep = 0;
  }
  return result;
}

tag_t lf_delay_strict(tag_t tag, interval_t interval) {
  tag_t result = lf_delay_tag(tag, interval);
  if (interval != 0 && interval != NEVER && interval != FOREVER && result.time != NEVER && result.time != FOREVER) {
    result.time -= 1;
    result.microstep = UINT_MAX;
  }
  return result;
}
```
