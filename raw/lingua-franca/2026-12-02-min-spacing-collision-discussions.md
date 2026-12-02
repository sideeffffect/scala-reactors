# min_spacing and same-tag collisions: handbook versions, issues and PRs (excerpts)

> Source: lf-lang.github.io (docs/writing-reactors/actions.mdx at 56292aa; versioned_docs 0.5.0-0.9.0); https://github.com/lf-lang/lf-lang.github.io/pull/327; https://github.com/lf-lang/reactor-c/pull/536; https://github.com/lf-lang/reactor-c/pull/318; https://github.com/lf-lang/lingua-franca/issues/1464; https://github.com/lf-lang/lingua-franca/pull/2527
> Collected: 2026-12-02
> Published: Unknown

- Note: EXCERPTS, collected with `git clone` and `gh` (issue/PR text and diffs). Only the parts
  about min_spacing, policies and same-tag collisions are kept. Text is verbatim.

## 1. Handbook, current (docs/writing-reactors/actions.mdx, lines 207-245)

unless there is already an event scheduled for the same action with the same tag.
In that case, a microstep is added to the tag. If there is again a previously scheduled
event with the same tag, then a microstep is added to the tag again.
This process is repeated until there is no previously scheduled event with the same tag.

If a `<min_spacing>` has been declared, then it gives a minimum logical time
interval between the tags of two subsequently scheduled events. The first effect this
has is that events will have monotically increasing tags. The difference between the
times of two successive tags is at least `<min_spacing>`. If the
preliminary time is closer than `<min_spacing>` to the time of the previously
scheduled event (if there is one), or if the preliminary time is earlier than
the previously scheduled event, then the time will be modified to enforce
the minimum spacing. The `<policy>` argument (if supported by the target)
determines how the minimum spacing constraint is enforced.

 Note that "previously scheduled" here means specifically the tag resulting from
 the most recent call to the schedule function for the same action.
 
 A `<min_spacing>` of 0 is not quite the same as no `<min_spacing>` declared.
 With a `<min_spacing>` of 0, events will still have monotically increasing tags,
 but the difference between the times of two successive tags can be 0.

<ShowIfs>
<ShowIf c uc py>

The `<policy>` is one of the following:

- `"defer"`: (**the default**) The event is added to the event queue with a tag that is equal to earliest time that satisfies the minimal spacing requirement. Assuming the time of the preceding event is _t_prev_, then the tag of the new event simply becomes _t_prev_ + `<min_spacing>`.
- `"drop"`: The new event is dropped and `schedule()` returns without having modified the event queue.
- `"replace"`: The payload (if any) of the new event is assigned to the preceding event if it is still pending in the event queue; no new event is added to the event queue in this case. If the preceding event has already been pulled from the event queue, the default `"defer"` policy is applied.

Note that while the `"defer"` policy is conservative in the sense that it does not discard events, it could potentially cause an unbounded growth of the event queue.

</ShowIf>

<ShowIf cpp ts rs>

> The `<policy>` argument is currently not supported by cpp, ts, or rs.


## 2. Handbook, versions 0.5.0-0.9.0 (version-0.9.0/writing-reactors/actions.mdx, lines 173-186)


If no `<min_spacing>` has been declared, then the tag of the event is simply the preliminary time
unless there is already an event scheduled for the same action with the same tag.
In that case, a microstep is added to the tag.
If there is again a previously scheduled event with the same tag, then a microstep is added to the tag again.
This process is repeated until there is no previously scheduled event with the same tag.
This is equvalent to specifying a `<min_spacing>` of 0 with a `"defer"` policy.

If a `<min_spacing>` has been declared, then it gives a minimum logical time
interval between the tags of two subsequently scheduled events. If the
preliminary time is closer than `<min_spacing>` to the time of the previously
scheduled event (if there is one), then `<policy>` (if supported by the target)
determines how the minimum spacing constraint is enforced.
Note that "previously scheduled" here means specifically the tag resulting from

## 3. reactor-c PR #536 "Handle min_spacing of zero correctly" (Edward A. Lee, merged 2025-07)

Diff of include/api/schedule.h and lib/schedule.c (lines starting with + or -):

