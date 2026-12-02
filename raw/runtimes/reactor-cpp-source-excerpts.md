# reactor-cpp runtime: source excerpts (API, scheduler, examples)

> Source: https://github.com/lf-lang/reactor-cpp (commit 836f22e82193ef66101ffbf756c24395e58b083c)
> Collected: 2026-12-02
> Published: Unknown (repository HEAD as of 2026-01-23)

Verbatim excerpts. Comments and blank lines are removed with `g++ -fpreprocessed -E`; code is otherwise unchanged. License: ISC.

README note (verbatim): "This repository is currently not actively maintained and developed as the core contributors focus on other projects. Please check out the [Xronos SDK](https://github.com/xronos-inc/xronos) which uses a fork of this runtime and [reactor-uc](https://github.com/lf-lang/reactor-uc) which applies the same underlying ideas to embedded devices."

## examples/hello/main.cc

```cpp
using namespace reactor;
using namespace std::chrono_literals;
class Hello : public Reactor {
private:
  Timer timer{"timer", this, 1s, 2s};
  ShutdownTrigger sa{"terminate", this};
  Reaction r_hello{"r_hello", 1, this, [this]() { hello(); }};
  Reaction r_terminate{"r_terminate", 2, this, [this]() { terminate(); }};
public:
  explicit Hello(Environment* env)
      : Reactor("Hello", env) {}
  void assemble() override {
    r_hello.declare_trigger(&timer);
    r_terminate.declare_trigger(&sa);
  }
  static void hello() { std::cout << "Hello World!\n"; }
  static void terminate() { std::cout << "Good Bye!\n"; }
};
auto main() -> int {
  Environment env{4, false, 5s};
  Hello hello{&env};
  env.assemble();
  auto thread = env.startup();
  thread.join();
  return 0;
}
```

## examples/count/main.cc

```cpp
using namespace reactor;
using namespace std::chrono_literals;
class Count : public Reactor {
private:
  Timer timer{"timer", this};
  LogicalAction<int> counter{"counter", this};
  Reaction r_init{"r_init", 1, this, [this]() { init(); }};
  Reaction r_counter{"r_counter", 2, this, [this]() { print_count(); }};
public:
  explicit Count(Environment* env)
      : Reactor("Count", env) {}
  void assemble() override {
    r_init.declare_trigger(&timer);
    r_counter.declare_trigger(&counter);
  }
  void print_count() {
    const auto& value = *(counter.get());
    std::cout << "Count: " << value << '\n';
    counter.schedule(value + 1, 1s);
  }
  void init() {
    std::cout << "Hello World!\n";
    counter.schedule(0, 1s);
  }
};
auto main() -> int {
  Environment env{4};
  Count count{&env};
  env.assemble();
  auto thread = env.startup();
  thread.join();
  return 0;
}
```

## examples/ports/main.cc

```cpp
using namespace reactor;
using namespace std::chrono_literals;
class Trigger : public Reactor {
private:
  Timer timer;
  Reaction r_timer{"r_timer", 1, this, [this]() { on_timer(); }};
public:
  Trigger(const std::string& name, Environment* env, Duration period)
      : Reactor(name, env)
      , timer{"timer", this, period, Duration::zero()} {}
  Output<void> trigger{"trigger", this};
  void assemble() override {
    r_timer.declare_trigger(&timer);
    r_timer.declare_antidependency(&trigger);
  }
  void on_timer() { trigger.set(); }
};
class Counter : public Reactor {
private:
  int value_{0};
  Reaction r_trigger{"r_trigger", 1, this, [this]() { on_trigger(); }};
public:
  Counter(const std::string& name, Environment* env)
      : Reactor(name, env) {}
  Input<void> trigger{"trigger", this};
  Output<int> count{"count", this};
  void assemble() override {
    std::cout << "assemble Counter\n";
    r_trigger.declare_trigger(&trigger);
    r_trigger.declare_antidependency(&count);
  }
  void on_trigger() {
    value_ += 1;
    count.set(value_);
  }
};
class Printer : public Reactor {
private:
  Reaction r_value{"r_value", 1, this, [this]() { on_value(); }};
public:
  Input<int> value{"value", this};
  Input<int> forward{"forward", this};
  Printer(const std::string& name, Environment* env)
      : Reactor(name, env) {}
  void assemble() override {
    std::cout << "assemble Printer\n";
    r_value.declare_trigger(&value);
  }
  void on_value() { std::cout << this->name() << ": " << *value.get() << '\n'; }
};
class Adder : public Reactor {
private:
  Reaction r_add{"r_add", 1, this, [this]() { add(); }};
public:
  Input<int> i1{"i1", this};
  Input<int> i2{"i1", this};
  Output<int> sum{"sum", this};
  Adder(const std::string& name, Environment* env)
      : Reactor(name, env) {}
  void assemble() override {
    r_add.declare_trigger(&i1);
    r_add.declare_trigger(&i2);
    r_add.declare_antidependency(&sum);
  }
  void add() {
    if (i1.is_present() && i2.is_present()) {
      sum.set(*i1.get() + *i2.get());
      std::cout << "setting sum\n";
    }
  }
};
auto main() -> int {
  Environment env{4};
  Trigger trigger1{"t1", &env, 1s};
  Counter counter1{"c1", &env};
  Printer printer1{"p1", &env};
  env.draw_connection(trigger1.trigger, counter1.trigger, ConnectionProperties{});
  env.draw_connection(counter1.count, printer1.value, ConnectionProperties{});
  Trigger trigger2{"t2", &env, 2s};
  Counter counter2{"c2", &env};
  Printer printer2{"p2", &env};
  env.draw_connection(trigger2.trigger, counter2.trigger, ConnectionProperties{});
  env.draw_connection(counter2.count, printer2.value, ConnectionProperties{});
  Adder add{"add", &env};
  Printer p_add{"p_add", &env};
  env.draw_connection(counter1.count, add.i1, ConnectionProperties{});
  env.draw_connection(counter2.count, add.i2, ConnectionProperties{});
  env.draw_connection(add.sum, p_add.forward, ConnectionProperties{ConnectionType::Delayed, 10s, nullptr});
  env.draw_connection(p_add.forward, p_add.value, ConnectionProperties{ConnectionType::Delayed, 5s, nullptr});
  std::cout << "assemble\n";
  env.assemble();
  std::cout << "optimize\n";
  auto thread = env.startup();
  thread.join();
  return 0;
}
```

## include/reactor-cpp/reactor_element.hh

```cpp
namespace reactor {
class ReactorElement {
private:
  std::string name_{};
  std::string fqn_{};
  Reactor* container_{nullptr};
  Environment* environment_{};
  auto fqn_detail(std::stringstream& string_stream) const noexcept -> std::stringstream&;
public:
  enum class Type : std::uint8_t { Action, Port, Reaction, Reactor, Input, Output };
  ReactorElement(const std::string& name, Type type, Reactor* container);
  ReactorElement(const std::string& name, Type type, Environment* environment);
  virtual ~ReactorElement() = default;
  ReactorElement(const ReactorElement&) = delete;
  ReactorElement(ReactorElement&&) = default;
  [[nodiscard]] auto container() const noexcept -> Reactor* { return container_; }
  [[nodiscard]] auto name() const noexcept -> const std::string& { return name_; }
  [[nodiscard]] auto fqn() const noexcept -> const std::string& { return fqn_; }
  [[nodiscard]] auto environment() noexcept -> Environment* { return environment_; }
  [[nodiscard]] auto environment() const noexcept -> const Environment* { return environment_; }
  [[nodiscard]] auto is_top_level() const noexcept -> bool { return this->container() == nullptr; }
  virtual void startup() = 0;
  virtual void shutdown() = 0;
};
}
```

## include/reactor-cpp/reactor.hh

```cpp
namespace reactor {
class Reactor : public ReactorElement {
private:
  std::set<BaseAction*> actions_{};
  std::set<BasePort*> inputs_{};
  std::set<BasePort*> outputs_{};
  std::set<Reaction*> reactions_{};
  std::set<Reactor*> reactors_{};
  std::set<std::unique_ptr<BaseAction>> connections_{};
  void register_action(BaseAction* action);
  void register_input(BasePort* port);
  void register_output(BasePort* port);
  void register_reaction(Reaction* reaction);
  void register_reactor(Reactor* reactor);
public:
  Reactor(const std::string& name, Reactor* container);
  Reactor(const std::string& name, Environment* environment);
  ~Reactor() override = default;
  void register_connection(std::unique_ptr<BaseAction>&& connection);
  [[nodiscard]] auto actions() const noexcept -> const auto& { return actions_; }
  [[nodiscard]] auto inputs() const noexcept -> const auto& { return inputs_; }
  [[nodiscard]] auto outputs() const noexcept -> const auto& { return outputs_; }
  [[nodiscard]] auto reactions() const noexcept -> const auto& { return reactions_; }
  [[nodiscard]] auto reactors() const noexcept -> const auto& { return reactors_; }
  [[nodiscard]] auto number_of_connections() const noexcept -> std::size_t { return connections_.size(); }
  void startup() final;
  void shutdown() final;
  virtual void assemble() = 0;
  [[nodiscard]] static auto get_physical_time() noexcept -> TimePoint;
  [[nodiscard]] auto get_logical_time() const noexcept -> TimePoint;
  [[nodiscard]] auto get_microstep() const noexcept -> mstep_t;
  [[nodiscard]] auto get_tag() const noexcept -> Tag;
  [[nodiscard]] auto get_elapsed_logical_time() const noexcept -> Duration;
  [[nodiscard]] auto get_elapsed_physical_time() const noexcept -> Duration;
  friend ReactorElement;
};
}
```

