# lfc: declaration-order edges and modes (ReactionInstanceGraph.addNodesAndEdges), with an lfc 0.13.0 experiment

> Source: https://github.com/lf-lang/lingua-franca/tree/f98cfbe (core/src/main/java/org/lflang/generator/ReactionInstanceGraph.java, ReactionInstance.java, ast/ASTUtils.java); lfc 0.13.0 (lf-cli-0.13.0-Linux-x86_64 release), run locally with `lfc --no-compile`
> Collected: 2026-12-06
> Published: Unknown (main branch at commit f98cfbe, 2026-11-25; lfc 0.13.0 release)

_Note: Verbatim excerpts and verbatim tool output; license headers and unrelated code removed._

## ReactionInstanceGraph.addNodesAndEdges (lines 186-216)

```java
  protected void addNodesAndEdges(ReactorInstance reactor) {
    ReactionInstance previousReaction = null;
    for (ReactionInstance reaction : reactor.reactions) {
      List<Runtime> runtimes = reaction.getRuntimeInstances();

      // Add reactions of this reactor.
      for (Runtime runtime : runtimes) {
        this.addNode(runtime);
      }

      // If there is an earlier reaction in this same reactor, then
      // create a link in the reaction graph for all runtime instances.
      if (previousReaction != null) {
        List<Runtime> previousRuntimes = previousReaction.getRuntimeInstances();
        int count = 0;
        for (Runtime runtime : runtimes) {
          // Only add the reaction order edge if previous reaction is outside of a mode or both are
          // in the same mode
          // This allows modes to break cycles since modes are always mutually exclusive.
          if (runtime.getReaction().getMode(true) == null
              || runtime.getReaction().getMode(true) == reaction.getMode(true)) {
            this.addEdge(runtime, previousRuntimes.get(count));
            count++;
          }
        }
      }
      // Enclave connections are special. There is no need for dependencies between reactions.
      if (AttributeUtils.findAttributeByName(reactor.reactorDefinition, "_enclave_connection")
          == null) {
        previousReaction = reaction;
      }
```

## ReactionInstance.Runtime.getReaction (lines 450-452)

```java
    public ReactionInstance getReaction() {
      return ReactionInstance.this;
    }
```

## ASTUtils.collectElements (lines 574-583): mode reactions at their textual position

```java
    // Add elements of the current reactor.
    result.addAll((EList<T>) definition.eGet(feature));

    if (includeModes && reactorModeFeatureMap.containsKey(feature)) {
      var modeFeature = reactorModeFeatureMap.get(feature);
      // Add elements of elements defined in modes.
      for (Mode mode : includeSuperClasses ? allModes(definition) : definition.getModes()) {
        insertModeElementsAtTextualPosition(result, (EList<T>) mode.eGet(modeFeature), mode);
      }
    }
```

## Experiment 1: levels (lfc 0.13.0, `lfc --no-compile src/ModeOrder.lf`)

```lf
target C

reactor R {
  input in: int
  reaction(in) {= /* r0 outside */ =}
  initial mode A {
    reaction(in) {= /* r1 in A */ =}
  }
  mode B {
    reaction(in) {= /* r2 in B */ =}
  }
  reaction(in) {= /* r3 outside, after modes */ =}
}

main reactor {
  timer t(0)
  r = new R()
  reaction(t) -> r.in {= lf_set(r.in, 1); =}
}
```

Generated `src-gen/ModeOrder/ModeOrder.c` (reactions of `r` in textual order r0..r3):

```c
modeorder_main_self[0]->_lf__reaction_0.index = lf_combine_deadline_and_level(9223372036854775807, 0);
modeorder_r_self[0]->_lf__reaction_0.index = lf_combine_deadline_and_level(9223372036854775807, 1);
modeorder_r_self[0]->_lf__reaction_1.index = lf_combine_deadline_and_level(9223372036854775807, 2);
modeorder_r_self[0]->_lf__reaction_2.index = lf_combine_deadline_and_level(9223372036854775807, 3);
modeorder_r_self[0]->_lf__reaction_3.index = lf_combine_deadline_and_level(9223372036854775807, 4);
```

## Experiment 2: a loop closed only by declaration order across modes (`lfc --no-compile src/ModeLoop.lf`)

```lf
target C

reactor Modal {
  input in2: int
  output out: int
  mode Two {
    reaction(in2) {= =}
  }
  initial mode One {
    reaction(startup) -> out {= lf_set(out, 1); =}
  }
}

reactor Echo {
  input in: int
  output out: int
  reaction(in) -> out {= lf_set(out, in->value); =}
}

main reactor {
  m = new Modal()
  e = new Echo()
  m.out -> e.in
  e.out -> m.in2
}
```

Output:

```
lfc: error: Cyclic dependency due to succeeding reaction. Consider reordering reactions within reactor Modal to avoid causality loop.
lfc: error: Reaction triggers involved in cyclic dependency in reactor Modal: in2.
lfc: error: Cyclic dependency due to preceding reaction. Consider reordering reactions within reactor Modal to avoid causality loop.
lfc: error: Reaction effects involved in cyclic dependency in reactor Modal: out.
lfc: error: Reaction triggers involved in cyclic dependency in reactor Echo: in.
```
