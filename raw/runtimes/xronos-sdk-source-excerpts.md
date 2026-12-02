# Xronos SDK (library-embedded reactors, fork of reactor-cpp): source excerpts

> Source: https://github.com/xronos-inc/xronos (commit f1c9afa1ef43aeb3503c6285ea7534b4960d74e7)
> Collected: 2026-12-02
> Published: Unknown (repository HEAD as of 2026-12-01)

Verbatim excerpts. C++ comments and blank lines are removed with `g++ -fpreprocessed -E`; Python files keep comments. License: BSD-3-Clause.

## README.md (verbatim, first 110 lines)

# Xronos

[![GitHub Release](https://img.shields.io/github/v/release/xronos-inc/xronos?logo=GitHub)](https://github.com/xronos-inc/xronos/releases/latest)
[![PyPI - Version](https://img.shields.io/pypi/v/xronos?logo=Python&logoColor=silver)](https://pypi.org/project/xronos/)
[![GitHub License](https://img.shields.io/github/license/xronos-inc/xronos)](https://github.com/xronos-inc/xronos/blob/main/LICENSE)
[![PyPI - Python Version](https://img.shields.io/pypi/pyversions/xronos?logo=Python&logoColor=silver)](https://pypi.org/project/xronos/)
[![Docs](https://img.shields.io/badge/docs-blue?logo=Read%20the%20Docs&logoColor=white)](https://docs.xronos.com/)
[![Discord](https://img.shields.io/discord/1431403540475285578?logo=discord&logoColor=white)](https://discord.gg/Azvua4wBNp)

Xronos is the engine for automotive and robotics autonomy. You write
components in Python or C++ against an open SDK, and Xronos executes them so
that every run is repeatable and its behavior reproducible.

Applications are built from reactive components called reactors, which exchange
timestamped messages through connected ports. Execution is purely event-driven,
and the runtime processes events in timestamp order, using the port connections
as data dependencies to determine execution order within each timestamp. The
result is a deterministic application: given the same inputs, it behaves the
same on every run.

This repository contains the Python SDK, the C++ SDK, and example applications.

## Features

- **Repeatable runs.** Running an application again with the same inputs
  reproduces its outputs, so failures can be reproduced and tests give the
  same result every time.
- **Python and C++.** Both SDKs share the same programming model: reactors,
  ports, connections, reactions, timers, and physical events.
- **Trace view.** The [Xronos Dashboard](https://docs.xronos.com/dashboard.html)
  shows every reaction handler invocation of an application in a trace view.
- **Diagrams from code.** The
  [Xronos VS Code Extension](https://marketplace.visualstudio.com/items?itemName=xronos.xronos)
  renders the reactors and connections of an application as a diagram.
- **Robotics integration.** The examples connect Xronos to ROS 2, NVIDIA Isaac
  Sim, and Webots.

## Quick start

### Python

```shell
python -m venv .venv
source .venv/bin/activate
pip install xronos
```

The Python SDK requires Python 3.11 or later and a
[manylinux_2_39](https://github.com/mayeut/pep600_compliance?tab=readme-ov-file#distro-compatibility)
compliant Linux distribution. We recommend Ubuntu 24.04 or newer.

Save this as `hello.py`:

```python
import xronos

class Hello(xronos.Reactor):
    @xronos.reaction
    def hello(self, ctx):
        ctx.add_trigger(self.startup)
        return lambda: print("Hello, World!")

def main():
    env = xronos.Environment()
    env.create_reactor("hello", Hello)
    env.execute()

if __name__ == "__main__":
    main()
```

Run it:

```console
$ python hello.py
Hello, World!
```

The [Python Getting Started guide](https://docs.xronos.com/python_sdk/getting_started.html)
explains each part of this example.

### C++

CMake integrates the C++ SDK with `FetchContent`, either as pre-built binaries
on compatible platforms or by building it from source. It requires a POSIX
operating system, a C++20 compiler (GCC 12 or later, Clang 16 or later with
libstdc++, or Clang 20 or later with libc++), and CMake 3.28 or later. The
[C++ Getting Started guide](https://docs.xronos.com/cpp_sdk/getting_started.html)
walks through a Hello World application and its `CMakeLists.txt`. The
[installation guide](https://docs.xronos.com/cpp_sdk/reference_guide/installation.html)
describes the other installation options, including a .deb package and a
Docker image.

## Examples

Python:

- [`examples/hello-ros2-comparison`](./examples/hello-ros2-comparison):
  the same "Hello, World!" application in Xronos and in ROS 2. The ROS 2
  version must coordinate the startup order of its nodes; the Xronos version
  needs no coordination.
- [`examples/isaac`](./examples/isaac): a Franka robot arm in NVIDIA Isaac Sim
  that picks up cubes and stacks them, controlled by reactors.
- [`examples/webots`](./examples/webots): software-in-the-loop simulation in
  Webots. A Xronos application replaces the C controller of the Universal Robots
  can-grasping demo.
- [`examples/YOLO`](./examples/YOLO): an object detection pipeline with
  YOLOv11.

C++:

## cpp-sdk/examples/hello_world.cc

```cpp
namespace sdk = xronos::sdk;
class HelloWorld : public sdk::Reactor {
  using sdk::Reactor::Reactor;
  class HelloWorldReaction : public sdk::Reaction<HelloWorld> {
    using sdk::Reaction<HelloWorld>::Reaction;
    Trigger<void> startup_trigger{self().startup(), context()};
    void handler() final { std::cout << "Hello, World!\n"; }
  };
  void assemble() final { add_reaction<HelloWorldReaction>("hello"); }
};
auto main() -> int {
  sdk::Environment env{};
  HelloWorld hello_world{"hello_world", env.context()};
  env.execute();
  return 0;
}
```

## cpp-sdk/examples/counter.cc

```cpp
namespace sdk = xronos::sdk;
using namespace std::literals::chrono_literals;
class Counter : public sdk::Reactor {
public:
  using sdk::Reactor::Reactor;
  [[nodiscard]] auto output() const -> const auto& { return output_; }
private:
  sdk::ProgrammableTimer<std::uint64_t> count_{"count", context()};
  sdk::OutputPort<std::uint64_t> output_{"output", context()};
  class CountReaction : public sdk::Reaction<Counter> {
    using sdk::Reaction<Counter>::Reaction;
    Trigger<void> startup_trigger{self().startup(), context()};
    Trigger<std::uint64_t> count_trigger{self().count_, context()};
    PortEffect<std::uint64_t> output_effect{self().output_, context()};
    ProgrammableTimerEffect<std::uint64_t> count_effect{self().count_, context()};
    void handler() final {
      std::uint64_t count = startup_trigger.is_present() ? 1UL : *count_trigger.get() + 1;
      output_effect.set(count);
      count_effect.schedule(count, 1s);
    }
  };
  void assemble() final { add_reaction<CountReaction>("on_count"); }
};
template <class T> class Printer : public sdk::Reactor {
public:
  using sdk::Reactor::Reactor;
  [[nodiscard]] auto input() const -> const auto& { return input_; }
private:
  sdk::InputPort<std::uint64_t> input_{"input", context()};
  class PrintReaction : public sdk::Reaction<Printer<T>> {
    using sdk::Reaction<Printer<T>>::Reaction;
    sdk::BaseReaction::Trigger<T> input_trigger{this->self().input_, this->context()};
    void handler() final { std::cout << "Received: " << *input_trigger.get() << '\n'; }
  };
  void assemble() final { add_reaction<PrintReaction>("print"); }
};
auto main() -> int {
  sdk::Environment env{};
  Counter counter{"counter", env.context()};
  Printer<std::uint64_t> printer{"printer", env.context()};
  env.connect(counter.output(), printer.input());
  env.execute();
  return 0;
}
```

## cpp-sdk/examples/timers.cc

```cpp
namespace sdk = xronos::sdk;
using namespace std::literals::chrono_literals;
class Timers : public sdk::Reactor {
  using sdk::Reactor::Reactor;
  sdk::PeriodicTimer timer1_{"timer1", context(), 1s};
  sdk::PeriodicTimer timer2_{"timer2", context(), 1s, 500ms};
  class OnTimerReaction : public sdk::Reaction<Timers> {
    using sdk::Reaction<Timers>::Reaction;
    Trigger<void> timer1_trigger{self().timer1_, context()};
    Trigger<void> timer2_trigger{self().timer2_, context()};
    void handler() final {
      if (timer1_trigger.is_present()) {
        std::cout << "timer1 triggered\n";
      }
      if (timer2_trigger.is_present()) {
        std::cout << "timer2 triggered\n";
      }
    }
  };
  void assemble() final { add_reaction<OnTimerReaction>("on_timer"); }
};
auto main() -> int {
  sdk::Environment env{};
  Timers timers{"timers", env.context()};
  env.execute();
  return 0;
}
```

## examples/hello-ros2-comparison/xronos/hello.py

```python
# SPDX-FileCopyrightText: Copyright (c) Xronos Inc.
# SPDX-License-Identifier: BSD-3-Clause
from collections.abc import Callable
import xronos
class Hello(xronos.Reactor):
    hello = xronos.OutputPortDeclaration[str]()
    @xronos.reaction
    def on_startup(self, ctx: xronos.ReactionContext) -> Callable[[], None]:
        _ = ctx.add_trigger(self.startup)
        hello_effect = ctx.add_effect(self.hello)
        return lambda: hello_effect.set("Hello, World!")
class Printer(xronos.Reactor):
    hello = xronos.InputPortDeclaration[str]()
    @xronos.reaction
    def on_hello(self, ctx: xronos.ReactionContext) -> Callable[[], None]:
        hello_trigger = ctx.add_trigger(self.hello)
        return lambda: print(hello_trigger.get())
def main() -> None:
    env = xronos.Environment()
    hello = env.create_reactor("hello", Hello)
    printer = env.create_reactor("printer", Printer)
    env.connect(hello.hello, printer.hello)
    env.execute()
if __name__ == "__main__":
    main()
```

## python-sdk/src/xronos/_core.py (lines 1157-1780: Trigger, PortEffect, ReactionContext, reaction decorator)

```python
class AbsentError(Exception):
    """Indicates an attempt to read a value that is absent.
    See :meth:`Trigger.get`.
    """
class Trigger(Generic[T]):
    """A reaction's trigger, declared on an event source.
    Through it the handler tests whether an event is present and reads its
    value.
    This class is not intended to be instantiated directly. Use
    :meth:`~xronos.ReactionContext.add_trigger` instead.
    """
    def __init__(self, sdk_trigger: sdk.Trigger | sdk.VoidTrigger) -> None:
        self.__sdk_trigger = sdk_trigger
    def is_present(self) -> bool:
        """Check if an event is currently present."""
        return self.__sdk_trigger.is_present()
    def get(self) -> T:
        """Get the value of a currently present event.
        Raises:
            AbsentError: If called and :meth:`is_present` returns ``False``.
        """
        if not self.is_present():
            raise AbsentError(
                "Tried to read a value from an element, but there is no present event."
            )
        if isinstance(self.__sdk_trigger, sdk.Trigger):
            return cast(T, self.__sdk_trigger.get())
        return cast(T, None)
class PortEffect(Generic[T]):
    """A reaction's effect on an :class:`InputPort` or :class:`OutputPort`.
    Through it the handler sets the port's value, sending a message to
    connected ports.
    This class is not intended to be instantiated directly. Use
    :meth:`~xronos.ReactionContext.add_effect` instead.
    Type Args:
        T: The value type associated with the port.
    """
    def __init__(self, sdk_effect: sdk.PortEffect) -> None:
        self.__sdk_effect = sdk_effect
    def set(self, value: T) -> None:
        """Write a value to the port sending a message to connected ports.
        May be called multiple times, but at most one value is sent to
        connected ports. When called repeatedly at a given timestamp, the
        previous value is overwritten.
        Args:
            value: The value to be written to the referenced port.
        Raises:
            ValidationError: If called before execution has started.
        """
        self.__sdk_effect.set(value)
    def is_present(self) -> bool:
        """Check if an event is currently present."""
        return self.__sdk_effect.is_present()
    def get(self) -> T:
        """Get a previously set value.
        Returns:
            The current value if an event is present.
        Raises:
            AbsentError: If called and :meth:`is_present` returns ``False``.
        """
        if not self.is_present():
            raise AbsentError(
                "Tried to read a value from an element, but there is no present event."
            )
        return cast(T, self.__sdk_effect.get())
class ProgrammableTimerEffect(Generic[T]):
    """A reaction's effect on a :class:`ProgrammableTimer`.
    Through it the handler schedules events.
    This class is not intended to be instantiated directly. Use
    :meth:`~xronos.ReactionContext.add_effect` instead.
    Type Args:
        T: The value type associated with the programmable timer.
    """
    def __init__(self, sdk_effect: sdk.ProgrammableTimerEffect) -> None:
        self.__sdk_effect = sdk_effect
    def schedule(
        self, value: T, delay: datetime.timedelta = datetime.timedelta(0)
    ) -> None:
        """Schedule a future event.
        The timer emits the event at the current time plus ``delay``.
        Args:
            value: The value to be associated with the event.
            delay: The delay from the current time to the event's timestamp.
        Raises:
            ValidationError: If called before execution has started.
        """
        _check_type(
            delay,
            datetime.timedelta,
            param="delay",
            func="ProgrammableTimerEffect.schedule",
        )
        self.__sdk_effect.schedule(value, delay)
class MetricEffect:
    """A reaction's effect on a :class:`Metric`.
    Through it the handler records values.
    This class is not intended to be instantiated directly. Use
    :meth:`~xronos.ReactionContext.add_effect` instead.
    """
    def __init__(self, sdk_metric: sdk.MetricEffect) -> None:
        self.__sdk_metric = sdk_metric
    def record(self, value: int | float) -> None:
        """Record a value at the current timestamp.
        Args:
            value: The value to be recorded.
        Raises:
            ValidationError: If called before execution has started.
        """
        _check_type(value, (int, float), param="value", func="MetricEffect.record")
        self.__sdk_metric.record(value)
class ShutdownEffect:
    """A reaction's effect on :class:`Shutdown`.
    Through it the handler requests that the application stop.
    This class is not intended to be instantiated directly. Use
    :meth:`~xronos.ReactionContext.add_effect` instead.
    """
    def __init__(self, sdk_shutdown: sdk.ShutdownEffect) -> None:
        self.__sdk_shutdown = sdk_shutdown
    def trigger_shutdown(self) -> None:
        """Terminate the currently running application.
        Terminates a running application at the next convenience. After completing all
        currently active reactions, shutdown emits its event in every reactor. Once
        all reactions triggered by shutdown are processed, the application
        terminates.
        Raises:
            ValidationError: If called before execution has started.
        """
        self.__sdk_shutdown.trigger_shutdown()
class ReactionContext:
    """A reaction's context, through which it declares its triggers and effects.
    An instance is passed automatically to any method decorated with
    :deco:`reaction` or :deco:`reaction_with_deadline`. It also carries the
    reaction-scoped timing API.
    The reaction handler may capture the context object in its closure to access
    the timing API during execution.
    .. note::
        The timing attributes are only meaningful while the reaction handler
        executes. They remain accessible during the reaction declaration, but
        there they return defined placeholders that must not be relied upon.
    """
    def __init__(self, sdk_reaction: sdk.Reaction) -> None:
        self.__context = sdk_reaction.context()
        self.__sdk_reaction = sdk_reaction
    def add_trigger(self, event_source: EventSource[T]) -> Trigger[T]:
        """Declare a reaction trigger.
        The reaction handler is invoked once per timestamp at which any of the
        reaction's triggers emits an event.
        Args:
            event_source: The event source to declare as the reaction trigger.
        Returns:
            A new trigger object that can be used by the reaction handler to
            check presence and read values.
        """
        _check_type(
            event_source,
            EventSource,
            param="event_source",
            func="ReactionContext.add_trigger",
        )
        sdk_element = event_source._get_sdk_instance(sdk.Element)
        if isinstance(sdk_element, sdk.PeriodicTimer | sdk.Startup | sdk.Shutdown):
            sdk_trigger = sdk.VoidTrigger(sdk_element, self.__context)
        else:
            # Every concrete event source wraps one of these SDK types.
            assert isinstance(
                sdk_element,
                sdk.InputPort
                | sdk.OutputPort
                | sdk.PhysicalEvent
                | sdk.ProgrammableTimer,
            )
            sdk_trigger = sdk.Trigger(sdk_element, self.__context)
        return Trigger(sdk_trigger)
    @overload
    def add_effect(self, target: InputPort[T] | OutputPort[T]) -> PortEffect[T]: ...
    @overload
    def add_effect(
        self, target: ProgrammableTimer[T]
    ) -> ProgrammableTimerEffect[T]: ...
    @overload
    def add_effect(self, target: Metric) -> MetricEffect: ...
    @overload
    def add_effect(self, target: Shutdown) -> ShutdownEffect: ...
    def add_effect(
        self,
        target: InputPort[T] | OutputPort[T] | ProgrammableTimer[T] | Metric | Shutdown,
    ) -> PortEffect[T] | ProgrammableTimerEffect[T] | MetricEffect | ShutdownEffect:
        """Declare a reaction effect.
        An effect lets the reaction handler produce events or values on the
        element: a port to set, a programmable timer to schedule, a metric to
        record, or shutdown to request. Declaring an effect alone never invokes
        the handler.
        Args:
            target: The element to declare as the reaction effect.
        Returns:
            A new effect object that can be used by the reaction handler to
            write to ports or schedule events.
        """
        if isinstance(target, InputPort | OutputPort):
            return PortEffect(sdk.PortEffect(_sdk_port(target), self.__context))
        if isinstance(target, ProgrammableTimer):
            sdk_timer = target._get_sdk_instance(sdk.ProgrammableTimer)
            return ProgrammableTimerEffect(
                sdk.ProgrammableTimerEffect(sdk_timer, self.__context)
            )
        if isinstance(target, Metric):
            sdk_metric = target._get_sdk_instance(sdk.Metric)
            return MetricEffect(sdk.MetricEffect(sdk_metric, self.__context))
        if isinstance(target, Shutdown):  # type: ignore [reportUnnecessaryIsInstance]
            sdk_shutdown = target._get_sdk_instance(sdk.Shutdown)
            return ShutdownEffect(sdk.ShutdownEffect(sdk_shutdown, self.__context))
        raise _type_error(
            "The argument 'target' to ReactionContext.add_effect()",
            (InputPort, OutputPort, ProgrammableTimer, Metric, Shutdown),
            target,
        )
    @property
    def current_time(self) -> datetime.datetime:
        """The current time as provided by the internal clock (read-only).
        This does not read wall-clock time. The Xronos runtime uses an internal
        clock to control how an application advances, and the current time is
        the reading of that clock, equal to the timestamp of the triggering
        events. The internal clock does not advance while a reaction handler
        executes, so this value does not change while the handler runs: any two
        reads within the same handler return the same value.
        This is a reaction-scoped accessor and is only meaningful while the
        reaction handler executes; values read outside a handler must not be
        relied upon.
        If the application is not yet executing (for example, when accessed during
        reaction declaration), this returns a default value: the epoch.
        """
        return self.__sdk_reaction.current_time()
    @property
    def lag(self) -> datetime.timedelta:
        """The current lag (read-only).
        The lag is the difference between wall-clock time and the current time
        (wall-clock now minus :attr:`current_time`). It relates the internal
        clock to the advancing wall clock and therefore changes while the
        handler runs: the current time does not advance, but the wall clock
        does, so the lag measures how far the wall clock has run ahead of the
        internal clock. It shows how far the execution of reactions lags
        behind the events it processes.
        This is a reaction-scoped accessor and is only meaningful while the
        reaction handler executes; values read outside a handler must not be
        relied upon.
        If the application is not yet executing (for example, when accessed during
        reaction declaration), this returns a default value: zero.
        """
        return self.__sdk_reaction.lag()
    @property
    def elapsed_time(self) -> datetime.timedelta:
        """How far the internal clock has advanced since startup (read-only).
        This is the difference between :attr:`current_time` and the timestamp
        of the startup events. It is measured on the internal clock and does not
        depend on wall-clock time. Like :attr:`current_time`, it does
        not change while the handler runs.
        This is a reaction-scoped accessor and is only meaningful while the
        reaction handler executes; values read outside a handler must not be
        relied upon.
        If the application is not yet executing (for example, when accessed during
        reaction declaration), this returns a default value: zero.
        """
        return self.__sdk_reaction.elapsed_time()
    @property
    def deadline(self) -> datetime.datetime | None:
        """The deadline for the current handler invocation (read-only).
        If the reaction was declared with a deadline duration ``D`` (see
        :deco:`reaction_with_deadline`), this returns the wall-clock instant by
        which the handler must complete, equal to :attr:`current_time` + ``D``.
        It is therefore anchored to :attr:`current_time` and stays fixed for the
        duration of the handler. The handler meets its deadline if it completes
        before the wall clock reaches this instant.
        This is a reaction-scoped accessor and is only meaningful while the
        reaction handler executes; values read outside a handler must not be
        relied upon.
        If no deadline was declared, or if the application is not yet executing
        (for example, when accessed during reaction declaration), this is
        ``None``.
        """
        return self.__sdk_reaction.deadline()
    @property
    def slack(self) -> datetime.timedelta:
        """The remaining slack before the deadline (read-only).
        This is the remaining wall-clock duration before the deadline (the
        :attr:`deadline` minus wall-clock now). Equivalently, for a declared
        deadline duration ``D`` it is ``D`` minus :attr:`lag`: the lag and the
        slack always sum to ``D``, so as the lag grows during the handler the
        slack shrinks by the same amount. The slack denotes how much further the
        :attr:`lag` may grow before the deadline is missed. A negative value
        means the deadline has already been missed: the wall clock has passed
        the deadline.
        This is a reaction-scoped accessor and is only meaningful while the
        reaction handler executes; values read outside a handler must not be
        relied upon.
        If no deadline was declared, or if the application is not executing (for
        example, when accessed during reaction declaration),
        :attr:`datetime.timedelta.max` is returned.
        """
        return self.__sdk_reaction.slack()
    @property
    def is_before_deadline(self) -> bool:
        """Whether the handler is still within its deadline (read-only).
        This is a reaction-scoped accessor and is only meaningful while the
        reaction handler executes; values read outside a handler must not be
        relied upon.
        Returns ``True`` while the wall clock has not yet reached the deadline
        (the :attr:`slack` is positive), and ``False`` once the deadline has
        been missed. If no deadline was declared, this is always ``True``.
        """
        return self.__sdk_reaction.is_before_deadline()
class Reaction(Element):
    def __init__(
        self,
        sdk_instance: sdk.Reaction,
        declaration: Callable[[], Callable[[], None]],
        source_location: sdk.SourceLocation,
    ) -> None:
        super().__init__(sdk_instance)
        self.__declaration = declaration
        self.__source_location = source_location
    def _assemble(self):
        sdk_reaction = self._get_sdk_instance(sdk.Reaction)
        handler = self.__declaration()
        if error_message := self.__check_handler_signature(sdk_reaction, handler):
            raise InvalidReactionHandler(
                f"{self.__source_location.file_}:{self.__source_location.start_line}: "
                f"{error_message}"
            )
        sdk_reaction.set_handler(handler)
    @staticmethod
    def __check_handler_signature(
        sdk_reaction: sdk.Reaction, handler: object
    ) -> str | None:
        if handler is None:
            return (
                f"Reaction {sdk_reaction.fqn} has no reaction handler. "
                "Did you forget to return a handler from the reaction declaration?"
            )
        if not callable(handler):
            return (
                f"The reaction handler returned for reaction {sdk_reaction.fqn} "
                "is not callable."
            )
        try:
            signature = inspect.signature(handler)
        except (TypeError, ValueError):
            # An error during inspection can have many reasons, including that
            # the object is a bound C/C++ function. Since we cannot inspect
            # without a valid signature, we will just assume that the handler
            # is valid.
            return None
        # Check that, if there are keyword or positional arguments, they have a
        # default value.
        for parameter in signature.parameters.values():
            if (
                parameter.kind
                in (
                    parameter.POSITIONAL_ONLY,
                    parameter.POSITIONAL_OR_KEYWORD,
                    parameter.KEYWORD_ONLY,
                )
                and parameter.default is parameter.empty
            ):
                kind = (
                    "keyword"
                    if parameter.kind == parameter.KEYWORD_ONLY
                    else "positional"
                )
                return (
                    "Reaction handlers must be callable without arguments, "
                    f"but the handler for reaction {sdk_reaction.fqn} requires "
                    f"the {kind} argument {parameter.name}."
                )
        # Returning None means no errors
        return None
    def __call__(self) -> None:
        raise RuntimeError("Reactions may not be called directly")
class ReactionDeclaration(ElementDeclaration[Reaction], Generic[R_co]):
    """A declaration for a reaction.
    This is an implementation of the Python descriptor protocol. It is used
    to manage the declaration and instantiation of reactions. The complete
    protocol is split between this class and the `Reactor` base class.
    Reaction declarations are instantiated when the `@reaction` decorator is
    used (see :deco:`reaction`). The annotated function is expected to
    accept a reactor instance and a :class:`ReactionContext` as arguments
    and to return a reaction handler. The function is expected to use the
    given reaction context to declare the reaction's causal interface.
    Args:
        declaration: A callable that accepts a reactor and a reaction
            context as arguments and returns a reaction handler. The
            callable is responsible for declaring the reaction's triggers and
            effects using the provided reaction context.
        source_location: source location to be associated with the reaction
        deadline: An optional relative deadline for the reaction (see
            :deco:`reaction`).
    """
    def __init__(
        self,
        declaration: Callable[[R, ReactionContext], Callable[[], None]],
        source_location: sdk.SourceLocation,
        deadline: datetime.timedelta | None = None,
    ):
        def initialize(name: str, reactor: Reactor) -> Reaction:
            return reactor._add_reaction(
                name,
                lambda sdk_reaction: declaration(
                    cast(R, reactor), ReactionContext(sdk_reaction)
                ),
                source_location,
                deadline,
            )
        super().__init__(initialize, None)
    def __call__(self) -> None:
        raise RuntimeError("Reactions may not be called directly")
def _check_reaction_declaration(declaration: object) -> None:
    """Check that a declaration is usable as a reaction, or raise `TypeError`."""
    if isinstance(declaration, (staticmethod, classmethod)):
        raise TypeError("@reaction cannot be applied to a staticmethod or classmethod.")
    if not callable(declaration):
        raise TypeError("A reaction declaration must be callable.")
    try:
        signature = inspect.signature(declaration)
    except (TypeError, ValueError):
        # An error during inspection can have many reasons, including that
        # the object is a bound C/C++ function. Since we cannot inspect
        # without a valid signature, we will just assume that the declaration
        # is valid.
        return
    try:
        signature.bind(object(), object())
    except TypeError:
        raise TypeError(
            "A reaction declaration must accept exactly two positional "
            "arguments: self and a ReactionContext."
        ) from None
def _make_reaction_declaration(
    declaration: Callable[[R, ReactionContext], Callable[[], None]],
    source_location: sdk.SourceLocation,
    deadline: datetime.timedelta | None,
) -> ReactionDeclaration[R]:
    _check_reaction_declaration(declaration)
    return ReactionDeclaration[R](declaration, source_location, deadline)
def reaction(
    declaration: Callable[[R, ReactionContext], Callable[[], None]],
) -> ReactionDeclaration[R]:
    """Decorator that is used to declare reactions.
    Args:
        declaration: The decorated method. Must accept a
            :class:`~xronos.ReactionContext` as its first argument and return
            a reaction handler. Failing to return a handler will result in an
            exception when the reactor containing the reaction is initialized.
    To declare a reaction with a deadline, use :deco:`reaction_with_deadline`
    instead.
    """
    return _make_reaction_declaration(declaration, get_source_location(), None)
def reaction_with_deadline(
    *,
    deadline: datetime.timedelta,
) -> Callable[
    [Callable[[R, ReactionContext], Callable[[], None]]], ReactionDeclaration[R]
]:
    """Decorator that is used to declare reactions with a deadline.
    Args:
        deadline: A deadline relative to the current time of the triggering
            event. The deadline is missed if the handler does not complete
            within this duration.
    Raises:
        ValueError: If ``deadline`` is negative.
    To declare a reaction without a deadline, use :deco:`reaction` instead. The
    decorated method has the same requirements as for :deco:`reaction`.
    """
    _check_type(
        deadline, datetime.timedelta, param="deadline", func="reaction_with_deadline"
    )
    if deadline < datetime.timedelta(0):
        raise ValueError("A reaction deadline may not be negative.")
    source_location = get_source_location()
    def decorator(
        declaration: Callable[[R, ReactionContext], Callable[[], None]],
    ) -> ReactionDeclaration[R]:
        return _make_reaction_declaration(declaration, source_location, deadline)
    return decorator
```
