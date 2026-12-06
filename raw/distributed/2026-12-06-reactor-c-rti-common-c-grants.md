# reactor-c RTI grant logic: core/federated/RTI/rti_common.c (excerpts)

> Source: https://github.com/lf-lang/reactor-c/blob/cce628a82ddcb5d249f80e8bc19400070c5726c9/core/federated/RTI/rti_common.c
> Collected: 2026-12-06
> Published: Unknown (source file at commit cce628a82ddcb5d249f80e8bc19400070c5726c9)

_Note: verbatim excerpts: `_logical_tag_complete`, `earliest_future_incoming_message_tag` (EIMT), `eimt_strict` and `tag_advance_grant_if_safe` (TAG vs PTAG)._

```c
void _logical_tag_complete(scheduling_node_t* enclave, tag_t completed) {
  // FIXME: Consolidate this message with NET to get NMR (Next Message Request).
  // Careful with handling startup and shutdown.
  LF_MUTEX_LOCK(rti_common->mutex);

  enclave->completed = completed;

  LF_PRINT_LOG("RTI received from federate/enclave %d the latest tag confirmed (LTC) " PRINTF_TAG ".", enclave->id,
               enclave->completed.time - start_time, enclave->completed.microstep);

  // Check downstream scheduling_nodes to see whether they should now be granted a TAG.
  for (int i = 0; i < enclave->num_immediate_downstreams; i++) {
    scheduling_node_t* downstream = rti_common->scheduling_nodes[enclave->immediate_downstreams[i]];
    // Notify downstream enclave if appropriate.
    notify_advance_grant_if_safe(downstream);
    // Notify scheduling_nodes downstream of downstream if appropriate.
    notify_downstream_advance_grant_if_safe(downstream);
  }

  LF_MUTEX_UNLOCK(rti_common->mutex);
}

tag_t earliest_future_incoming_message_tag(scheduling_node_t* e) {
  // First, we need to find the shortest path (minimum delay) path to each upstream node
  // and then find the minimum of the node's recorded NET plus the minimum path delay.
  // Update the shortest paths, if necessary.
  update_min_delays();

  // Next, find the tag of the earliest possible incoming message from upstream enclaves or
  // federates, which will be the smallest upstream NET plus the least delay.
  // This could be NEVER_TAG if the RTI has not seen a NET from some upstream node.
  tag_t t_d = FOREVER_TAG;
  int n = rti_common->number_of_scheduling_nodes;
  for (int i = 0; i < n; i++) {
    if (lf_tag_compare(rti_common->min_delays[i * n + e->id], FOREVER_TAG) != 0) {
      // Node i is upstream of e with min delay rti_common->min_delays[i * n + e->id]
      scheduling_node_t* upstream = rti_common->scheduling_nodes[i];
      if (upstream->state == NOT_CONNECTED)
        continue;
      // If we haven't heard from the upstream node, then assume it can send an event at the start time.
      if (lf_tag_compare(upstream->next_event, NEVER_TAG) == 0) {
        tag_t start_tag = {.time = start_time, .microstep = 0};
        upstream->next_event = start_tag;
      }
      // The min_delay here is a tag_t, not an interval_t because it may account for more than
      // one connection. No delay at all is represented by (0,0). A delay of 0 is represented
      // by (0,1). If the time part of the delay is greater than 0, then we want to ignore
      // the microstep in upstream->next_event because that microstep will have been lost.
      // Otherwise, we want preserve it and add to it. This is handled by lf_tag_add().
      tag_t earliest_tag_from_upstream = lf_tag_add(upstream->next_event, rti_common->min_delays[i * n + e->id]);

      /* Following debug message is too verbose for normal use:
      LF_PRINT_DEBUG("RTI: Earliest next event upstream of fed/encl %d at fed/encl %d has tag " PRINTF_TAG ".",
              e->id,
              upstream->id,
              earliest_tag_from_upstream.time - start_time, earliest_tag_from_upstream.microstep);
      */
      if (lf_tag_compare(earliest_tag_from_upstream, t_d) < 0) {
        t_d = earliest_tag_from_upstream;
      }
    }
  }
  return t_d;
}

tag_t eimt_strict(scheduling_node_t* e) {
  // Find the tag of the earliest possible incoming message from immediately upstream
  // enclaves or federates that are not part of a zero-delay cycle.
  // This will be the smallest upstream NET plus the least delay.
  // This could be NEVER_TAG if the RTI has not seen a NET from some upstream node.
  tag_t t_d = FOREVER_TAG;
  for (int i = 0; i < e->num_immediate_upstreams; i++) {
    scheduling_node_t* upstream = rti_common->scheduling_nodes[e->immediate_upstreams[i]];
    // Skip this node if it is part of a zero-delay cycle.
    if (is_in_zero_delay_cycle(upstream))
      continue;
    // If we haven't heard from the upstream node, then assume it can send an event at the start time.
    if (lf_tag_compare(upstream->next_event, NEVER_TAG) == 0) {
      tag_t start_tag = {.time = start_time, .microstep = 0};
      upstream->next_event = start_tag;
    }
    // Need to consider nodes that are upstream of the upstream node because those
    // nodes may send messages to the upstream node.
    tag_t earliest = earliest_future_incoming_message_tag(upstream);
    // If the next event of the upstream node is earlier, then use that.
    if (lf_tag_compare(upstream->next_event, earliest) < 0) {
      earliest = upstream->next_event;
    }
    tag_t earliest_tag_from_upstream = lf_delay_tag(earliest, e->immediate_upstream_delays[i]);
    LF_PRINT_DEBUG("RTI: Strict EIMT of fed/encl %d at fed/encl %d has tag " PRINTF_TAG ".", e->id, upstream->id,
                   earliest_tag_from_upstream.time - start_time, earliest_tag_from_upstream.microstep);
    if (lf_tag_compare(earliest_tag_from_upstream, t_d) < 0) {
      t_d = earliest_tag_from_upstream;
    }
  }
  return t_d;
}

tag_advance_grant_t tag_advance_grant_if_safe(scheduling_node_t* e) {
  tag_advance_grant_t result = {.tag = NEVER_TAG, .is_provisional = false};

  // Check how many upstream federates are connected
  int num_connected_upstream = 0;

  // Find the earliest LTC of upstream scheduling_nodes (M).
  tag_t min_upstream_completed = FOREVER_TAG;

  for (int j = 0; j < e->num_immediate_upstreams; j++) {
    scheduling_node_t* upstream = rti_common->scheduling_nodes[e->immediate_upstreams[j]];

    // Ignore this enclave/federate if it is not connected.
    if (upstream->state == NOT_CONNECTED)
      continue;
    num_connected_upstream++;

    // Adjust by the "after" delay.
    // Note that "no delay" is encoded as NEVER,
    // whereas one microstep delay is encoded as 0LL.
    tag_t candidate = lf_delay_strict(upstream->completed, e->immediate_upstream_delays[j]);

    if (lf_tag_compare(candidate, min_upstream_completed) < 0) {
      min_upstream_completed = candidate;
    }
  }
  if (lf_tag_compare(min_upstream_completed, NEVER_TAG) == 0) {
    LF_PRINT_LOG("RTI: Minimum upstream LTC for federate/enclave %d is NEVER (no LTC from connected upstreams).",
                 e->id);
  } else if (lf_tag_compare(min_upstream_completed, FOREVER_TAG) == 0) {
    LF_PRINT_LOG("RTI: Minimum upstream LTC for federate/enclave %d is FOREVER.", e->id);
  } else {
    LF_PRINT_LOG("RTI: Minimum upstream LTC for federate/enclave %d is " PRINTF_TAG "(adjusted by after delay).", e->id,
                 min_upstream_completed.time - start_time, min_upstream_completed.microstep);
  }

  if (num_connected_upstream == 0) {
    // None of the immediate upstream federates is currently connected.
    if (!rti_common->has_transients) {
      // With no transients, a disconnected upstream has resigned and can never send another
      // message. Grant a tag advance all the way to FOREVER so this node can complete and shut
      // down. Granting only e->next_event is not enough here: with the DNET optimization the
      // federate may have stopped sending NETs, leaving e->next_event stale (behind last_granted),
      // in which case the grant would be redundant and suppressed, stalling the federation at
      // shutdown.
      result.tag = FOREVER_TAG;
      return result;
    }
    // With transients, a disconnected upstream may be a transient that later reconnects and sends
    // events, so we must not grant FOREVER (which would let this node terminate prematurely and
    // leave a rejoining transient with no downstream to receive its events). Granting this node's
    // own next event is safe: a rejoining transient is assigned an effective_start_tag strictly
    // greater than this node's last_granted (see the RTI join handler), so it can never send a
    // message at or before a tag we have already granted here.
    tag_t grant = e->next_event;
    // With the DNET optimization e->next_event may be stale (behind last_granted) because the
    // federate stopped sending NETs. During shutdown that stale value would make the grant
    // redundant and get suppressed, stalling this node one microstep short of the stop tag (the
    // same failure mode fixed above for the no-transient case). Once a stop tag has been
    // established (max_stop_tag != NEVER), advance at least to it so the node can terminate. This
    // is still bounded (never FOREVER while transients might rejoin) and safe for the same
    // effective_start_tag reason.
    if (lf_tag_compare(rti_common->max_stop_tag, NEVER_TAG) != 0 &&
        lf_tag_compare(grant, rti_common->max_stop_tag) < 0) {
      grant = rti_common->max_stop_tag;
    }
    if (lf_tag_compare(grant, FOREVER_TAG) != 0) {
      result.tag = grant;
      return result;
    }
  } else if (lf_tag_compare(min_upstream_completed, e->last_granted) > 0 &&
             lf_tag_compare(min_upstream_completed, e->next_event) >= 0 // The enclave has to advance its tag
  ) {
    result.tag = min_upstream_completed;
    return result;
  }

  // Can't make progress based only on upstream LTCs.
  // If all (transitive) upstream scheduling_nodes of the enclave
  // have earliest event tags such that the
  // enclave can now advance its tag, then send it a TAG message.
  // Find the tag of the earliest event that may be later received from an upstream enclave
  // or federate (which includes any after delays on the connections).
  tag_t t_d = earliest_future_incoming_message_tag(e);

  // Tighten EIMT using immediate upstreams: an upstream with NET=FOREVER (no local
  // events) may still forward messages from further upstream. The transitive NET
  // walk above usually captures that, but only while further upstreams remain
  // connected and reflected in min_delays. Using min(NET, EIMT) per immediate
  // upstream matches eimt_strict's bound (but includes ZDC nodes) and prevents
  // over-granting when an intermediate's NET is FOREVER.
  for (int j = 0; j < e->num_immediate_upstreams; j++) {
    scheduling_node_t* upstream = rti_common->scheduling_nodes[e->immediate_upstreams[j]];
    if (upstream->state == NOT_CONNECTED) {
      continue;
    }
    if (lf_tag_compare(upstream->next_event, NEVER_TAG) == 0) {
      tag_t start_tag = {.time = start_time, .microstep = 0};
      upstream->next_event = start_tag;
    }
    tag_t earliest = earliest_future_incoming_message_tag(upstream);
    if (lf_tag_compare(upstream->next_event, earliest) < 0) {
      earliest = upstream->next_event;
    }
    tag_t candidate = lf_delay_tag(earliest, e->immediate_upstream_delays[j]);
    if (lf_tag_compare(candidate, t_d) < 0) {
      t_d = candidate;
    }
  }

  // Non-ZDC version of the above. This is a tag that must be strictly greater than
  // that of the next granted PTAG.
  tag_t t_d_strict = eimt_strict(e);

  LF_PRINT_LOG("RTI: Earliest next event upstream of node %d has tag " PRINTF_TAG ".", e->id, t_d.time - start_time,
               t_d.microstep);

  // Given an EIMT (earliest incoming message tag) there are these possible scenarios:
  //  1) The EIMT is greater than the NET we want to advance to. Grant a TAG.
  //  2) The EIMT is equal to the NET and the strict EIMT is greater than the net
  //     and the federate is part of a zero-delay cycle (ZDC).  Grant a PTAG.
  //  3) Otherwise, grant nothing and wait for further updates.

  if (                                                           // Scenario (1) above
      lf_tag_compare(t_d, e->next_event) > 0                     // EIMT greater than NET
      && lf_tag_compare(e->next_event, NEVER_TAG) > 0            // NET is not NEVER_TAG
      && lf_tag_compare(t_d, e->last_provisionally_granted) >= 0 // The grant is not redundant
                                                                 // (equal is important to override any previous
                                                                 // PTAGs).
      && lf_tag_compare(t_d, e->last_granted) > 0                // The grant is not redundant.
  ) {
    // No upstream node can send events that will be received with a tag less than or equal to
    // e->next_event, so it is safe to send a TAG.
    LF_PRINT_LOG("RTI: Earliest upstream message time for fed/encl %d is " PRINTF_TAG
                 "(adjusted by after delay). Granting tag advance (TAG) for " PRINTF_TAG,
                 e->id, t_d.time - lf_time_start(), t_d.microstep, e->next_event.time - lf_time_start(),
                 e->next_event.microstep);
    result.tag = lf_tag_latest_earlier(t_d);
  } else if (                                                   // Scenario (2) above
      lf_tag_compare(t_d, e->next_event) == 0                   // EIMT equal to NET
      && is_in_zero_delay_cycle(e)                              // The node is part of a ZDC
      && lf_tag_compare(t_d_strict, e->next_event) > 0          // The strict EIMT is greater than the NET
      && lf_tag_compare(t_d, e->last_provisionally_granted) > 0 // The grant is not redundant
      && lf_tag_compare(t_d, e->last_granted) > 0               // The grant is not redundant.
  ) {
    // Some upstream node may send an event that has the same tag as this node's next event,
    // so we can only grant a PTAG.
    LF_PRINT_LOG("RTI: Earliest upstream message time for fed/encl %d is " PRINTF_TAG
                 " (adjusted by after delay). Granting provisional tag advance (PTAG) for " PRINTF_TAG,
                 e->id, t_d.time - start_time, t_d.microstep, e->next_event.time - lf_time_start(),
                 e->next_event.microstep);
    result.tag = e->next_event;
    result.is_provisional = true;
  }
  return result;
}
```
