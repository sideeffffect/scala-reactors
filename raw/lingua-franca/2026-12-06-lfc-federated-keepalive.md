# lfc forces keepalive for every federate; reactor-c has no starvation for federates (excerpts)

> Source: https://github.com/lf-lang/lingua-franca/blob/f98cfbed83cb1b994aaadc414884198110c1b34a/core/src/main/java/org/lflang/federated/generator/FedGenerator.java, https://github.com/lf-lang/lingua-franca/blob/f98cfbed83cb1b994aaadc414884198110c1b34a/core/src/main/java/org/lflang/federated/extensions/CExtension.java, https://github.com/lf-lang/reactor-c/blob/cce628a82ddcb5d249f80e8bc19400070c5726c9/core/threaded/reactor_threaded.c
> Collected: 2026-12-06
> Published: Unknown (source files at lingua-franca commit f98cfbed83cb1b994aaadc414884198110c1b34a and reactor-c commit cce628a82ddcb5d249f80e8bc19400070c5726c9)

_Note: verbatim excerpts: `FedGenerator.doGenerate` and `CExtension.initializeTargetConfig` override `keepalive` to true for a federated program (also over an explicit `keepalive: false`); reactor-c `_lf_next_locked`: starvation only for enclaves (`LF_ENCLAVES`), a FIXME and no starvation for centralized federates, and the plain branch notes that decentralized federates always have keepalive._

## lingua-franca FedGenerator.java

```java
   */
  public boolean doGenerate(Resource resource, LFGeneratorContext context) throws IOException {
    if (!federatedExecutionIsSupported(resource, context)) return true;
    cleanIfNeeded(context);

    // In a federated execution, we need keepalive to be true,
    // otherwise a federate could exit simply because it hasn't received
    // any messages.
    KeepaliveProperty.INSTANCE.override(targetConfig, true);

```

## lingua-franca CExtension.java

```java
      LFGeneratorContext context,
      List<String> federateNames,
      FederateInstance federate,
      FederationFileConfig fileConfig,
      MessageReporter messageReporter,
      RtiConfig rtiConfig)
      throws IOException {

    CExtensionUtils.handleCompileDefinitions(federate, federateNames, rtiConfig, messageReporter);

    generateCMakeInclude(federate, fileConfig);

    KeepaliveProperty.INSTANCE.override(federate.targetConfig, true);

```

## reactor-c core/threaded/reactor_threaded.c (`_lf_next_locked`)

```c
  // Check for starvation. If our next tag is FOREVER_TAG now. This means that
  // we have no events on our event queue and that the RTI has granted us a TAG
  // to advance to FOREVER. I.e. all upstream enclaves have terminated and sent
  // an LTC for FOREVER. We can, in this case, terminate the current enclave.
  if (!keepalive_specified && lf_tag_compare(next_tag, FOREVER_TAG) == 0) {
    lf_set_stop_tag(env, (tag_t){.time = env->current_tag.time, .microstep = env->current_tag.microstep + 1});
    next_tag = get_next_event_tag(env);
  }
#elif defined FEDERATED_CENTRALIZED
  // In case this is in a federation with centralized coordination, notify
  // the RTI of the next earliest tag at which this federate might produce
  // an event. This function may block until it is safe to advance the current
  // tag to the next tag. Specifically, it blocks if there are upstream
  // federates. If an action triggers during that wait, it will unblock
  // and return with a time (typically) less than the next_time.
  tag_t grant_tag = send_next_event_tag(env, next_tag, true); // true means this blocks.
  while (lf_tag_compare(grant_tag, next_tag) < 0) {
    next_tag = get_next_event_tag(env);
    grant_tag = send_next_event_tag(env, next_tag, true);
  }
  // Granted tag is greater than or equal to next event tag that we sent to the RTI.
  // Since send_next_event_tag releases the mutex lock internally, we need to check
  // again for what the next tag is (e.g., the stop time could have changed).
  next_tag = get_next_event_tag(env);

  // FIXME: Do starvation analysis for centralized coordination.
  // Specifically, if the event queue is empty on *all* federates, this
  // can become known to the RTI which can then stop execution.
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
```
