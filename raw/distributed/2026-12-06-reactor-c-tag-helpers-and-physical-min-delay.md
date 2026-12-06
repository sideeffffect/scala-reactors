# reactor-c tag helpers, TAG sending, and LF's min delay from a physical action to an output (excerpts)

> Source: https://github.com/lf-lang/reactor-c/blob/cce628a82ddcb5d249f80e8bc19400070c5726c9/core/tag.c, https://github.com/lf-lang/reactor-c/blob/cce628a82ddcb5d249f80e8bc19400070c5726c9/core/federated/RTI/rti_remote.c, https://github.com/lf-lang/lingua-franca/blob/f98cfbed83cb1b994aaadc414884198110c1b34a/core/src/main/java/org/lflang/federated/extensions/CExtension.java, https://github.com/lf-lang/lingua-franca/blob/f98cfbed83cb1b994aaadc414884198110c1b34a/core/src/main/java/org/lflang/federated/generator/FederateInstance.java
> Collected: 2026-12-06
> Published: Unknown (source files at reactor-c commit cce628a82ddcb5d249f80e8bc19400070c5726c9 and lingua-franca commit f98cfbed83cb1b994aaadc414884198110c1b34a)

_Note: verbatim excerpts: `lf_delay_strict` and `lf_tag_latest_earlier` (used by `tag_advance_grant_if_safe`); `notify_tag_advance_grant` (a grant goes out only above the last TAG and PTAG); LF's generation of `min_delay_from_physical_action_to_federate_output` (centralized only) and its graph search._

## reactor-c core/tag.c

```c
tag_t lf_delay_strict(tag_t tag, interval_t interval) {
  tag_t result = lf_delay_tag(tag, interval);
  if (interval != 0 && interval != NEVER && interval != FOREVER && result.time != NEVER && result.time != FOREVER) {
    result.time -= 1;
    result.microstep = UINT_MAX;
  }
  return result;
}

tag_t lf_tag_latest_earlier(tag_t tag) {
  if (lf_tag_compare(tag, NEVER_TAG) == 0 || lf_tag_compare(tag, FOREVER_TAG) == 0) {
    return tag;
  } else if (tag.microstep == 0) {
    tag.time -= 1;
    tag.microstep = UINT_MAX;
  } else {
    tag.microstep -= 1;
  }
  return tag;
}

```

## reactor-c core/federated/RTI/rti_remote.c

```c
void notify_tag_advance_grant(scheduling_node_t* e, tag_t tag) {
  if (e->state == NOT_CONNECTED || lf_tag_compare(tag, e->last_granted) <= 0 ||
      lf_tag_compare(tag, e->last_provisionally_granted) <= 0) {
    return;
  }
  // Need to make sure that the destination federate's thread has already
  // sent the starting MSG_TYPE_TIMESTAMP message.
  while (e->state == PENDING) {
    // Need to wait here.
    lf_cond_wait(&sent_start_time);
  }

  // Check if sending the tag advance grant needs to be delayed or not.
  // Delay is needed when a federate has at least one absent upstream transient.
  // The delay allows physical time to catch up with the logical time of the grant.
  // The reason for this is that once a tag advance is sent, an upstream transient
  // federate cannot join at a time earlier than the tag advance.
  // If we send a grant well before the physical time catches up, the transient federate
  // will be significantly delayed in joining the federation.
  federate_info_t* fed = GET_FED_INFO(e->id);
  if (!fed->has_upstream_transient_federates) {
    notify_tag_advance_grant_immediate(e, tag);
  } else {
    if (get_num_absent_upstream_transients(fed) > 0) {
      notify_grant_delayed(fed, tag, false);
    } else {
      notify_tag_advance_grant_immediate(e, tag);
    }
  }
}
```

## lingua-franca CExtension.java (`generateCodeForPhysicalActions`)

