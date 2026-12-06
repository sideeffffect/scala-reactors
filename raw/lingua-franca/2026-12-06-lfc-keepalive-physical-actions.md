# lfc: keepalive is set automatically for programs with a physical action

> Source: https://github.com/lf-lang/lingua-franca (local checkout f98cfbe, 2026-11-25): core/src/main/java/org/lflang/generator/GeneratorUtils.java, core/src/main/java/org/lflang/target/Target.java
> Collected: 2026-12-06
> Published: Unknown

Excerpts only (verbatim).

## GeneratorUtils.accommodatePhysicalActionsIfPresent

```java
  /** Return the target declaration found in the given resource. */
  public static TargetDecl findTargetDecl(Resource resource) {
    return findAll(resource, TargetDecl.class).iterator().next();
  }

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

## Target.setsKeepAliveOptionAutomatically

```java
  /** Return a string that demarcates the beginning of a single-line comment. */
  public String getSingleLineCommentPrefix() {
    return this.equals(Target.Python) ? "#" : "//";
  }

  /**
   * Return true if the keepalive option is set automatically for this target if physical actions
   * are detected in the program (and keepalive was not explicitly unset by the user).
   */
  public boolean setsKeepAliveOptionAutomatically() {
    return this != Rust && this != CPP;
  }
```

## Callers

```
org/lflang/generator/GeneratorUtils.java:45:  public static void accommodatePhysicalActionsIfPresent(
org/lflang/generator/c/CGenerator.java:342:  public void accommodatePhysicalActionsIfPresent() {
org/lflang/generator/c/CGenerator.java:2156:    accommodatePhysicalActionsIfPresent();
org/lflang/generator/GeneratorBase.java:211:    GeneratorUtils.accommodatePhysicalActionsIfPresent(
```
