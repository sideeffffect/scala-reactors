# Embedded Reactor APIs (Reactors Without a Code Generator)

> Sources: lf-lang/reactor-cpp (2026-01-23); lf-lang/reactor-ts (2026-10-15); lf-lang/reactor-rs (2025-06-10); lf-lang/reactor-uc (2026-11-30); xronos-inc/xronos (2026-12-01)
> Raw: [reactor-cpp](../../raw/runtimes/reactor-cpp-source-excerpts.md); [reactor-ts](../../raw/runtimes/reactor-ts-source-excerpts.md); [reactor-rs](../../raw/runtimes/reactor-rs-source-excerpts.md); [reactor-uc](../../raw/runtimes/reactor-uc-source-excerpts.md); [Xronos SDK](../../raw/runtimes/xronos-sdk-source-excerpts.md)

## Overview

Several reactor runtimes can be used as plain libraries. Each one solves the same problem: the
runtime must know, before execution, which ports and actions each reaction reads (triggers,
sources) and writes (effects). Without a code generator, the program must declare this in code.
This article compares five ways to do it. It is input for the Scala design in
[Scala Design Options](../project/scala-design-options.md).

## Common shape

All embedded APIs have the same phases:

1. Construction: create reactor objects and their elements (ports, actions, timers).
2. Assembly: declare, per reaction, triggers / sources / effects; connect ports.
3. Validation: build the precedence graph, check for cycles, assign levels.
4. Execution: the runtime calls reaction bodies; bodies read and write only declared elements.

The APIs differ in how step 2 is expressed and whether step 4 is checked by the type system.

## reactor-cpp: imperative declaration in `assemble()`

```cpp
class Counter : public Reactor {
  Reaction r_trigger{"r_trigger", 1, this, [this]() { on_trigger(); }};
 public:
  Input<void> trigger{"trigger", this};
  Output<int> count{"count", this};
  void assemble() override {
    r_trigger.declare_trigger(&trigger);
    r_trigger.declare_antidependency(&count);   // effect
  }
  void on_trigger() { count.set(++value_); }
};
int main() {
  Environment env{4};                       // 4 workers
  Counter c{"c1", &env}; Printer p{"p1", &env};
  env.draw_connection(c.count, p.value, ConnectionProperties{});
  env.assemble();
  env.startup().join();
}
```

- Declarations and bodies are separate. Nothing stops the body from setting an undeclared
  port. Mismatch is not detected.

## Xronos SDK (C++): a reaction is a class whose fields are its declarations

The Xronos SDK forks reactor-cpp. A reaction is a nested class. Its member fields are typed
handles: `Trigger<T>`, `PortEffect<T>`, `ProgrammableTimerEffect<T>`. Constructing a handle
registers the dependency. The `handler()` can only reach the outside world through these
handles (by convention; C++ cannot forbid `self()` access).

```cpp
class CountReaction : public sdk::Reaction<Counter> {
  Trigger<void> startup_trigger{self().startup(), context()};
  Trigger<std::uint64_t> count_trigger{self().count_, context()};
  PortEffect<std::uint64_t> output_effect{self().output_, context()};
  ProgrammableTimerEffect<std::uint64_t> count_effect{self().count_, context()};
  void handler() final {
    auto n = startup_trigger.is_present() ? 1UL : *count_trigger.get() + 1;
    output_effect.set(n);
    count_effect.schedule(n, 1s);
  }
};
void assemble() final { add_reaction<CountReaction>("on_count"); }
```

## Xronos SDK (Python): declaration function returns the body closure

```python
class Hello(xronos.Reactor):
    hello = xronos.OutputPortDeclaration[str]()
    @xronos.reaction
    def on_startup(self, ctx: xronos.ReactionContext) -> Callable[[], None]:
        _ = ctx.add_trigger(self.startup)
        hello_effect = ctx.add_effect(self.hello)
        return lambda: hello_effect.set("Hello, World!")
```

- The decorated method runs once at assembly. `ctx.add_trigger` and `ctx.add_effect` register
  dependencies and return typed handles (`Trigger[T]`, `PortEffect[T]`). The returned closure
  is the body. It captures only the handles, so the closure's free variables are its declared
  dependencies.
- This is the cleanest "declare then run" split. A Scala version can return the body from a
  builder, and capture checking could prove the body captures nothing else. (Conjecture.)
- Xronos renames LF concepts: `ProgrammableTimer` = logical action, `PhysicalEvent` =
  physical action, `PeriodicTimer` = timer. Elements are declared as class attributes with
  `__set_name__` descriptors.

## reactor-ts: trigger list plus typed argument tuple

```ts
this.addReaction(
  [this.startup, this.next],
  [this.schedulable(this.next), this.until, this.writable(this.value)],
  function (this, next, until, value) { /* next: Sched<number>, value: WritablePort<number> */ });
```

- The argument tuple determines the body's parameter types. Write access needs
  `writable(port)`, scheduling needs `schedulable(action)`. The compiler checks the body.
- The body can still reach `this.value` through the closure, which would bypass the check.

## reactor-rs: generated adapter passes borrowed ports

```rust
fn react_0(&mut self, ctx: &mut ReactionCtx, receive: &Port<u32>, send: &mut Port<u32>) {
    self.count += 1;
    ctx.set(send, ctx.get(receive).unwrap());
}
```

- Shared borrow = read, mutable borrow = write. The borrow checker enforces the declaration.
- Assembly (`declare_triggers`, `effects_port`, `bind_ports`) is verbose; it is meant to be
  generated, and the README says not to use the crate directly.

## reactor-uc: C macros

Hand-written programs use `LF_DEFINE_REACTION_BODY`, `LF_INITIALIZE_TIMER`,
`LF_TIMER_REGISTER_EFFECT`, `LF_ENTRY_POINT` and similar macros. Sizes are macro arguments, so
all memory is static. Example in [reactor-uc Runtime](reactor-uc-runtime.md).

## Comparison

| API | Declaration style | Body checked against declaration | Parallel | Mutations |
|-----|------------------|----------------------------------|----------|-----------|
| reactor-cpp | calls in `assemble()` | no | yes (levels) | no (branches only) |
| Xronos C++ | typed handle fields of a reaction class | partly (handles typed; `self()` open) | yes | not public |
| Xronos Python | `ctx.add_*` returns handles; body is returned closure | by closure capture (convention) | GIL-bound (assumption) | no |
| reactor-ts | trigger array + typed argument tuple | yes for arguments; closure can escape | no (JS) | yes (`addMutation`) |
| reactor-rs | generated adapter; borrowed ports | yes (borrow checker) | optional (rayon) | no |
| reactor-uc | C macros | no | no | no |

## Lessons for a Scala 3 library (own conclusions)

- Prefer "handles returned by declaration": declaring an effect returns the only value that can
  write the port. Then the type system enforces the declaration for free.
- Keep phases explicit: a builder phase that yields an immutable graph, then a run phase.
- The body should be a function of handles, not a method on a mutable reactor, so it can be
  pure (`F[Unit]`) and testable.
- Levels can be computed at assembly time in Scala (no compiler plugin needed), as reactor-cpp
  does at assembly and reactor-uc at startup.

## See Also

- [Reactor Runtimes Overview](reactor-runtimes.md)
- [reactor-cpp Runtime](reactor-cpp-runtime.md)
- [reactor-ts Runtime](reactor-ts-runtime.md)
- [reactor-rs Runtime](reactor-rs-runtime.md)
- [Scala 3 Features for a Reactor DSL](../scala/scala3-features-for-reactor-dsl.md)
- [Scala Design Options](../project/scala-design-options.md)