```java
  /**
   * Generate code to handle physical actions in the `federate`.
   *
   * @param messageReporter Used to report errors.
   * @return Generated code.
   */
  private String generateCodeForPhysicalActions(
      FederateInstance federate, MessageReporter messageReporter) {
    CodeBuilder code = new CodeBuilder();
    var coordinationMode = federate.targetConfig.get(CoordinationProperty.INSTANCE);
    var coordinationOptions = federate.targetConfig.get(CoordinationOptionsProperty.INSTANCE);
    if (coordinationMode.equals(CoordinationMode.CENTRALIZED)) {
      // If this program uses centralized coordination then check
      // for outputs that depend on physical actions so that null messages can be
      // sent to the RTI.
      var main =
          new ReactorInstance(
              FedASTUtils.findFederatedReactor(federate.instantiation.eResource()),
              messageReporter,
              1);
      // Use the instantiation to create a new ReactorInstance so that it gets the parameters of the
      // original.
      var instance =
          new ReactorInstance(federate.instantiation, main, messageReporter, -1, List.of());
      var outputDelayMap = federate.findOutputsConnectedToPhysicalActions(instance);
      var minDelay = TimeValue.MAX_VALUE;
      Output outputFound = null;
      for (Output output : outputDelayMap.keySet()) {
        var outputDelay = outputDelayMap.get(output);
        if (outputDelay.isEarlierThan(minDelay)) {
          minDelay = outputDelay;
          outputFound = output;
        }
      }
      if (federate.targetConfig.getOrDefault(DNETProperty.INSTANCE)) {
        ActionInstance found = federate.findPhysicalAction(instance);
        if (found != null) {
          String warning =
              String.join(
                  "\n",
                  "Found a physical action inside the federate "
                      + addDoubleQuotes(instance.getName()),
                  "and a signal downstream next event tag (DNET) will be used.",
                  "The signal DNET may increase the lag, the time difference between ",
                  "the time this physical action is scheduled and the time it is executed, ",
                  "specifically when this federate has multiple upstream reactors.",
                  "Consider disabling the signal DNET with a property {DNET: false}.");
          messageReporter.at(found.getDefinition()).warning(warning);
        }
      }
      if (minDelay != TimeValue.MAX_VALUE) {
        // Unless silenced, issue a warning.
        if (coordinationOptions.advanceMessageInterval == null) {
          String message =
              String.join(
                  "\n",
                  "Found a path from a physical action to output for reactor "
                      + addDoubleQuotes(instance.getName())
                      + ". ",
                  "The amount of delay is " + minDelay + ".",
                  "With centralized coordination, this can result in a large number of messages to"
                      + " the RTI.",
                  "Consider refactoring the code so that the output does not depend on the physical"
                      + " action,",
                  "or consider using decentralized coordination. To silence this warning, set the"
                      + " target",
                  "parameter coordination-options with a value like {advance-message-interval: 10"
                      + " msec}");
          messageReporter.at(outputFound).warning(message);
        }
        code.pr(
            "_fed.min_delay_from_physical_action_to_federate_output = "
                + CTypes.getInstance().getTargetTimeExpr(minDelay)
                + ";");
      }
    }
```

## lingua-franca FederateInstance.java