--- a/include/api/schedule.h
+++ b/include/api/schedule.h
- * In that case, a microstep is added to the tag.
- * If there is again a previously scheduled event with the same tag, then a microstep is added to the tag again.
+ * In that case, a microstep is added to the tag. If there is again a previously scheduled
+ * event with the same tag, then a microstep is added to the tag again.
- * This is equvalent to specifying a `<min_spacing>` of 0 with a `"defer"` policy.
- * interval between the tags of two subsequently scheduled events. If the
+ * interval between the tags of two subsequently scheduled events. The first effect this
+ * has is that events will have monotically increasing tags. The difference between the
+ * times of two successive tags is at least `<min_spacing>`. If the
- * the minimum spacing. The `<policy>` argument (if supported by the target)
- * determines how the minimum spacing constraint is enforced.
+ * the minimum spacing. The `<policy>` argument  determines how the minimum spacing
+ * constraint is enforced.
+ * A `<min_spacing>` of 0 is not quite the same as no `<min_spacing>` declared.
+ * With a `<min_spacing>` of 0, events will still have monotically increasing tags,
+ * but the difference between the times of two successive tags can be 0.
- * For example, suppose the minimum spacing of a logical action is 10 ms and the policy is `"defer"`. 
+ * For example, suppose the minimum spacing of a logical action is 10 ms and the policy is `"defer"`.
--- a/lib/schedule.c
+++ b/lib/schedule.c
-  if (min_spacing <= 0) {
+  if (min_spacing < 0) {
-    if (earliest_time > intended_tag.time) {
+    if (earliest_time > intended_tag.time || (earliest_time == intended_tag.time && min_spacing == 0)) {

## 4. lf-lang.github.io PR #327 (adds "update"; open, changes requested, 2026-02)

Review and comments:

author:	edwardalee
association:	contributor
edited:	false
status:	changes requested
--
This is incredibly subtle.  It feels like we need a lawyer to write the docs!  I think I found a contradiction in the docs, however, so it still needs refinement.
--
author:	lsk567
association:	contributor
edited:	false
status:	none
--
TODO:
- Update the `update` policy's implementation to fall back to defer, so that `min_spacing` stays as an invariant across four policies.
- Implement the `election_timeout` mechanism in Raft by bringing the logic into the application level, similar to the heart beat example.
--
--- edwardalee docs/writing-reactors/actions.mdx:183
```suggestion
times of two successive tags is at least `<min_spacing>`, with exceptions noted below. If the
```
--- edwardalee docs/writing-reactors/actions.mdx:202
Suggest adding:
```
A `min_spacing` of 0 with a `"defer"` policy is the same as having no `min_spacing` declaration at all.
```
--- edwardalee docs/writing-reactors/actions.mdx:205
```suggestion
- `"update"`: When a new event _e'_ is scheduled at time _t'_, the scheduler checks two conditions: (1) whether the event queue contains an earlier pending event _e_ at some time _t_ for the same action, and (2) whether _t'_ >= _t_ + `<min_spacing>`. If **both** conditions are true, the earlier event _e_ at _t_ is dropped and the new event _e'_ at _t'_ is kept. If **either** condition is false, the new event _e'_ at _t'_ is scheduled normally, as if no `min_spacing` had been specified.
```
--- edwardalee docs/writing-reactors/actions.mdx:209
```suggestion
- **"defer" and "drop"** govern how a _new_ event is handled relative to the most recent previously scheduled event for the same action, including events that have already been committed (i.e., already popped from the event queue and processed). These policies decide whether the new event should be added to the queue or not.
```
--- edwardalee docs/writing-reactors/actions.mdx:204
The last sentence here implies that `"replace"` _does_ guarantee that `min_spacing` is respected.  Is this what the current implementation actually does?  In any case, this sentence contradicts what is said below.
--- edwardalee docs/writing-reactors/actions.mdx:217
This contradicts the description of `"replace"` above.
--- edwardalee docs/writing-reactors/actions.mdx:230
```suggestion
Here, the `forever` min_spacing ensures that at most one event for this action is on the event queue at any time (since no two events can ever satisfy a spacing of `forever`). Each time a heartbeat is received, the reactor schedules a new `election_timeout_reached` event in the future. Because the policy is `"update"`, the new event replaces the old pending timeout event, effectively resetting the watchdog. If no heartbeat arrives before the timeout, the pending event fires and triggers a reaction, which then handles the timeout, for example by triggering an election.
```

Added text in the diff:

+`"defer"` (the default), `"drop"`, `"replace"`, or `"update"`. Note that the quotation marks are needed.
+- `"update"`: When a new event _e'_ is scheduled at time _t'_, the scheduler checks two conditions: (1) whether the event queue contains an earlier pending event _e_ at time _t_ for the same action, and (2) whether _t'_ >= _t_ + `<min_spacing>`. If **both** conditions are true, the earlier event _e_ at _t_ is dropped and the new event _e'_ at _t'_ is kept. If **either** condition is false, the new event _e'_ at _t'_ is scheduled normally.
+
+**Semantic distinction between policies.** The four policies fall into two categories:
+
+- **"defer" and "drop"** govern how a _new_ event is handled relative to _all_ previously scheduled events for the same action, including events that have already been committed (i.e., already popped from the event queue and assigned to a tag). These policies decide whether the new event should be added to the queue or not.
+- **"replace" and "update"** govern how a new event interacts with an _existing pending_ event still on the event queue. They modify or remove a pending event rather than simply accepting or rejecting the new one.
+
+**"replace" vs. "update".** The key difference is which event's time is kept:
+- `"replace"` keeps the _earlier_ event's time and updates its payload with the new event's payload.
+- `"update"` keeps the _newer_ event's time and drops the earlier pending event.
+
+:::caution
+The `"replace"` and `"update"` policies do **not** guarantee that `<min_spacing>` is always respected. If the earlier event has already been popped from the event queue (i.e., the runtime has already committed to executing at that tag), then the policy cannot find it to replace or update. In that case, the new event is scheduled normally, which may result in two events closer together than `<min_spacing>`.
+:::
+### Watchdog Timer Pattern Using "update"
+
+The `"update"` policy is useful for implementing a logical-time-aware watchdog timer. For example, in a Raft consensus protocol, an election timeout can be modeled as follows:
+
+```lf
+logical action election_timeout_reached(0 sec, forever, "update")
+```
+
+Here, the `forever` min_spacing ensures that at most one event for this action is on the event queue at any time (since no two events can ever satisfy a spacing of `forever`). Each time a heartbeat is received, the reactor schedules a new `election_timeout_reached` event in the future. Because the policy is `"update"`, the new event replaces the old pending timeout event, effectively resetting the watchdog. If no heartbeat arrives before the timeout, the pending event fires and triggers an election.
+
+This pattern works correctly for both centralized and decentralized coordination because it operates in logical time.
+

## 5. reactor-c PR #318 "Fix minimum spacing of actions and reference to freed event" (2023-12), comments


--
--- lhstrh core/reactor_common.c:1046
We had decided that "replace" should become the default (see https://github.com/lf-lang/lingua-franca/issues/1464#issuecomment-1797990069). I think it would make that change as part of PR and I can help with that.
--- edwardalee core/reactor_common.c:1046
Actually, "replace" has a very weird feature, one that convinces me it should **not** be the default.  In particular, I can ask for a value to be scheduled at, say, (1000, 0), and because of the "replace" policy, the value will appear at (500, 0). Time travel!

In any case, that change, if we make it, should be a separate PR and should be coupled with the other changes in [1464](https://github.com/lf-lang/lingua-franca/issues/1464#issuecomment-1797990069), I think.  I don't think we should slow down this PR for it.
--- lhstrh core/reactor_common.c:1046
The reason I'm making this connection is that we have several very long threads discussing weird corner cases and making proposals for changes. The problem with these threads is that they tend to linger, and, over time, related issues are then discussed independently, completely ignoring progress that previously had been made...

I'm not proposing a hold up, and wanted to get right to it, but your comment just now gives me pause... Have you gone over the thread that I linked to?
--- lhstrh core/reactor_common.c:1046
> Actually, "replace" has a very weird feature, one that convinces me it should **not** be the default. In particular, I can ask for a value to be scheduled at, say, (1000, 0), and because of the "replace" policy, the value will appear at (500, 0). Time travel!

I'm not sure that the behavior you're describing is implied by the term "replace." What if we don't only update the value, but also the tag (i.e., a wholesale replacement of the event)?

Also, it seems that most weird scenarios are tied with non-monotonic event sequences to begin with, which seem atypical.
--- edwardalee core/reactor_common.c:1046
The "replace" in [1464](https://github.com/lf-lang/lingua-franca/issues/1464#issuecomment-1797990069) is not referring the policy to use to handle `min_spacing`.  That issue is talking about something else altogether, which is what to do when two `lf_schedule` calls on the same action are requesting an event at the same future tag.  The proposal in [1464](https://github.com/lf-lang/lingua-franca/issues/1464#issuecomment-1797990069) is that the second event will replace the first.  This would be largely independent of the `min_spacing` property and its policy.

The `min_spacing` policy kicks in not when two calls to `lf_schedule` ask for the same tag, but when they as for two _times_ that are too close together.  The `replace` policy could do one of two things:

1. Replace the earlier event's value with the new value (what this PR does), or
2. Remove the earlier event and insert the new event at the later tag.

Both of these have undesirable features.  The first does time travel, the second discards an earlier event and therefore slows down responses.  In fact, the second one could result in a system _never_ responding because each event gets replaced with a later event, and before the later event can be replaced, it too gets replaced.  This is nastier than time travel, IMHO, so I opted for 1.

A better solution might be to eliminate the "replace" policy altogether.  That would be better than making it the default.

--- SheaFixstars core/reactor_common.c:1046
I think that there is merit in both of the replace policy actions that are mentioned. The developer may want one behavior over the other depending on the exact requirement and what tradeoff is acceptable.

As such would it be appropriate to suggest that the _current_ `replace` policy gets renamed to an `update` policy which may convey the actual action of what is happening a bit better. 
And a new `replace` policy is added that implements the 2. point of replacing the previous event in its entirety thus acting at the later time.

If the `replace` policy is eliminated then I believe it is necessary for the ability to control event queues, such as removing an event. To be able to remove stale data from a queue for newer data to be used as an example. 
But should that default policy change even be for all actions or an action with the same time but different tag? As my reading of the proposal looks like it morphed from scheduling actions at the same time and how to handle that to the default policy for all actions.
--- edwardalee core/reactor_common.c:1046
I agree that update would be better name for the replace policy.  But I'm not sure we want to even offer option 2.  The risk of having a never-ending chain of never processed events seems like it could create safety risks. Imagine someone repeatedly pushing an emergency stop button and having each event replace the previous before it can get processed.
--- edwardalee core/reactor_common.c:1046
This PR seems to be stalled on what I consider to be a secondary issue that should be split off into a separate issue.  At most, this PR could do the rename of "replace" policy to "update" policy.  However, such a change is not backward compatible, requires updates in two repos, and requires updating the handbook web pages.  I don't have the bandwidth to make this change right now.  Should we merge this and open an issue for that change?
--- SheaFixstars core/reactor_common.c:1046

## 6. lingua-franca issue #1464 "Make replace the default policy ..." (opened 2022-11-07, open), selected comments

author:	edwardalee
association:	collaborator
edited:	false
status:	none
--
This is a very good point. I would support switching to a last writer wins semantics. There are some subtleties, though:
1. There are two tags involved: Let g_1 be the tag at which lf_schedule is called and g_2 be the proposed tag of the logical action event.  Does "last writer wins" mean that _both_ tags have to match?  Or that only g_2 has to match?
2. With physical actions, it is not clear what this would mean because there is no well-defined g_1 when they are asynchronously scheduled. So we will likely be introducing an asymmetry between physical and logical actions.
--

[...]


The issue is not fixed yet for two reasons. First, I personally was never really convinced that the current C semantics is a sane default and, second, I did not yet encounter a use-case where it actually mattered.

I would be all for using the replace policy described here as default. It seems more intuitive and can be easily predicted. By this I mean that if I call schedule at tag (t, n)/with delay d, then I know precisely hat the new event is scheduled at tag (t+d, 0). With the current C policy, it could be any tag (t+d, m) and I cannot make any predictions on the value of m as I don't know which other reactions might already have scheduled the action at t+d.

While writing this I  also thought of an actual use-case that is not possible to implement using the current C semantics. Imagine if we would want to "unschedule" an action. I think there is an issue somewhere saying that it would be a great feature to be able to actually delete events from the event queue. Here, however, I mean overwriting an events value (e.g. with nullptr) and thus marking it as invalid to the reactions triggered by it.
--

[...]

It seems like we have three options on the table for how to assign microsteps to events/messages scheduled into the future: elementwise addition of logical times (also discussed in the issue that Christian linked ~~#203~~ #236), the addition described [here](https://github.com/lf-lang/lingua-franca/discussions/1307#discussioncomment-4249041), and the queueing that is currently implemented for the C target.

[...]

Suppose a reaction executes at tag $g = (t, m)$ and schedules an event $(5 \text{ms}, 0)$ into the future. (This is how I interpret after delays -- the $0$ microstep is implicit). Suppose also that the event is already scheduled at time $(t + 5 \text{ms}, 0)$.

1. The "elementwise addition" option says that the resulting event should be executed at tag $(t + 5 \text{ms}, m + 0)$.
2. The "weird addition" option says that the resulting event should be executed at tag $(t + 5 \text{ms}, 0)$.
3. The "queueing" option says that the resulting event should be scheduled at tag $(t + 5 \text{ms}, 1)$ so that the existing event at time $(t + 5 \text{ms}, 0)$ does not conflict with the new event.

If a reaction instead schedules an event $(0, 1)$ into the future (the current `after 0` semantics), then the "elementwise addition" option behaves the same as before, and the "weird addition" option behaves like "elementwise addition" because the first element of $(0, 1)$ is zero, and the "queueing" option behaves the same as before, incrementing the microstep as needed to avoid dropping or replacing an event.
--
author:	edwardalee
association:	collaborator
edited:	false
status:	none
--
I am convinced we should do element-wise addition. Volunteer to fix it in the C target? I'm not so sure whether we should do queueing or replacement when there is a collision. I guess the policies we have actions could specify these.
--

[...]

@petervdonovan, @edwardalee For me it is difficult to understand why you prefer the "elementwise addition" over the "weird addition". I have argued against the "queueing" in the past and I am fully on board with dropping it. However, to me the "elementwise addition" seems weird and I still find the  "weird addition" (as you call it), most intuitive. To me it seems really strange to require that microsteps are monotonic. I will try to explain below why.

1. My first encounter with super dense time I had when I worked with discrete even simulators for logic circuits. There you typically have events (like a positive edge on a clock signal) that some logic gates react to. If you don't care about modeling the delays of the gates, all the outputs are logically simultaneous. However, you still need to process the gates step by step. First, the ones who directly depend on the input event, then the ones that depend on the outputs produced in the previous step, and so on. These are effectively microsteps and a superdense time is created. However, there is no relation between microsteps at different ticks on the logical timeline. You always start at microstep zero. This concept is hardwired in my brain, at part of the reason why I struggle to understand why we should do this differently.
2. I think that the "weird addition" that is currently implemented in C++ and Rust (Not sure about TypeScript) has some interesting properties that we would loose otherwise. One of the examples to motivate microsteps, that I think also Edward used, is Newton's cradle. When we model this, the first sphere needs to transfer its momentum instantaneously to the last sphere. However, in a simulation we still need to do this step-wise and hence introduce microsteps. This is similar to the simulation of logic gates above. Imagine now we have a cradle with 5 spheres where each sphere is modeled as a reactor that has a momentum as input, a momentum as output, and a logical action to model delays. The middle spheres would always impose a microstep delay and the outer spheres would use their logical action to model the time it takes until they hit there neighboring sphere back. Let us imagine it takes 1s for a sphere to swing back and forth and the first strike of the left sphere happens at (0, 0). Then the right sphere, receives the momentum at (0, 4) and strikes again at (1s, 4). Then the lest  sphere receives the momentum at (1s, 8) and strikes back at (2s, 8). I find it weird that the microstep that is intended to disambiguate the different steps in transfering the momentum is preserved between strikes, but I am willing to accept it. However, things get really strange for me if we imagine simulating two cradles where one has 5 spheres and the other only 4. Under the current semantics, the strikes of both cradles are logically simultaneous. I think this is a very nice property of the model as it also reflects the (near) simultaneity of the events in the physical world. We completely loose this property if we use the elementwise addition.
3. Generalizing the example from 2., I think we are at risk of fragmenting the event queue with the proposed solution. There is a greater risk that events have different tags because of differences in the microstep. This means that, first, we need to schedule and process more events (which in my experience is the most time consuming part of the runtime), and second, we loose opportunities for executing events in parallel. This was mentioned above by Peter as "Potential loss of simultaneity".
4. Currently, the only mechanism that we have to set the microstep to a known value is resetting it to zero by scheduling a logical action. This can actually be leveraged if we want to make sure that two events are really processed in parallel no matter how the events are relayed upstream. With the elementwise addition we use this last resort of control over the microsteps. I think this was described by Peter above as "Uncertainty propagation".
5. Timers and physical actions would still always produce events at microstep zero. In a program that uses microstep delays, this will inevitably lead to a situation where scheduled actions cannot be simultaneous to events produced by timers and actions.

In summary, I think there is a lot that we would loose by using the "elementwise addition", but I could not extract from the discussion above what we would actually gain (other than it is mathematically nicer to express). Could you maybe explain the reasoning behind this and the practical impact of using elementwise addition?

[...]

Here's an attempt at summarizing what we talked about during our meeting.

1. We need to handle overflow of microsteps regardless of what semantics we choose.
2. It appears most of us agree that a more sensible default policy is `replace` (instead of `defer` or `drop`). It is the same kind of "last write wins" policy that applies to ports.
3. Having `replace` be the default policy for scheduling actions suggests that the implementation of `after` delays should also conform to it.
4. For the sake of analyzability, it is useful to make policies visible at the LF level (as opposed to hidden within the target code). We already have syntax for this, but @goens made a suggestion for an alternative syntax, which is elaborated on below.
5. If we stick with the policies (irrespective of the particular syntax we choose), all targets should implement it.

[...]

author:	lhstrh
association:	member
edited:	false
status:	none
--
Reading this thread, however, it does seems that everybody agrees that "replace" should be the default (and not "defer").
--
author:	SheaFixstars

## 7. lingua-franca PR #2527, test/C/src/DelayedActionDuplicate.lf (added lines)

+Subproject commit 15f6da68c29da67b2afa8f0faa072d8003df2e2b
+target C {
+  fast: true,
+  timeout: 5 s
+}
+
+main reactor {
+  timer t(0, 1 sec)
+  logical action a: int  // Default should be the same as a(0, 0, "defer").
+  logical action b(0, 0, "drop"): int
+  logical action c(0, 0, "replace"): int
+  state count_a: int = 0
+  state count_a_r: int = 0
+  state count_b: int = 0
+  state count_b_r: int = 0
+  state count_c: int = 0
+  state count_c_r: int = 1
+
+  reaction(t) -> a, b, c {=
+    // Schedule two events with the same tag for each action.
+    // First default is defer. Receiver should get both.
+    lf_schedule_int(a, MSEC(100), self->count_a++);
+    lf_schedule_int(a, MSEC(100), self->count_a++);
+    // Second is drop. Receiver should get only the first of the two.
+    lf_schedule_int(b, MSEC(100), self->count_b++);
+    lf_schedule_int(b, MSEC(100), self->count_b++);
+    // Third is replace. Receiver should get only the second of the two.
+    lf_schedule_int(c, MSEC(100), self->count_c++);
+    lf_schedule_int(c, MSEC(100), self->count_c++);
+  =}
+
+  reaction(a) {=
+    interval_t elapsed = lf_time_logical_elapsed();
+    lf_print("Defer policy: Received %d at " PRINTF_TAG, a->value, elapsed, lf_tag().microstep);
+    if (a->value != self->count_a_r) {
+      lf_print_error_and_exit("Defer policy: Expected %d but got %d", self->count_a_r, a->value);
+    }
+    self->count_a_r++;
+  =}
+
+  reaction(b) {=
+    interval_t elapsed = lf_time_logical_elapsed();
+    lf_print("Drop policy: Received %d at " PRINTF_TAG, b->value, elapsed, lf_tag().microstep);
+    if (b->value != self->count_b_r) {
+      lf_print_error_and_exit("Drop policy: Expected %d but got %d", self->count_b_r, b->value);
+    }
+    self->count_b_r += 2;
+  =}
+
+  reaction(c) {=
+    interval_t elapsed = lf_time_logical_elapsed();
+    lf_print("Replace policy: Received %d at " PRINTF_TAG, c->value, elapsed, lf_tag().microstep);
+    if (c->value != self->count_c_r) {
+      lf_print_error_and_exit("Replace policy: Expected %d but got %d", self->count_c_r, c->value);
+    }
+    self->count_c_r += 2;
+  =}
+}