## include/reactor-cpp/reaction.hh

```cpp
namespace reactor {
class Reaction : public ReactorElement {
private:
  std::set<BaseAction*> action_triggers_;
  std::set<BaseAction*> scheduable_actions_;
  std::set<BasePort*> port_trigger_;
  std::set<BasePort*> antidependencies_;
  std::set<BasePort*> dependencies_;
  const int priority_;
  unsigned int index_{};
  std::function<void(void)> body_{nullptr};
  Duration deadline_{Duration::zero()};
  std::function<void(void)> deadline_handler_{nullptr};
  void set_deadline_impl(Duration deadline, const std::function<void(void)>& handler);
public:
  Reaction(const std::string& name, int priority, Reactor* container, std::function<void(void)> body);
  ~Reaction() override = default;
  void declare_trigger(BaseAction* action);
  void declare_trigger(BasePort* port);
  void declare_schedulable_action(BaseAction* action);
  void declare_antidependency(BasePort* port);
  void declare_dependency(BasePort* port);
  [[nodiscard]] auto action_triggers() const noexcept -> const auto& { return action_triggers_; }
  [[nodiscard]] auto port_triggers() const noexcept -> const auto& { return port_trigger_; }
  [[maybe_unused]] [[nodiscard]] auto antidependencies() const noexcept -> const auto& { return antidependencies_; }
  [[nodiscard]] auto dependencies() const noexcept -> const auto& { return dependencies_; }
  [[maybe_unused]] [[nodiscard]] auto scheduable_actions() const noexcept -> const auto& { return scheduable_actions_; }
  [[nodiscard]] auto priority() const noexcept -> int { return priority_; }
  void startup() final {}
  void shutdown() final {}
  void trigger();
  void set_index(unsigned index);
  template <class Dur> void set_deadline(Dur deadline, const std::function<void(void)>& handler) {
    set_deadline_impl(std::chrono::duration_cast<Duration>(deadline), handler);
  }
  [[nodiscard]] auto has_deadline() const noexcept -> bool { return deadline_ != Duration::zero(); }
  [[nodiscard]] auto index() const noexcept -> unsigned int { return index_; }
};
}
```

## include/reactor-cpp/port.hh

```cpp
namespace reactor {
enum class PortType : std::uint8_t { Input, Output, Delay };
class BasePort : public ReactorElement {
private:
  BasePort* inward_binding_{nullptr};
  std::set<BasePort*> outward_bindings_{};
  PortType type_;
  std::set<Reaction*> dependencies_{};
  std::set<Reaction*> triggers_{};
  std::set<Reaction*> anti_dependencies_{};
  PortCallback set_callback_{nullptr};
  PortCallback clean_callback_{nullptr};
protected:
  bool present_{false};
  BasePort(const std::string& name, PortType type, Reactor* container)
      : ReactorElement(name, match_port_enum(type), container)
      , type_(type) {}
  void register_dependency(Reaction* reaction, bool is_trigger) noexcept;
  void register_antidependency(Reaction* reaction) noexcept;
  virtual void cleanup() = 0;
  static auto match_port_enum(PortType type) noexcept -> ReactorElement::Type {
    switch (type) {
    case PortType::Output:
      return ReactorElement::Type::Output;
    case PortType::Input:
      return ReactorElement::Type::Input;
    default:
      return ReactorElement::Type::Port;
    };
  }
  void invoke_set_callback() noexcept {
    if (set_callback_ != nullptr) {
      set_callback_(*this);
    }
  }
  void invoke_clean_callback() noexcept {
    if (clean_callback_ != nullptr) {
      clean_callback_(*this);
    }
  }
public:
  void set_inward_binding(BasePort* port) noexcept { inward_binding_ = port; }
  void add_outward_binding(BasePort* port) noexcept { outward_bindings_.insert(port); }
  virtual void instantiate_connection_to(const ConnectionProperties& properties,
                                         const std::vector<BasePort*>& downstreams) = 0;
  [[nodiscard]] auto is_input() const noexcept -> bool { return type_ == PortType::Input; }
  [[nodiscard]] auto is_output() const noexcept -> bool { return type_ == PortType::Output; }
  [[nodiscard]] auto is_present() const noexcept -> bool {
    if (has_inward_binding()) {
      return inward_binding()->is_present();
    }
    return present_;
  };
  [[nodiscard]] auto has_inward_binding() const noexcept -> bool { return inward_binding_ != nullptr; }
  [[nodiscard]] auto has_outward_bindings() const noexcept -> bool { return !outward_bindings_.empty(); }
  [[nodiscard]] auto has_dependencies() const noexcept -> bool { return !dependencies_.empty(); }
  [[nodiscard]] auto has_anti_dependencies() const noexcept -> bool { return !anti_dependencies_.empty(); }
  [[nodiscard]] auto inward_binding() const noexcept -> BasePort* { return inward_binding_; }
  [[nodiscard]] auto outward_bindings() const noexcept -> const auto& { return outward_bindings_; }
  [[nodiscard]] auto triggers() const noexcept -> const auto& { return triggers_; }
  [[nodiscard]] auto dependencies() const noexcept -> const auto& { return dependencies_; }
  [[nodiscard]] auto anti_dependencies() const noexcept -> const auto& { return anti_dependencies_; }
  [[nodiscard]] auto port_type() const noexcept -> PortType { return type_; }
  void register_set_callback(const PortCallback& callback);
  void register_clean_callback(const PortCallback& callback);
  friend class Reaction;
  friend class Scheduler;
};
template <class T> class Port : public BasePort {
private:
  ImmutableValuePtr<T> value_ptr_{nullptr};
  void cleanup() noexcept final {
    value_ptr_ = nullptr;
    present_ = false;
    invoke_clean_callback();
  }
public:
  using value_type = T;
  Port(const std::string& name, PortType type, Reactor* container)
      : BasePort(name, type, container) {}
  void instantiate_connection_to(const ConnectionProperties& properties,
                                 const std::vector<BasePort*>& downstream) override;
  [[nodiscard]] auto typed_inward_binding() const noexcept -> Port<T>*;
  [[nodiscard]] auto typed_outward_bindings() const noexcept -> const std::set<Port<T>*>&;
  virtual void set(const ImmutableValuePtr<T>& value_ptr);
  void set(MutableValuePtr<T>&& value_ptr) { set(ImmutableValuePtr<T>(std::move(value_ptr))); }
  void set(const T& value) { set(make_immutable_value<T>(value)); }
  void set(T&& value) { set(make_immutable_value<T>(std::move(value))); }
  template <typename V, typename = std::enable_if_t<std::is_same_v<V, std::nullptr_t>>> void set(V) = delete;
  void startup() final {}
  void shutdown() final {}
  auto get() const noexcept -> const ImmutableValuePtr<T>&;
};
template <> class Port<void> : public BasePort {
private:
  void cleanup() noexcept final {
    present_ = false;
    invoke_clean_callback();
  }
public:
  using value_type = void;
  Port(const std::string& name, PortType type, Reactor* container)
      : BasePort(name, type, container) {}
  void instantiate_connection_to(const ConnectionProperties& properties,
                                 const std::vector<BasePort*>& downstream) override;
  [[nodiscard]] auto typed_inward_binding() const noexcept -> Port<void>*;
  [[nodiscard]] auto typed_outward_bindings() const noexcept -> const std::set<Port<void>*>&;
  void set();
  void startup() final {}
  void shutdown() final {}
};
template <class T> class Input : public Port<T> {
public:
  Input(const std::string& name, Reactor* container)
      : Port<T>(name, PortType::Input, container) {}
  Input(Input&&) noexcept = default;
};
template <class T> class Output : public Port<T> {
public:
  Output(const std::string& name, Reactor* container)
      : Port<T>(name, PortType::Output, container) {}
  Output(Output&&) noexcept = default;
};
}
```

## include/reactor-cpp/action.hh

