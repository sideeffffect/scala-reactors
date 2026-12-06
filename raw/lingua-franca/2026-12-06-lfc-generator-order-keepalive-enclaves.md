# lfc: order of the keepalive check and the enclave transformation (GeneratorBase, CGenerator)

> Source: https://github.com/lf-lang/lingua-franca/tree/f98cfbe (core/src/main/java/org/lflang/generator/GeneratorBase.java; core/src/main/java/org/lflang/generator/c/CGenerator.java; core/src/main/java/org/lflang/generator/c/CEnclavedReactorTransformation.java; test/C/src/enclave/PhysicalEnclavedConnection.lf)
> Collected: 2026-12-06
> Published: Unknown (main branch at commit f98cfbe, 2026-11-25)

_Note: Verbatim excerpts; license headers and unrelated code removed._

## GeneratorBase.doGenerate (lines 203-232)

```java
    // Collect reactors and create an instantiation graph.
    // These are needed to figure out which resources we need
    // to validate, which happens in setResources().
    setReactorsAndInstantiationGraph(context.getMode());

    Set<Resource> allResources = GeneratorUtils.getResources(reactors);

    GeneratorUtils.accommodatePhysicalActionsIfPresent(
        allResources,
        getTarget().setsKeepAliveOptionAutomatically(),
        targetConfig,
        messageReporter);

    // Load target properties for all resources.
    allResources.forEach(r -> loadTargetProperties(r));

    for (AstTransformation transformation : astTransformations) {
      transformation.applyTransformation(reactors);
    }

    // Transform connections that reside in mutually exclusive modes and are otherwise conflicting
    // This should be done before creating the instantiation graph
    transformConflictingConnectionsInModalReactors(allResources);

    // Invoke these functions a second time because transformations
    // may have introduced new reactors!
    setReactorsAndInstantiationGraph(context.getMode());
```

## CGenerator constructor (lines 320-326): the enclave transformation is an AST transformation

```java
    this.enclaveAST = new CEnclavedReactorTransformation(fileConfig.resource, types);

    registerTransformation(this.enclaveAST);

    registerTransformation(
        new DelayedConnectionTransformation(
            delayConnectionBodyGenerator, types, fileConfig.resource, true, true));
```

## CEnclavedReactorTransformation.createEnclaveConnectionClass (lines 180-203)

```java
  private Reactor createEnclaveConnectionClass() {
    if (connectionReactor != null) {
      return connectionReactor;
    }
    Resource resource;
    try {
      resource =
          getResourceFromClassPath(
              this.mainResource.getResourceSet(), enclaveConnectionLibraryPath);
    } catch (Exception e) {
      throw new RuntimeException("Could not retrieve EnclaveConnection library reactor from JAR");
    }

    // Get the reactor.
    Iterable<EObject> nodes = IteratorExtensions.toIterable(resource.getAllContents());
    var connReactor = IterableExtensions.filter(nodes, Reactor.class).iterator().next();

    // Hook it into AST.
    EObject node =
        IteratorExtensions.findFirst(mainResource.getAllContents(), Model.class::isInstance);
    ((Model) node).getReactors().add(connReactor);
    connectionReactor = connReactor;
    return connectionReactor;
  }
```

## CGenerator.accommodatePhysicalActionsIfPresent (lines 342-364): after the transformations, threads only

```java
  public void accommodatePhysicalActionsIfPresent() {
    // If there are any physical actions, ensure the threaded engine is used and that
    // keepalive is set to true, unless the user has explicitly set it to false.
    for (Resource resource : GeneratorUtils.getResources(reactors)) {
      for (Action action : ASTUtils.allElementsOfClass(resource, Action.class)) {
        if (ActionOrigin.PHYSICAL.equals(action.getOrigin())) {
          // If the unthreaded runtime is not requested by the user, use the threaded runtime
          // instead
          // because it is the only one currently capable of handling asynchronous events.
          var singleThreaded = SingleThreadedProperty.INSTANCE;
          if (!targetConfig.isSet(singleThreaded) && targetConfig.get(singleThreaded)) {
            singleThreaded.override(targetConfig, true);
            String message =
                "Using the threaded C runtime to allow for asynchronous handling of physical action"
                    + " "
                    + action.getName();
            messageReporter.at(action).warning(message);
            return;
          }
        }
      }
    }
  }
```

It is called from `setUpGeneralParameters` (line 2156), after `GeneratorBase.doGenerate` applied
the transformations.

## test/C/src/enclave/PhysicalEnclavedConnection.lf (target block)

```lf
target C {
  timeout: 1 s
}
```

No `keepalive`. The sink fails only if `in` arrives before its 1 ms timer.
