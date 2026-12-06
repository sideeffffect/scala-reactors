# lfc: automatic keepalive for programs with physical actions (GeneratorUtils, Target)

> Source: https://github.com/lf-lang/lingua-franca/blob/804bb6f/core/src/main/java/org/lflang/generator/GeneratorUtils.java (and Target.java, GeneratorBase.java)
> Collected: 2026-12-06
> Published: lingua-franca master at commit 804bb6f (living source)

## core/src/main/java/org/lflang/generator/GeneratorUtils.java (excerpt)

```java

  /**
   * Look for physical actions in 'resource'. If appropriate, set keepalive to true in
   * `targetConfig`. This is a helper function for setTargetConfig. It should not be used elsewhere.
   */
  public static void accommodatePhysicalActionsIfPresent(
      Set<Resource> resources,
      boolean setsKeepAliveOptionAutomatically,
      TargetConfig targetConfig,
      MessageReporter messageReporter) {
    if (!setsKeepAliveOptionAutomatically) {
      return;
    }
    for (Resource resource : resources) {
      for (Action action : findAll(resource, Action.class)) {
        if (action.getOrigin() == ActionOrigin.PHYSICAL
            && !targetConfig.isSet(KeepaliveProperty.INSTANCE)
            && !targetConfig.get(KeepaliveProperty.INSTANCE)) {
          // Keepalive was explicitly set to false; set it to true.

          KeepaliveProperty.INSTANCE.override(targetConfig, true);
          String message =
              String.format(
                  "Setting %s to true because of the physical action %s.",
                  KeepaliveProperty.INSTANCE.name(), action.getName());
          messageReporter.at(action).warning(message);
          return;
        }
      }
    }
  }
```

## core/src/main/java/org/lflang/target/Target.java (excerpt)

```java
  }

  /**
   * Return true if the keepalive option is set automatically for this target if physical actions
   * are detected in the program (and keepalive was not explicitly unset by the user).
   */
  public boolean setsKeepAliveOptionAutomatically() {
    return this != Rust && this != CPP;
  }

```

## core/src/main/java/org/lflang/generator/GeneratorBase.java (excerpt)

```java

    Set<Resource> allResources = GeneratorUtils.getResources(reactors);

    GeneratorUtils.accommodatePhysicalActionsIfPresent(
        allResources,
        getTarget().setsKeepAliveOptionAutomatically(),
        targetConfig,
        messageReporter);

```