```cpp
namespace reactor {
class BaseAction : public ReactorElement {
private:
  std::set<Reaction*> triggers_{};
  std::set<Reaction*> schedulers_{};
  Duration min_delay_{0};
  bool logical_{true};
  bool present_{false};
protected:
  void register_trigger(Reaction* reaction);
  void register_scheduler(Reaction* reaction);
  virtual void setup() noexcept { present_ = true; }
  virtual void cleanup() noexcept { present_ = false; }
  virtual auto acquire_tag(const Tag& tag, std::unique_lock<std::mutex>& lock,
                           const std::function<bool(void)>& abort_waiting) -> bool;
  BaseAction(const std::string& name, Reactor* container, bool logical, Duration min_delay)
      : ReactorElement(name, ReactorElement::Type::Action, container)
      , min_delay_(min_delay)
      , logical_(logical) {}
  BaseAction(const std::string& name, Environment* environment, bool logical, Duration min_delay);
public:
  [[nodiscard]] auto triggers() const noexcept -> const auto& { return triggers_; }
  [[nodiscard]] auto schedulers() const noexcept -> const auto& { return schedulers_; }
  [[nodiscard]] auto is_logical() const noexcept -> bool { return logical_; }
  [[nodiscard]] auto is_physical() const noexcept -> bool { return !logical_; }
  [[nodiscard]] auto min_delay() const noexcept -> Duration { return min_delay_; }
  [[nodiscard]] auto is_present() const noexcept -> bool { return present_; }
  friend class Reaction;
  friend class Scheduler;
};
template <class T> class Action : public BaseAction {
private:
  ImmutableValuePtr<T> value_ptr_{nullptr};
  std::map<Tag, ImmutableValuePtr<T>> events_{};
  std::mutex mutex_events_{};
protected:
  void setup() noexcept override;
  void cleanup() noexcept final;
  Action(const std::string& name, Reactor* container, bool logical, Duration min_delay)
      : BaseAction(name, container, logical, min_delay) {}
  Action(const std::string& name, Environment* environment, bool logical, Duration min_delay)
      : BaseAction(name, environment, logical, min_delay) {}
public:
  Action(Action&& action) noexcept
      : BaseAction(std::move(action)) {}
  auto operator=(Action&& action) noexcept -> Action& {
    BaseAction::operator=(std::move(action));
    return *this;
  }
  Action(const Action& action) = delete;
  auto operator=(const Action& action) -> Action& = delete;
  ~Action() override = default;
  void startup() final {}
  void shutdown() final {}
  template <class Dur = Duration> void schedule(const ImmutableValuePtr<T>& value_ptr, Dur delay = Dur::zero());
  auto schedule_at(const ImmutableValuePtr<T>& value_ptr, const Tag& tag) -> bool;
  template <class Dur = Duration> void schedule(MutableValuePtr<T>&& value_ptr, Dur delay = Dur::zero()) {
    schedule(ImmutableValuePtr<T>(std::move(value_ptr)), delay);
  }
  template <class Dur = Duration> void schedule(const T& value, Dur delay = Dur::zero()) {
    schedule(make_immutable_value<T>(value), delay);
  }
  template <class Dur = Duration> void schedule(T&& value, Dur delay = Dur::zero()) {
    schedule(make_immutable_value<T>(std::move(value)), delay);
  }
  template <class Dur = Duration> void schedule(std::nullptr_t, Dur) = delete;
  [[nodiscard]] auto get() const noexcept -> const ImmutableValuePtr<T>& { return value_ptr_; }
};
template <> class Action<void> : public BaseAction {
protected:
  Action(const std::string& name, Reactor* container, bool logical, Duration min_delay)
      : BaseAction(name, container, logical, min_delay) {}
  Action(const std::string& name, Environment* environment, bool logical, Duration min_delay)
      : BaseAction(name, environment, logical, min_delay) {}
public:
  template <class Dur = Duration> void schedule(Dur delay = Dur::zero());
  auto schedule_at(const Tag& tag) -> bool;
  void startup() final {}
  void shutdown() final {}
};
template <class T> class PhysicalAction : public Action<T> {
public:
  PhysicalAction(const std::string& name, Reactor* container);
};
template <class T> class LogicalAction : public Action<T> {
public:
  LogicalAction(const std::string& name, Reactor* container, Duration min_delay = Duration::zero())
      : Action<T>(name, container, true, min_delay) {}
};
class Timer : public BaseAction {
private:
  Duration offset_{0};
  Duration period_{0};
  void cleanup() noexcept final;
public:
  Timer(const std::string& name, Reactor* container, Duration period = Duration::zero(),
        Duration offset = Duration::zero())
      : BaseAction(name, container, true, Duration::zero())
      , offset_(offset)
      , period_(period) {}
  void startup() final;
  void shutdown() override {}
  [[nodiscard]] auto offset() const noexcept -> const Duration& { return offset_; }
  [[nodiscard]] auto period() const noexcept -> const Duration& { return period_; }
};
class StartupTrigger : public Timer {
public:
  StartupTrigger(const std::string& name, Reactor* container)
      : Timer(name, container) {}
};
class ShutdownTrigger : public Timer {
public:
  ShutdownTrigger(const std::string& name, Reactor* container);
  void setup() noexcept final;
  void shutdown() final;
};
}
```

## include/reactor-cpp/logical_time.hh

```cpp
namespace reactor {
using mstep_t = unsigned long;
class LogicalTime;
class Tag {
private:
  TimePoint time_point_{};
  mstep_t micro_step_{0};
  Tag(const TimePoint& time_point, const mstep_t& micro_step)
      : time_point_{time_point}
      , micro_step_{micro_step} {}
public:
  Tag() = default;
  Tag(Tag&&) = default;
  Tag(const Tag&) = default;
  auto operator=(const Tag&) -> Tag& = default;
  auto operator=(Tag&&) -> Tag& = default;
  ~Tag() = default;
  [[nodiscard]] auto time_point() const noexcept -> const TimePoint& { return time_point_; }
  [[nodiscard]] auto micro_step() const noexcept -> const mstep_t& { return micro_step_; }
  [[nodiscard]] static auto from_physical_time(TimePoint time_point) noexcept -> Tag;
  [[nodiscard]] static auto from_logical_time(const LogicalTime& logical_time) noexcept -> Tag;
  [[nodiscard]] static auto max_for_timepoint(TimePoint time_point) noexcept -> Tag;
  [[nodiscard]] auto delay(Duration offset = Duration::zero()) const noexcept -> Tag;
  [[nodiscard]] auto subtract(Duration offset = Duration::zero()) const noexcept -> Tag;
  [[nodiscard]] auto decrement() const noexcept -> Tag;
  [[nodiscard]] static auto max() noexcept -> Tag { return {TimePoint::max(), std::numeric_limits<mstep_t>::max()}; }
};
auto operator==(const Tag& lhs, const Tag& rhs) noexcept -> bool;
auto inline operator!=(const Tag& lhs, const Tag& rhs) noexcept -> bool { return !(lhs == rhs); }
auto operator<(const Tag& lhs, const Tag& rhs) noexcept -> bool;
auto inline operator>(const Tag& lhs, const Tag& rhs) noexcept -> bool { return rhs < lhs; }
auto inline operator<=(const Tag& lhs, const Tag& rhs) noexcept -> bool { return !(lhs > rhs); }
auto inline operator>=(const Tag& lhs, const Tag& rhs) noexcept -> bool { return !(lhs < rhs); }
class LogicalTime {
private:
  TimePoint time_point_{};
  mstep_t micro_step_{0};
public:
  void advance_to(const Tag& tag);
  void advance_to(const LogicalTime& time);
  [[nodiscard]] auto time_point() const noexcept -> TimePoint { return time_point_; }
  [[nodiscard]] auto micro_step() const noexcept -> mstep_t { return micro_step_; }
};
auto operator==(const LogicalTime& logical_time, const Tag& tag) noexcept -> bool;
auto inline operator!=(const LogicalTime& logical_time, const Tag& tag) noexcept -> bool {
  return !(logical_time == tag);
}
auto operator<(const LogicalTime& logical_time, const Tag& tag) noexcept -> bool;
auto operator>(const LogicalTime& logical_time, const Tag& tag) noexcept -> bool;
auto inline operator<=(const LogicalTime& logical_time, const Tag& tag) noexcept -> bool {
  return !(logical_time > tag);
}
auto inline operator>=(const LogicalTime& logical_time, const Tag& tag) noexcept -> bool {
  return !(logical_time < tag);
}
auto inline operator==(const Tag& tag, const LogicalTime& logical_time) noexcept -> bool { return logical_time == tag; }
auto inline operator!=(const Tag& tag, const LogicalTime& logical_time) noexcept -> bool {
  return !(logical_time == tag);
}
auto inline operator<(const Tag& tag, const LogicalTime& logical_time) noexcept -> bool { return logical_time > tag; }
auto inline operator>(const Tag& tag, const LogicalTime& logical_time) noexcept -> bool { return logical_time < tag; }
auto inline operator<=(const Tag& tag, const LogicalTime& logical_time) noexcept -> bool {
  return !(tag > logical_time);
}
auto inline operator>=(const Tag& tag, const LogicalTime& logical_time) noexcept -> bool {
  return !(tag < logical_time);
}
auto operator<<(std::ostream& os, const Tag& tag) -> std::ostream&;
auto operator<<(std::ostream& os, const LogicalTime& tag) -> std::ostream&;
}
```

## include/reactor-cpp/environment.hh