```java
  /**
   * Find output ports that are connected to a physical action trigger upstream in the same reactor.
   * Return a list of such outputs paired with the minimum delay from the nearest physical action.
   *
   * @param instance The reactor instance containing the output ports
   * @return A LinkedHashMap<Output, TimeValue>
   */
  public LinkedHashMap<Output, TimeValue> findOutputsConnectedToPhysicalActions(
      ReactorInstance instance) {
    LinkedHashMap<Output, TimeValue> physicalActionToOutputMinDelay = new LinkedHashMap<>();
    // Find reactions that write to the output port of the reactor
    for (PortInstance output : instance.outputs) {
      TimeValue minDelay = minDelayFromPhysicalActionTo(null, output);
      if (!Objects.equals(minDelay, TimeValue.MAX_VALUE)) {
        physicalActionToOutputMinDelay.put((Output) output.getDefinition(), minDelay);
      }
    }
    return physicalActionToOutputMinDelay;
  }

  @Override
  public String toString() {
    return "Federate "
        + id
        + ": "
        + ((instantiation != null) ? instantiation.getName() : "no name");
  }

  /**
   * Return the shortest total delay from an upstream physical action to the specified output port
   * or TimeValue.MAX_VALUE if there is no upstream physical action.
   *
   * @param port A port (either input or output) wrt which the min delay is a calculated.
   */
  private TimeValue minDelayFromPhysicalActionTo(
      Map<ReactionInstance, TimeValue> visited, PortInstance port) {
    if (visited == null) {
      visited = new HashMap<ReactionInstance, TimeValue>();
    }
    // For each output port, it may depend on reactions or be connected to upstream ports or both.
    TimeValue result = TimeValue.MAX_VALUE;
    // Check reactions that write directly to this port first.
    for (ReactionInstance reaction : port.getDependsOnReactions()) {
      TimeValue minDelay = minDelayFromPhysicalActionTo(visited, reaction);
      if (minDelay.isEarlierThan(result)) result = minDelay;
    }
    // Check upstream ports that connect to this port.
    for (var upstreamPort : port.getDependsOnPorts()) {
      var minDelayOnConnections = port.minDelayFrom(upstreamPort.instance);
      for (var reaction : upstreamPort.instance.getDependsOnReactions()) {
        var minDelayToReaction =
            minDelayFromPhysicalActionTo(visited, reaction).add(minDelayOnConnections);
        if (minDelayToReaction.isEarlierThan(result)) result = minDelayToReaction;
      }
    }
    return result;
  }

  /**
   * If the specified time is less than the time already stored in the map for the specified
   * reaction, or if there is no time stored in the map, then set the map to the specified time.
   *
   * @param map The map.
   * @param time The time.
   * @return True if the value was replaced.
   */
  private boolean replaceIfLess(
      Map<ReactionInstance, TimeValue> map, ReactionInstance reaction, TimeValue time) {
    var previous = map.get(reaction);
    if (previous == null || time.isEarlierThan(previous)) {
      map.put(reaction, time);
      return true;
    }
    return false;
  }

  /**
   * Return the shortest total delay from an upstream physical action to the specified reaction.
   *
   * @param visited A set of reactions that have been visited used to avoid deep loops.
   * @param reaction The reaction.
   * @return The minimum delay found to the nearest physical action and TimeValue.MAX_VALUE if there
   *     is no upstream physical action.
   */
  private TimeValue minDelayFromPhysicalActionTo(
      Map<ReactionInstance, TimeValue> visited, ReactionInstance reaction) {
    if (visited == null) {
      visited = new HashMap<ReactionInstance, TimeValue>();
    }
    var previousDelay = visited.get(reaction);
    if (previousDelay != null) {
      // The reaction is either in progress or resolved. Either way, return its delay.
      return previousDelay;
    }
    visited.put(reaction, TimeValue.MAX_VALUE);
    for (var trigger : reaction.triggers) {
      if (trigger instanceof ActionInstance action) {
        var actionDelay = action.getMinDelay();
        if (action.isPhysical()) {
          replaceIfLess(visited, reaction, actionDelay);
        } else {
          // Logical action. Follow it upstream.
          // Assume that all after delays have been converted to delay reactors, which use logical
          // actions.
          for (ReactionInstance uReaction : action.getDependsOnReactions()) {
            var uDelay = minDelayFromPhysicalActionTo(visited, uReaction).add(actionDelay);
            replaceIfLess(visited, reaction, uDelay);
          }
        }
      } else if (trigger instanceof PortInstance port) {
        // Regardless of whether the port is an output of a contained reactor or an input of
        // the container reactor, recurse on reactions that write to it as well as the upstream
        // ports connected to it.
        for (ReactionInstance uReaction : port.getDependsOnReactions()) {
          var uDelay = minDelayFromPhysicalActionTo(visited, uReaction);
          replaceIfLess(visited, reaction, uDelay);
        }
        for (var upstreamPort : port.getDependsOnPorts()) {
          var uDelay = minDelayFromPhysicalActionTo(visited, upstreamPort.instance);
          // Add the connection delay.
          var connectionDelay = port.minDelayFrom(upstreamPort.instance);
          replaceIfLess(visited, reaction, uDelay.add(connectionDelay));
        }
      }
    }
    return visited.get(reaction);
  }

  // TODO: Put this function into a utils file instead
  private <T> List<T> convertToEmptyListIfNull(List<T> list) {
    return list == null ? new ArrayList<>() : list;
  }
}
```