```cpp
namespace reactor {
constexpr unsigned int default_number_worker = 1;
constexpr unsigned int default_max_reaction_index = 0;
constexpr bool default_run_forever = false;
constexpr bool default_fast_fwd_execution = false;
enum class Phase : std::uint8_t {
  Construction = 0,
  Assembly = 1,
  Startup = 2,
  Execution = 3,
  Shutdown = 4,
  Deconstruction = 5
};
class Environment {
private:
  using Dependency = std::pair<Reaction*, Reaction*>;
  std::string name_{};
  log::NamedLogger log_;
  unsigned int num_workers_{default_number_worker};
  unsigned int max_reaction_index_{default_max_reaction_index};
  bool run_forever_{default_run_forever};
  const bool fast_fwd_execution_{default_fast_fwd_execution};
  std::set<Reactor*> top_level_reactors_{};
  std::set<BaseAction*> input_actions_{};
  std::set<Reaction*> reactions_{};
  std::vector<Dependency> dependencies_{};
  Environment* containing_environment_{nullptr};
  std::set<Environment*> contained_environments_{};
  Environment* top_environment_{nullptr};
  Scheduler scheduler_;
  Phase phase_{Phase::Construction};
  const Duration timeout_{};
  Tag start_tag_{};
  Tag timeout_tag_{};
  Graph<BasePort*, ConnectionProperties> graph_{};
  Graph<BasePort*, ConnectionProperties> optimized_graph_{};
  void build_dependency_graph(Reactor* reactor);
  void calculate_indexes();
  std::mutex shutdown_mutex_{};
  auto startup(const TimePoint& start_time) -> std::thread;
public:
  explicit Environment(unsigned int num_workers, bool fast_fwd_execution = default_fast_fwd_execution,
                       const Duration& timeout = Duration::max());
  explicit Environment(const std::string& name, Environment* containing_environment);
  auto name() -> const std::string& { return name_; }
  template <class T> void draw_connection(Port<T>& source, Port<T>& sink, ConnectionProperties properties) {
    this->draw_connection(&source, &sink, properties);
  }
  template <class T> void draw_connection(Port<T>* source, Port<T>* sink, ConnectionProperties properties) {
    if (top_environment_ == nullptr || top_environment_ == this) {
      log::Debug() << "drawing connection: " << source->fqn() << " --> " << sink->fqn();
      graph_.add_edge(source, sink, properties);
    } else {
      top_environment_->draw_connection(source, sink, properties);
    }
  }
  void optimize();
  void register_reactor(Reactor* reactor);
  void register_port(BasePort* port) noexcept;
  void register_input_action(BaseAction* action);
  void assemble();
  auto startup() -> std::thread;
  void sync_shutdown();
  void async_shutdown();
  void export_dependency_graph(const std::string& path);
  [[nodiscard]] auto top_level_reactors() const noexcept -> const auto& { return top_level_reactors_; }
  [[nodiscard]] auto phase() const noexcept -> Phase { return phase_; }
  [[nodiscard]] auto scheduler() const noexcept -> const Scheduler* { return &scheduler_; }
  auto scheduler() noexcept -> Scheduler* { return &scheduler_; }
  [[nodiscard]] auto logical_time() const noexcept -> const LogicalTime& { return scheduler_.logical_time(); }
  [[nodiscard]] auto start_tag() const noexcept -> const Tag& { return start_tag_; }
  [[nodiscard]] auto timeout() const noexcept -> const Duration& { return timeout_; }
  [[nodiscard]] auto timeout_tag() const noexcept -> const Tag& { return timeout_tag_; }
  static auto physical_time() noexcept -> TimePoint { return get_physical_time(); }
  [[nodiscard]] auto num_workers() const noexcept -> unsigned int { return num_workers_; }
  [[nodiscard]] auto fast_fwd_execution() const noexcept -> bool { return fast_fwd_execution_; }
  [[nodiscard]] auto run_forever() const noexcept -> bool { return run_forever_; }
  [[nodiscard]] auto max_reaction_index() const noexcept -> unsigned int { return max_reaction_index_; }
  friend Scheduler;
};
}
```

## include/reactor-cpp/scheduler.hh

```cpp
namespace reactor {
using ReleaseTagCallback = std::function<void(const LogicalTime&)>;
class Scheduler;
class Worker;
class Worker {
private:
  Scheduler* scheduler_;
  unsigned int identity_{0};
  std::thread thread_{};
  log::NamedLogger log_;
  static thread_local const Worker* current_worker;
  void work() const;
  void execute_reaction(Reaction* reaction) const;
public:
  Worker(Scheduler* scheduler, unsigned int identity, const std::string& name)
      : scheduler_{scheduler}
      , identity_{identity}
      , log_(name) {}
  Worker(Worker&& worker) = default;
  Worker(const Worker& worker) = delete;
  ~Worker() = default;
  auto operator=(const Worker&) -> Worker& = delete;
  auto operator=(Worker&&) -> Worker& = delete;
  void start_thread() { thread_ = std::thread(&Worker::work, this); }
  void join_thread() { thread_.join(); }
  static auto current_worker_id() -> unsigned { return current_worker->identity_; }
};
class ReadyQueue {
private:
  std::vector<Reaction*> queue_{};
  std::atomic<std::ptrdiff_t> size_{0};
  Semaphore sem_{0};
  std::ptrdiff_t waiting_workers_{0};
  const std::ptrdiff_t num_workers_{};
  log::NamedLogger& log_;
public:
  explicit ReadyQueue(log::NamedLogger& log, std::ptrdiff_t num_workers)
      : num_workers_(num_workers)
      , log_(log) {}
  auto pop() -> Reaction*;
  void fill_up(std::vector<Reaction*>& ready_reactions);
};
using ActionList = SafeVector<BaseAction*>;
using ActionListPtr = std::unique_ptr<ActionList>;
class EventQueue {
private:
  std::shared_mutex mutex_{};
  std::map<Tag, ActionListPtr> event_queue_{};
  ActionListPtr triggered_actions_{nullptr};
  std::vector<ActionListPtr> action_list_pool_{};
  static constexpr std::size_t action_list_pool_increment_{10};
  void fill_action_list_pool();
public:
  EventQueue() { fill_action_list_pool(); }
  [[nodiscard]] auto empty() const -> bool { return event_queue_.empty(); }
  [[nodiscard]] auto next_tag() const -> Tag;
  auto insert_event_at(const Tag& tag) -> const ActionListPtr&;
  auto extract_next_event() -> ActionListPtr;
  void return_action_list(ActionListPtr&& action_list);
  void discard_events_until_tag(const Tag& tag);
};
class Scheduler {
private:
  const bool using_workers_;
  LogicalTime logical_time_{};
  Environment* environment_{nullptr};
  std::vector<Worker> workers_{};
  log::NamedLogger log_;
  std::mutex scheduling_mutex_{};
  std::condition_variable cv_schedule_{};
  EventQueue event_queue_;
  ActionListPtr triggered_actions_{nullptr};
  std::vector<std::vector<BasePort*>> set_ports_{};
  std::vector<std::vector<Reaction*>> triggered_reactions_{};
  std::vector<std::vector<Reaction*>> reaction_queue_{};
  unsigned int reaction_queue_pos_{std::numeric_limits<unsigned>::max()};
  ReadyQueue ready_queue_;
  std::atomic<std::ptrdiff_t> reactions_to_process_{0};
  std::atomic<bool> stop_{false};
  bool continue_execution_{true};
  std::vector<ReleaseTagCallback> release_tag_callbacks_{};
  void release_current_tag();
  void cleanup_after_tag();
  void schedule() noexcept;
  auto schedule_ready_reactions() -> bool;
  void next();
  void terminate_all_workers();
  void set_port_helper(BasePort* port);
  void advance_logical_time_to(const Tag& tag);
public:
  explicit Scheduler(Environment* env);
  ~Scheduler();
  Scheduler(const Scheduler&) = delete;
  Scheduler(Scheduler&&) = delete;
  auto operator=(const Scheduler&) -> Scheduler& = delete;
  auto operator=(Scheduler&&) -> Scheduler& = delete;
  void schedule_sync(BaseAction* action, const Tag& tag);
  auto schedule_async(BaseAction* action, const Duration& delay) -> Tag;
  auto schedule_async_at(BaseAction* action, const Tag& tag) -> bool;
  auto schedule_empty_async_at(const Tag& tag) -> bool;
  auto lock() noexcept -> std::unique_lock<std::mutex> { return std::unique_lock<std::mutex>(scheduling_mutex_); }
  void notify() noexcept { cv_schedule_.notify_one(); }
  void wait(std::unique_lock<std::mutex>& lock, const std::function<bool(void)>& predicate) noexcept {
    reactor_assert(lock.owns_lock());
    cv_schedule_.wait(lock, predicate);
  };
  auto wait_until(std::unique_lock<std::mutex>& lock, TimePoint time_point,
                  const std::function<bool(void)>& predicate) noexcept -> bool {
    reactor_assert(lock.owns_lock());
    return cv_schedule_.wait_until(lock, time_point, predicate);
  };
  void set_port(BasePort* port);
  [[nodiscard]] auto logical_time() const noexcept -> const auto& { return logical_time_; }
  void start();
  void stop();
  void register_release_tag_callback(const ReleaseTagCallback& callback);
  friend Worker;
};
}
```

## include/reactor-cpp/time_barrier.hh

```cpp
namespace reactor {
class PhysicalTimeBarrier {
  inline static std::atomic<Duration> last_observed_physical_time_{Duration::zero()};
public:
  static auto try_acquire_tag(const Tag& tag) -> bool {
    if (tag.time_point().time_since_epoch() < last_observed_physical_time_.load(std::memory_order_acquire)) {
      return true;
    }
    auto physical_time = get_physical_time();
    last_observed_physical_time_.store(physical_time.time_since_epoch(), std::memory_order_release);
    return tag.time_point() < physical_time;
  }
  static auto acquire_tag(const Tag& tag, std::unique_lock<std::mutex>& lock, Scheduler* scheduler,
                          const std::function<bool(void)>& abort_waiting) -> bool {
    if (try_acquire_tag(tag)) {
      return true;
    }
    return !scheduler->wait_until(lock, tag.time_point(), abort_waiting);
  }
};
class LogicalTimeBarrier {
private:
  LogicalTime released_time_;
  Scheduler* scheduler_;
public:
  LogicalTimeBarrier(Scheduler* scheduler)
      : scheduler_(scheduler) {}
  void release_tag(const LogicalTime& tag) {
    auto lock = scheduler_->lock();
    released_time_.advance_to(tag);
  }
  auto try_acquire_tag(const Tag& tag) { return tag <= released_time_; }
  auto acquire_tag(const Tag& tag, std::unique_lock<std::mutex>& lock,
                   const std::function<bool(void)>& abort_waiting) -> bool {
    if (try_acquire_tag(tag)) {
      return true;
    }
    scheduler_->wait(lock, [this, &tag, &abort_waiting]() { return try_acquire_tag(tag) || abort_waiting(); });
    return !abort_waiting();
  }
};
}
```

## include/reactor-cpp/connection_properties.hh

```cpp
namespace reactor {
enum ConnectionType : std::uint8_t {
  Normal,
  Delayed,
  Enclaved,
  Physical,
  DelayedEnclaved,
  PhysicalEnclaved,
  Plugin,
  Invalid
};
struct ConnectionProperties {
  ConnectionType type_ = ConnectionType::Normal;
  Duration delay_{0};
  Environment* enclave_{nullptr};
  auto operator<(const ConnectionProperties& elem2) const noexcept -> bool {
    return (this->type_ < elem2.type_) || (this->type_ == elem2.type_ && this->delay_ < elem2.delay_);
  }
  auto operator==(const ConnectionProperties& elem2) const noexcept -> bool {
    return this->type_ == elem2.type_ && this->delay_ == elem2.delay_;
  }
};
}
```

## include/reactor-cpp/impl/action_impl.hh

```cpp
namespace reactor {
template <class T> template <class Dur> void Action<T>::schedule(const ImmutableValuePtr<T>& value_ptr, Dur delay) {
  Duration time_delay = std::chrono::duration_cast<Duration>(delay);
  reactor::validate(time_delay >= Duration::zero(), "Schedule cannot be called with a negative delay!");
  reactor::validate(value_ptr != nullptr, "Actions may not be scheduled with a nullptr value!");
  auto* scheduler = environment()->scheduler();
  if (is_logical()) {
    time_delay += this->min_delay();
    auto tag = Tag::from_logical_time(scheduler->logical_time()).delay(time_delay);
    scheduler->schedule_sync(this, tag);
    events_[tag] = value_ptr;
  } else {
    std::lock_guard<std::mutex> lock{mutex_events_};
    auto tag = scheduler->schedule_async(this, time_delay);
    events_[tag] = value_ptr;
  }
}
template <class Dur> void Action<void>::schedule(Dur delay) {
  Duration time_delay = std::chrono::duration_cast<Duration>(delay);
  reactor::validate(time_delay >= Duration::zero(), "Schedule cannot be called with a negative delay!");
  auto* scheduler = environment()->scheduler();
  if (is_logical()) {
    time_delay += this->min_delay();
    auto tag = Tag::from_logical_time(scheduler->logical_time()).delay(time_delay);
    scheduler->schedule_sync(this, tag);
  } else {
    scheduler->schedule_async(this, time_delay);
  }
}
template <class T> auto Action<T>::schedule_at(const ImmutableValuePtr<T>& value_ptr, const Tag& tag) -> bool {
  reactor::validate(value_ptr != nullptr, "Actions may not be scheduled with a nullptr value!");
  auto* scheduler = environment()->scheduler();
  if (is_logical()) {
    if (tag <= scheduler->logical_time()) {
      return false;
    }
    scheduler->schedule_sync(this, tag);
    events_[tag] = value_ptr;
  } else {
    std::lock_guard<std::mutex> lock{mutex_events_};
    bool result = scheduler->schedule_async_at(this, tag);
    if (result) {
      events_[tag] = value_ptr;
    }
    return result;
  }
  return true;
}
template <class T> void Action<T>::setup() noexcept {
  BaseAction::setup();
  if (value_ptr_ == nullptr) {
    std::unique_lock<std::mutex> lock =
        is_logical() ? std::unique_lock<std::mutex>() : std::unique_lock<std::mutex>(mutex_events_);
    const auto& node = events_.extract(events_.begin());
    reactor_assert(!node.empty());
    reactor_assert(node.key() == environment()->scheduler()->logical_time());
    value_ptr_ = std::move(node.mapped());
  }
  reactor_assert(value_ptr_ != nullptr);
}
template <class T> void Action<T>::cleanup() noexcept {
  BaseAction::cleanup();
  value_ptr_ = nullptr;
}
template <class T>
PhysicalAction<T>::PhysicalAction(const std::string& name, reactor::Reactor* container)
    : Action<T>(name, container, false, Duration::zero()) {
  this->environment()->register_input_action(this);
}
}
```

## include/reactor-cpp/impl/port_impl.hh

```cpp
namespace reactor {
template <class T> class Connection;
template <class T> class DelayedConnection;
template <class T> class PhysicalConnection;
template <class T> class EnclaveConnection;
template <class T> class DelayedEnclaveConnection;
template <class T> class PhysicalEnclaveConnection;
template <class T> [[maybe_unused]] auto Port<T>::typed_outward_bindings() const noexcept -> const std::set<Port<T>*>& {
  return reinterpret_cast<const std::set<Port<T>*>&>(outward_bindings());
}
template <class T> auto Port<T>::typed_inward_binding() const noexcept -> Port<T>* {
  return static_cast<Port<T>*>(inward_binding());
}
template <class T> void Port<T>::set(const ImmutableValuePtr<T>& value_ptr) {
  reactor::validate(!has_inward_binding(), "set() may only be called on ports that do not have an inward "
                                           "binding!");
  reactor::validate(value_ptr != nullptr, "Ports may not be set to nullptr!");
  auto scheduler = environment()->scheduler();
  this->value_ptr_ = std::move(value_ptr);
  scheduler->set_port(this);
  this->present_ = true;
}
template <class T> auto Port<T>::get() const noexcept -> const ImmutableValuePtr<T>& {
  if (has_inward_binding()) {
    return typed_inward_binding()->get();
  }
  return value_ptr_;
}
template <class T>
void Port<T>::instantiate_connection_to(const ConnectionProperties& properties,
                                        const std::vector<BasePort*>& downstream) {
  std::unique_ptr<Connection<T>> connection = nullptr;
  if (downstream.empty()) {
    return;
  }
  reactor_assert(properties.type_ != ConnectionType::Normal);
  Environment* enclave = downstream[0]->environment();
  auto index = this->container()->number_of_connections();
  if (properties.type_ == ConnectionType::Delayed) {
    connection = std::make_unique<DelayedConnection<T>>(this->name() + "_delayed_connection_" + std::to_string(index),
                                                        this->container(), properties.delay_);
  }
  if (properties.type_ == ConnectionType::Physical) {
    connection = std::make_unique<PhysicalConnection<T>>(this->name() + "_physical_connection_" + std::to_string(index),
                                                         this->container(), properties.delay_);
  }
  if (properties.type_ == ConnectionType::Enclaved) {
    connection =
        std::make_unique<EnclaveConnection<T>>(this->name() + "_enclave_connection_" + std::to_string(index), enclave);
  }
  if (properties.type_ == ConnectionType::DelayedEnclaved) {
    connection = std::make_unique<DelayedEnclaveConnection<T>>(
        this->name() + "_delayed_enclave_connection_" + std::to_string(index), enclave, properties.delay_);
  }
  if (properties.type_ == ConnectionType::PhysicalEnclaved) {
    connection = std::make_unique<PhysicalEnclaveConnection<T>>(
        this->name() + "_physical_enclave_connection_" + std::to_string(index), enclave);
  }
  reactor_assert(connection != nullptr);
  connection->bind_downstream_ports(downstream);
  connection->bind_upstream_port(this);
  this->register_set_callback(connection->upstream_set_callback());
  this->container()->register_connection(std::move(connection));
}
}
```

## lib/scheduler.cc

```cpp
namespace reactor {
thread_local const Worker* Worker::current_worker = nullptr;
void Worker::work() const {
  current_worker = this;
  log_.debug() << "Starting";
  if (identity_ == 0) {
    log_.debug() << "do the initial scheduling";
    scheduler_->schedule();
  }
  while (true) {
    auto* reaction = scheduler_->ready_queue_.pop();
    if (reaction == nullptr) {
      break;
    }
    execute_reaction(reaction);
    if (scheduler_->reactions_to_process_.fetch_sub(1, std::memory_order_acq_rel) == 1) {
      scheduler_->schedule();
    }
  }
  log_.debug() << "terminates";
}
void Worker::execute_reaction(Reaction* reaction) const {
  log_.debug() << "execute reaction " << reaction->fqn();
  tracepoint(reactor_cpp, reaction_execution_starts, identity_, reaction->fqn(), scheduler_->logical_time());
  reaction->trigger();
  tracepoint(reactor_cpp, reaction_execution_finishes, identity_, reaction->fqn(), scheduler_->logical_time());
  Statistics::increment_processed_reactions();
}
void Scheduler::schedule() noexcept {
  bool found_ready_reactions = schedule_ready_reactions();
  while (!found_ready_reactions) {
    if (!continue_execution_ && !found_ready_reactions) {
      cleanup_after_tag();
      terminate_all_workers();
      break;
    }
    log_.debug() << "call next()";
    next();
    reaction_queue_pos_ = 0;
    found_ready_reactions = schedule_ready_reactions();
  }
}
auto ReadyQueue::pop() -> Reaction* {
  auto old_size = size_.fetch_sub(1, std::memory_order_acq_rel);
  while (old_size <= 0) {
    log_.debug() << "Worker " << Worker::current_worker_id() << " now waits for work";
    sem_.acquire();
    log_.debug() << "Worker " << Worker::current_worker_id() << " wakes up";
    old_size = size_.fetch_sub(1, std::memory_order_acq_rel);
  }
  auto pos = old_size - 1;
  return queue_[pos];
}
void ReadyQueue::fill_up(std::vector<Reaction*>& ready_reactions) {
  queue_.clear();
  queue_.swap(ready_reactions);
  auto new_size = static_cast<std::ptrdiff_t>(queue_.size());
  auto old_size = size_.exchange(new_size, std::memory_order_acq_rel);
  waiting_workers_ += -old_size;
  std::ptrdiff_t running_workers{num_workers_ - waiting_workers_};
  auto workers_to_wakeup = std::min(waiting_workers_, new_size - running_workers);
  if (workers_to_wakeup > 0) {
    waiting_workers_ -= workers_to_wakeup;
    log_.debug() << "Wakeup " << workers_to_wakeup << " workers";
    sem_.release(static_cast<int>(workers_to_wakeup));
  }
}
void EventQueue::fill_action_list_pool() {
  for (std::size_t i{0}; i < action_list_pool_increment_; i++) {
    action_list_pool_.emplace_back(std::make_unique<ActionList>());
  }
}
auto EventQueue::next_tag() const -> Tag {
  reactor_assert(!event_queue_.empty());
  return event_queue_.begin()->first;
}
auto EventQueue::extract_next_event() -> ActionListPtr {
  reactor_assert(!event_queue_.empty());
  return std::move(event_queue_.extract(event_queue_.begin()).mapped());
}
auto EventQueue::insert_event_at(const Tag& tag) -> const ActionListPtr& {
  auto shared_lock = std::shared_lock<std::shared_mutex>(mutex_);
  auto event_it = event_queue_.find(tag);
  if (event_it == event_queue_.end()) {
    shared_lock.unlock();
    {
      auto unique_lock = std::unique_lock<std::shared_mutex>(mutex_);
      if (action_list_pool_.empty()) {
        fill_action_list_pool();
      }
      const auto& result = event_queue_.try_emplace(tag, std::move(action_list_pool_.back()));
      if (result.second) {
        action_list_pool_.pop_back();
      }
      return result.first->second;
    }
  } else {
    return event_it->second;
  }
}
void EventQueue::return_action_list(ActionListPtr&& action_list) {
  reactor_assert(action_list != nullptr);
  action_list_pool_.emplace_back(std::move(action_list));
}
void EventQueue::discard_events_until_tag(const Tag& tag) {
  while (!empty() && next_tag() <= tag) {
    auto actions = extract_next_event();
    return_action_list(std::move(actions));
  }
}
void Scheduler::terminate_all_workers() {
  log_.debug() << "Send termination signal to all workers";
  auto num_workers = environment_->num_workers();
  std::vector<Reaction*> null_reactions{num_workers, nullptr};
  ready_queue_.fill_up(null_reactions);
}
auto Scheduler::schedule_ready_reactions() -> bool {
  for (auto& vec_reaction : triggered_reactions_) {
    for (auto* reaction : vec_reaction) {
      reaction_queue_[reaction->index()].push_back(reaction);
    }
    vec_reaction.clear();
  }
  log_.debug() << "Scanning the reaction queue for ready reactions";
  for (; reaction_queue_pos_ < reaction_queue_.size(); reaction_queue_pos_++) {
    auto& reactions = reaction_queue_[reaction_queue_pos_];
    if (!reactions.empty()) {
      log_.debug() << "Process reactions of priority " << reaction_queue_pos_;
      std::sort(reactions.begin(), reactions.end());
      reactions.erase(std::unique(reactions.begin(), reactions.end()), reactions.end());
      if constexpr (log::debug_enabled || tracing_enabled) {
        for (auto* reaction : reactions) {
          log_.debug() << "Reaction " << reaction->fqn() << " is ready for execution";
          tracepoint(reactor_cpp, trigger_reaction, reaction->container()->fqn(), reaction->name(), logical_time_);
        }
      }
      reactions_to_process_.store(static_cast<std::ptrdiff_t>(reactions.size()), std::memory_order_release);
      ready_queue_.fill_up(reactions);
      return true;
    }
  }
  log_.debug() << "Reached end of reaction queue";
  return false;
}
void Scheduler::start() {
  log_.debug() << "Starting the scheduler...";
  {
    std::lock_guard<std::mutex> lock_guard(scheduling_mutex_);
    logical_time_.advance_to(environment_->start_tag().decrement());
    event_queue_.discard_events_until_tag(Tag::from_logical_time(logical_time_));
  }
  auto num_workers = environment_->num_workers();
  reaction_queue_.resize(environment_->max_reaction_index() + 1);
  set_ports_.resize(num_workers);
  triggered_reactions_.resize(num_workers);
  workers_.reserve(num_workers);
  for (unsigned i = 0; i < num_workers; i++) {
    std::stringstream stream;
    stream << "Worker " << environment_->name() << " " << i;
    workers_.emplace_back(this, i, stream.str());
    workers_.back().start_thread();
  }
  for (auto& worker : workers_) {
    worker.join_thread();
  }
}
void Scheduler::advance_logical_time_to(const Tag& tag) {
  log_.debug() << "advance logical time to tag " << tag;
  logical_time_.advance_to(tag);
  Statistics::increment_processed_events();
}
void Scheduler::cleanup_after_tag() {
  release_current_tag();
  if (triggered_actions_ != nullptr) {
    for (auto* action : *triggered_actions_) {
      action->cleanup();
    }
    triggered_actions_->clear();
  }
  for (auto& vec_ports : set_ports_) {
    for (auto& port : vec_ports) {
      port->cleanup();
    }
    vec_ports.clear();
  }
}
void Scheduler::next() {
  cleanup_after_tag();
  {
    std::unique_lock<std::mutex> lock{scheduling_mutex_};
    while (triggered_actions_ == nullptr || triggered_actions_->empty()) {
      if (triggered_actions_ != nullptr) {
        event_queue_.return_action_list(std::move(triggered_actions_));
      }
      reactor_assert(triggered_actions_ == nullptr);
      if (event_queue_.empty() && !stop_) {
        if (environment_->run_forever()) {
          cv_schedule_.wait(lock, [this]() { return !event_queue_.empty() || stop_; });
        } else {
          log_.debug() << "No more events in queue_. -> Terminate!";
          environment_->sync_shutdown();
        }
      }
      if (stop_) {
        continue_execution_ = false;
        log_.debug() << "Shutting down the scheduler";
        Tag t_next = Tag::from_logical_time(logical_time_).delay();
        if (!event_queue_.empty() && t_next == event_queue_.next_tag()) {
          log_.debug() << "Trigger the last round of reactions including all "
                          "shutdown reactions";
          triggered_actions_ = event_queue_.extract_next_event();
          advance_logical_time_to(t_next);
        } else {
          return;
        }
      } else {
        auto t_next = event_queue_.next_tag();
        if (!environment_->fast_fwd_execution()) {
          log_.debug() << "acquire tag " << t_next << " from physical time barrier";
          bool result = PhysicalTimeBarrier::acquire_tag(
              t_next, lock, this, [&t_next, this]() { return t_next != event_queue_.next_tag(); });
          if (!result) {
            log_.debug() << "abort waiting and restart as the event queue was modified";
            continue;
          }
        }
        bool result{true};
        for (auto* action : environment_->input_actions_) {
          log_.debug() << "acquire tag " << t_next << " from input action " << action->fqn();
          bool inner_result =
              action->acquire_tag(t_next, lock, [&t_next, this]() { return t_next != event_queue_.next_tag(); });
          if (!inner_result || t_next != event_queue_.next_tag()) {
            result = false;
            break;
          }
        }
        if (!result) {
          log_.debug() << "abort waiting and restart as the event queue was modified";
          continue;
        }
        if (t_next == environment_->timeout_tag()) {
          continue_execution_ = false;
          log_.debug() << "Shutting down the scheduler due to timeout";
          log_.debug() << "Trigger the last round of reactions including all "
                          "shutdwon reactions";
        }
        triggered_actions_ = event_queue_.extract_next_event();
        advance_logical_time_to(t_next);
        if (triggered_actions_->empty()) {
          lock.unlock();
          release_current_tag();
          lock.lock();
        }
      }
    }
  }
  log_.debug() << "events: " << triggered_actions_->size();
  for (auto* action : *triggered_actions_) {
    log_.debug() << "Action " << action->fqn();
    Statistics::increment_triggered_actions();
    action->setup();
    for (auto* reaction : action->triggers()) {
      log_.debug() << "insert reaction " << reaction->fqn() << " with index " << reaction->index();
      reaction_queue_[reaction->index()].push_back(reaction);
    }
  }
}
Scheduler::Scheduler(Environment* env)
    : using_workers_(env->num_workers() > 1)
    , environment_(env)
    , log_("Scheduler " + env->name())
    , ready_queue_(log_, env->num_workers()) {}
Scheduler::~Scheduler() = default;
void Scheduler::schedule_sync(BaseAction* action, const Tag& tag) {
  log_.debug() << "Schedule action " << action->fqn() << (action->is_logical() ? " synchronously " : " asynchronously ")
               << " with tag " << tag;
  reactor_assert(logical_time_ < tag);
  if (action->container() != nullptr) {
    tracepoint(reactor_cpp, schedule_action, action->container()->fqn(), action->name(), tag);
  } else {
    tracepoint(reactor_cpp, schedule_action, action->environment()->name(), action->name(), tag);
  }
  Statistics::increment_scheduled_actions();
  const auto& action_list = event_queue_.insert_event_at(tag);
  action_list->push_back(action);
}
auto Scheduler::schedule_async(BaseAction* action, const Duration& delay) -> Tag {
  Tag tag;
  {
    std::lock_guard<std::mutex> lock_guard(scheduling_mutex_);
    tag = Tag::from_physical_time(get_physical_time() + delay);
    schedule_sync(action, tag);
  }
  notify();
  return tag;
}
auto Scheduler::schedule_async_at(BaseAction* action, const Tag& tag) -> bool {
  {
    std::lock_guard<std::mutex> lock_guard(scheduling_mutex_);
    if (tag <= logical_time_) {
      return false;
    }
    schedule_sync(action, tag);
  }
  notify();
  return true;
}
auto Scheduler::schedule_empty_async_at(const Tag& tag) -> bool {
  {
    std::lock_guard<std::mutex> lock_guard(scheduling_mutex_);
    if (tag <= logical_time_) {
      bool result{tag == logical_time_};
      log_.debug() << "try to schedule empty event at tag " << tag << (result ? " -> succeeded" : " -> failed");
      return result;
    }
    event_queue_.insert_event_at(tag);
  }
  notify();
  log_.debug() << "try to schedule empty event at tag " << tag << " -> succeeded";
  return true;
}
void Scheduler::set_port(BasePort* port) {
  log_.debug() << "Set port " << port->fqn();
  Statistics::increment_set_ports();
  set_ports_[Worker::current_worker_id()].push_back(port);
  set_port_helper(port);
}
void Scheduler::set_port_helper(BasePort* port) {
  set_ports_[Worker::current_worker_id()].push_back(port);
  port->invoke_set_callback();
  for (auto* reaction : port->triggers()) {
    triggered_reactions_[Worker::current_worker_id()].push_back(reaction);
  }
  for (auto* binding : port->outward_bindings()) {
    set_port_helper(binding);
  }
}
void Scheduler::stop() {
  stop_ = true;
  notify();
}
void Scheduler::register_release_tag_callback(const ReleaseTagCallback& callback) {
  validate(environment_->phase() <= Phase::Assembly,
           "registering callbacks is only allowed during construction and assembly");
  release_tag_callbacks_.push_back(callback);
}
void Scheduler::release_current_tag() {
  log_.debug() << "Release tag " << logical_time_;
  for (const auto& callback : release_tag_callbacks_) {
    callback(logical_time_);
  }
}
}
```

## lib/environment.cc

```cpp
namespace reactor {
Environment::Environment(unsigned int num_workers, bool fast_fwd_execution, const Duration& timeout)
    : log_("Environment")
    , num_workers_(num_workers)
    , fast_fwd_execution_(fast_fwd_execution)
    , top_environment_(this)
    , scheduler_(this)
    , timeout_(timeout) {}
Environment::Environment(const std::string& name, Environment* containing_environment)
    : name_(name)
    , log_("Environment " + name)
    , num_workers_(containing_environment->num_workers_)
    , fast_fwd_execution_(containing_environment->fast_fwd_execution_)
    , containing_environment_(containing_environment)
    , top_environment_(containing_environment_->top_environment_)
    , scheduler_(this)
    , timeout_(containing_environment->timeout()) {
  [[maybe_unused]] bool result = containing_environment->contained_environments_.insert(this).second;
  reactor_assert(result);
}
void Environment::register_reactor(Reactor* reactor) {
  reactor_assert(reactor != nullptr);
  validate(this->phase() == Phase::Construction, "Reactors may only be registered during construction phase!");
  validate(reactor->is_top_level(), "The environment may only contain top level reactors!");
  [[maybe_unused]] bool result = top_level_reactors_.insert(reactor).second;
  reactor_assert(result);
}
void Environment::register_input_action(BaseAction* action) {
  reactor_assert(action != nullptr);
  validate(this->phase() == Phase::Construction || this->phase() == Phase::Assembly,
           "Input actions may only be registered during construction or assembly phase!");
  [[maybe_unused]] bool result = input_actions_.insert(action).second;
  reactor_assert(result);
  run_forever_ = true;
}
void Environment::optimize() {
  optimized_graph_ = graph_;
}
void recursive_assemble(Reactor* container) {
  container->assemble();
  for (auto* reactor : container->reactors()) {
    recursive_assemble(reactor);
  }
}
void Environment::assemble() {
  phase_ = Phase::Assembly;
  log::Debug() << "start assembly of reactors";
  for (auto* reactor : top_level_reactors_) {
    recursive_assemble(reactor);
  }
  for (auto* env : contained_environments_) {
    env->assemble();
  }
  if (top_environment_ == nullptr || top_environment_ == this) {
    log::Debug() << "start optimization on port graph";
    this->optimize();
    log::Debug() << "instantiating port graph declaration";
    log::Debug() << "graph: ";
    log::Debug() << optimized_graph_;
    auto graph = optimized_graph_.get_edges();
    for (auto const& [source, sinks] : graph) {
      auto* source_port = source.first;
      auto properties = source.second;
      if (properties.type_ == ConnectionType::Normal) {
        for (auto* const destination_port : sinks) {
          destination_port->set_inward_binding(source_port);
          source_port->add_outward_binding(destination_port);
          log::Debug() << "from: " << source_port->fqn() << "(" << source_port << ")"
                       << " --> to: " << destination_port->fqn() << "(" << destination_port << ")";
        }
      } else {
        if (properties.type_ == ConnectionType::Enclaved || properties.type_ == ConnectionType::PhysicalEnclaved ||
            properties.type_ == ConnectionType::DelayedEnclaved) {
          std::map<Environment*, std::vector<BasePort*>> collector{};
          for (auto* downstream : sinks) {
            if (collector.find(downstream->environment()) == std::end(collector)) {
              collector.insert(std::make_pair(downstream->environment(), std::vector<BasePort*>{downstream}));
            } else {
              collector[downstream->environment()].push_back(downstream);
            }
          }
          for (auto& [env, sinks_same_env] : collector) {
            source_port->instantiate_connection_to(properties, sinks_same_env);
            log::Debug() << "from: " << source_port->container()->fqn() << " |-> to: " << sinks_same_env.size()
                         << " objects";
          }
        } else {
          source_port->instantiate_connection_to(properties, sinks);
          log::Debug() << "from: " << source_port->container()->fqn() << " |-> to: " << sinks.size() << " objects";
        }
      }
    }
  }
}
void Environment::build_dependency_graph(Reactor* reactor) {
  for (auto* sub_reactor : reactor->reactors()) {
    build_dependency_graph(sub_reactor);
  }
  std::map<int, Reaction*> priority_map;
  for (auto* reaction : reactor->reactions()) {
    reactions_.insert(reaction);
    auto result = priority_map.emplace(reaction->priority(), reaction);
    validate(result.second, "priorities must be unique for all reactions_ of the same reactor");
  }
  for (auto* reaction : reactor->reactions()) {
    for (auto* dependency : reaction->dependencies()) {
      auto* source = dependency;
      while (source->has_inward_binding()) {
        source = source->inward_binding();
      }
      for (auto* antidependency : source->anti_dependencies()) {
        dependencies_.emplace_back(reaction, antidependency);
      }
    }
  }
  if (priority_map.size() > 1) {
    auto iterator = priority_map.begin();
    auto next = std::next(iterator);
    while (next != priority_map.end()) {
      dependencies_.emplace_back(next->second, iterator->second);
      iterator++;
      next = std::next(iterator);
    }
  }
}
void Environment::sync_shutdown() {
  {
    std::lock_guard<std::mutex> lock{shutdown_mutex_};
    if (phase_ >= Phase::Shutdown) {
      return;
    }
    validate(phase_ == Phase::Execution, "sync_shutdown() may only be called during execution phase!");
    phase_ = Phase::Shutdown;
  }
  log_.debug() << "Terminating the execution";
  for (auto* reactor : top_level_reactors_) {
    reactor->shutdown();
  }
  phase_ = Phase::Deconstruction;
  scheduler_.stop();
}
void Environment::async_shutdown() {
  [[maybe_unused]] auto lock_guard = scheduler_.lock();
  sync_shutdown();
}
auto dot_name([[maybe_unused]] ReactorElement* reactor_element) -> std::string {
  std::string fqn{reactor_element->fqn()};
  std::replace(fqn.begin(), fqn.end(), '.', '_');
  return fqn;
}
void Environment::export_dependency_graph(const std::string& path) {
  std::ofstream dot;
  dot.open(path);
  std::map<unsigned int, std::vector<Reaction*>> reactions_by_index;
  for (auto* reaction : reactions_) {
    reactions_by_index[reaction->index()].push_back(reaction);
  }
  dot << "digraph {\n";
  dot << "rankdir=LR;\n";
  for (auto& index_reactions : reactions_by_index) {
    dot << "subgraph {\n";
    dot << "rank=same;\n";
    for (auto* reaction : index_reactions.second) {
      dot << dot_name(reaction) << " [label=\"" << reaction->fqn() << "\"];\n";
    }
    dot << "}\n";
  }
  Reaction* reaction_from_last_index = nullptr;
  for (auto& index_reactions : reactions_by_index) {
    Reaction* reaction_from_this_index = index_reactions.second.front();
    if (reaction_from_last_index != nullptr) {
      dot << dot_name(reaction_from_last_index) << " -> " << dot_name(reaction_from_this_index) << " [style=invis];\n";
    }
    reaction_from_last_index = reaction_from_this_index;
  }
  for (auto dependency : dependencies_) {
    dot << dot_name(dependency.first) << " -> " << dot_name(dependency.second) << '\n';
  }
  dot << "}\n";
  dot.close();
  log_.info() << "Reaction graph was written to " << path;
}
void Environment::calculate_indexes() {
  std::map<Reaction*, std::set<Reaction*>> graph;
  for (auto* reaction : reactions_) {
    graph[reaction];
  }
  for (auto dependencies : dependencies_) {
    graph[dependencies.first].insert(dependencies.second);
  }
  log_.debug() << "Reactions sorted by index:";
  unsigned int index = 0;
  while (!graph.empty()) {
    std::set<Reaction*> degree_zero;
    for (auto& edge : graph) {
      if (edge.second.empty()) {
        edge.first->set_index(index);
        degree_zero.insert(edge.first);
      }
    }
    if (degree_zero.empty()) {
      export_dependency_graph("/tmp/reactor_dependency_graph.dot");
      throw ValidationError("There is a loop in the dependency graph. Graph was written to "
                            "/tmp/reactor_dependency_graph.dot");
    }
    auto dbg = log_.debug();
    dbg << index << ": ";
    for (auto* reaction : degree_zero) {
      dbg << reaction->fqn() << ", ";
    }
    for (auto* reaction : degree_zero) {
      graph.erase(reaction);
    }
    for (auto& edge : graph) {
      for (auto* reaction : degree_zero) {
        edge.second.erase(reaction);
      }
    }
    index++;
  }
  max_reaction_index_ = index - 1;
}
auto Environment::startup() -> std::thread {
  validate(this == top_environment_, "startup() may only be called on the top environment");
  return startup(get_physical_time());
}
auto Environment::startup(const TimePoint& start_time) -> std::thread {
  validate(this->phase() == Phase::Assembly, "startup() may only be called during assembly phase!");
  log::Debug() << "Building the Dependency-Graph";
  for (auto* reactor : top_level_reactors_) {
    build_dependency_graph(reactor);
  }
  calculate_indexes();
  log_.debug() << "Starting the execution";
  phase_ = Phase::Startup;
  this->start_tag_ = Tag::from_physical_time(start_time);
  if (this->timeout_ == Duration::max()) {
    this->timeout_tag_ = Tag::max();
  } else if (this->timeout_ == Duration::zero()) {
    this->timeout_tag_ = this->start_tag_;
  } else {
    this->timeout_tag_ = this->start_tag_.delay(this->timeout_);
  }
  for (auto* reactor : top_level_reactors_) {
    reactor->startup();
  }
  phase_ = Phase::Execution;
  return std::thread([this, start_time]() {
    std::vector<std::thread> threads;
    threads.reserve(contained_environments_.size());
    for (auto* env : contained_environments_) {
      threads.emplace_back(env->startup(start_time));
    }
    this->scheduler_.start();
    for (auto& thread : threads) {
      thread.join();
    }
    if (this->containing_environment_ == nullptr) {
      Statistics::print();
    }
  });
}
}
```

## lib/reaction.cc

```cpp
namespace reactor {
Reaction::Reaction(const std::string& name, int priority, Reactor* container, std::function<void(void)> body)
    : ReactorElement(name, ReactorElement::Type::Reaction, container)
    , priority_(priority)
    , body_(std::move(std::move(body))) {
  reactor_assert(priority != 0);
}
void Reaction::declare_trigger(BaseAction* action) {
  reactor_assert(action != nullptr);
  reactor_assert(this->environment() == action->environment());
  assert_phase(this, Phase::Assembly);
  validate(this->container() == action->container(), "Action triggers must belong to the same reactor as the triggered "
                                                     "reaction");
  [[maybe_unused]] bool result = action_triggers_.insert(action).second;
  reactor_assert(result);
  action->register_trigger(this);
}
void Reaction::declare_schedulable_action(BaseAction* action) {
  reactor_assert(action != nullptr);
  reactor_assert(this->environment() == action->environment());
  assert_phase(this, Phase::Assembly);
  validate(this->container() == action->container(), "Scheduable actions must belong to the same reactor as the "
                                                     "triggered reaction");
  [[maybe_unused]] bool result = scheduable_actions_.insert(action).second;
  reactor_assert(result);
  action->register_scheduler(this);
}
void Reaction::declare_trigger(BasePort* port) {
  reactor_assert(port != nullptr);
  reactor_assert(this->environment() == port->environment());
  assert_phase(this, Phase::Assembly);
  if (port->is_input()) {
    validate(this->container() == port->container(),
             "Input port triggers must belong to the same reactor as the triggered "
             "reaction");
  } else {
    validate(this->container() == port->container()->container(),
             "Output port triggers must belong to a contained reactor");
  }
  [[maybe_unused]] bool result = port_trigger_.insert(port).second;
  reactor_assert(result);
  result = dependencies_.insert(port).second;
  reactor_assert(result);
  port->register_dependency(this, true);
}
void Reaction::declare_dependency(BasePort* port) {
  reactor_assert(port != nullptr);
  reactor_assert(this->environment() == port->environment());
  assert_phase(this, Phase::Assembly);
  if (port->is_input()) {
    validate(this->container() == port->container(), "Dependent input ports must belong to the same reactor as the "
                                                     "reaction");
  } else {
    validate(this->container() == port->container()->container(),
             "Dependent output ports must belong to a contained reactor");
  }
  [[maybe_unused]] bool result = dependencies_.insert(port).second;
  reactor_assert(result);
  port->register_dependency(this, false);
}
void Reaction::declare_antidependency(BasePort* port) {
  reactor_assert(port != nullptr);
  reactor_assert(this->environment() == port->environment());
  assert_phase(this, Phase::Assembly);
  if (port->is_output()) {
    validate(this->container() == port->container(), "Antidependent output ports must belong to the same reactor as "
                                                     "the reaction");
  } else {
    validate(this->container() == port->container()->container(),
             "Antidependent input ports must belong to a contained reactor");
  }
  [[maybe_unused]] bool result = antidependencies_.insert(port).second;
  reactor_assert(result);
  port->register_antidependency(this);
}
void Reaction::trigger() {
  if (has_deadline()) {
    reactor_assert(deadline_handler_ != nullptr);
    auto lag = Reactor::get_physical_time() - container()->get_logical_time();
    if (lag > deadline_) {
      deadline_handler_();
      return;
    }
  }
  body_();
}
void Reaction::set_deadline_impl(Duration deadline, const std::function<void(void)>& handler) {
  reactor_assert(!has_deadline());
  reactor_assert(handler != nullptr);
  this->deadline_ = deadline;
  this->deadline_handler_ = handler;
}
void Reaction::set_index(unsigned index) {
  validate(this->environment()->phase() == Phase::Assembly, "Reaction indexes may only be set during assembly phase!");
  this->index_ = index;
}
}
```
