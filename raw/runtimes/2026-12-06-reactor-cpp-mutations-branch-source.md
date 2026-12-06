# reactor-cpp mutations-dev branch: Transaction and Mutation source excerpts

> Source: https://github.com/lf-lang/reactor-cpp/pull/75 (merge commit 5528f89f2c23b466eabe45629a836614145a9fd5 into branch mutations-dev)
> Collected: 2026-12-06
> Published: 2024-12-30 (PR #75 merged into mutations-dev; not on master)

_Note: Verbatim code; #include lines, license comment blocks and blank lines removed. The master branch has no mutation files (checked 2026-12-06)._

---

## include/reactor-cpp/mutations.hh

```cpp
#ifndef REACTOR_CPP_MUTATIONS_HH
#define REACTOR_CPP_MUTATIONS_HH
namespace reactor {
class Reactor;
class Environment;
enum MutationResult : std::int8_t {
  Success = 0,
  NotMatchingBankSize = 1,
};
class Mutation {
public:
  Mutation() = default;
  Mutation(const Mutation& other) = default;
  Mutation(Mutation&& other) = default;
  virtual ~Mutation() = default;
  auto operator=(const Mutation& other) -> Mutation& = default;
  auto operator=(Mutation&& other) -> Mutation& = default;
  virtual auto run() -> MutationResult = 0;
  virtual auto rollback() -> MutationResult = 0;
};
} // namespace reactor
#endif // REACTOR_CPP_MUTATIONS_HH
```

## include/reactor-cpp/transaction.hh

```cpp
#ifndef REACTOR_CPP_TRANSACTION_HH
#define REACTOR_CPP_TRANSACTION_HH
// #include "reactor.hh"
namespace reactor {
class Reactor;
class Environment;
class Transaction {
private:
  Environment* environment_ = nullptr;
  std::vector<std::shared_ptr<Mutation>> mutations_{};
public:
  explicit Transaction(Reactor* parent);
  Transaction(const Transaction& other) = default;
  Transaction(Transaction&& other) = default;
  auto operator=(const Transaction& other) -> Transaction& = default;
  auto operator=(Transaction&& other) -> Transaction& = default;
  ~Transaction() = default;
  void push_back(const std::shared_ptr<Mutation>& mutation);
  auto execute(bool recalculate = false) -> MutationResult;
};
} // namespace reactor
#endif // REACTOR_CPP_TRANSACTION_HH
```

## include/reactor-cpp/mutations/connection.hh

```cpp
//
// Created by tanneberger on 11/18/24.
//
#ifndef REACTOR_CPP_MUTATIONS_CONNECTION_HH
#define REACTOR_CPP_MUTATIONS_CONNECTION_HH
namespace reactor {
class Reactor;
class Environment;
template <class A, class B> class MutationAddConnection : public Mutation {
private:
  A* source_;
  B* sink_;
  bool connection_ = false;
  Reactor* reactor_{};
public:
  explicit MutationAddConnection(A* source, B* sink, Reactor* reactor);
  MutationAddConnection(const MutationAddConnection& other)
      : source_(other.source_)
      , sink_(other.sink_)
      , connection_(other.connection_)
      , reactor_(other.reactor_) {}
  MutationAddConnection(MutationAddConnection&& other) noexcept
      : source_(other.source_)
      , sink_(other.sink_)
      , connection_(other.connection_)
      , reactor_(other.reactor_) {}
  MutationAddConnection() = default;
  ~MutationAddConnection() override = default;
  auto operator=(const MutationAddConnection& other) -> MutationAddConnection& = default;
  auto operator=(MutationAddConnection&& other) -> MutationAddConnection& = default;
  auto run() -> MutationResult override;
  auto rollback() -> MutationResult override;
};
} // namespace reactor
#endif // REACTOR_CPP_MUTATIONS_CONNECTION_HH
```

## lib/transaction.cc

```cpp
reactor::Transaction::Transaction(Reactor* parent)
    : environment_(parent->environment()) {}
auto reactor::Transaction::execute(bool recalculate) -> MutationResult {
  this->environment_->start_mutation();
  for (const auto& mutation : mutations_) {
    mutation->run();
  }
  if (recalculate) {
    this->environment_->clear_dependency_graph();
    for (auto* reactor : this->environment_->top_level_reactors()) {
      this->environment_->build_dependency_graph(reactor);
    }
    this->environment_->calculate_indexes();
  }
  this->environment_->stop_mutation();
  mutations_.clear();
  return Success;
}
void reactor::Transaction::push_back(const std::shared_ptr<reactor::Mutation>& mutation) {
  mutations_.push_back(mutation);
}
```

## examples/multiport_mutation/load_balancer.hh

```cpp
#ifndef LOAD_BALANCER_HH // NOLINT
#define LOAD_BALANCER_HH // NOLINT
using namespace reactor;
using namespace std::chrono_literals;
class LoadBalancer final : public Reactor { // NOLINT
  class Inner : public MutableScope {
    explicit Inner(Reactor* reactor)
        : MutableScope(reactor) {}
    // reaction bodies
    static void reaction_1(const Input<unsigned>& inbound, LogicalAction<unsigned>& scale_action,
                           Multiport<Output<unsigned>>& outbound) {
      if (std::rand() % 30 == 0) {                   // NOLINT
        scale_action.schedule(std::rand() % 20 + 1); // NOLINT
      }
      const unsigned sel = std::rand() % outbound.size(); // NOLINT
      std::cout << "Sending out to:" << sel << '\n';
      outbound[sel].set(inbound.get());
    }
    void reaction_2(ModifableMultiport<Output<unsigned>>& outbound,
                    [[maybe_unused]] const LogicalAction<unsigned>& scale, Output<unsigned>& scale_bank) {
      ModifableMultiport<Output<unsigned>>* temp = &outbound;
      std::size_t new_size = *scale.get();
      auto antideps = (outbound[0]).anti_dependencies();
      const auto change_size =
          std::make_shared<MutationChangeOutputMultiportSize<unsigned>>(temp, this->reactor_, antideps, new_size);
      add_to_transaction(change_size);
      commit_transaction();
      scale_bank.set(new_size);
    }
    friend LoadBalancer;
  };
  Inner _lf_inner;
  Reaction process{"process", 2, this, [this]() { Inner::reaction_1(this->inbound, this->scale_action, this->out); }};
  Reaction scale{"scale", 1, this, [this]() { _lf_inner.reaction_2(this->out, this->scale_action, this->scale_bank); }};
public:
  LoadBalancer(const std::string& name, Environment* env)
      : Reactor(name, env)
      , _lf_inner(this) {
    std::cout << "creating instance of load balancer" << '\n';
    out.reserve(4);
    for (size_t _lf_idx = 0; _lf_idx < 4; _lf_idx++) {
      std::string _lf_port_name = out.name() + "_" + std::to_string(_lf_idx);
      out.emplace_back(_lf_port_name, this);
    }
  }
  ~LoadBalancer() override = default;
  LogicalAction<unsigned> scale_action{"scale", this, 1us}; // NOLINT
  ModifableMultiport<Output<unsigned>> out{"out"};          // NOLINT
  Input<unsigned> inbound{"inbound", this};                 // NOLINT
  Output<unsigned> scale_bank{"scale_bank", this};          // NOLINT
  void assemble() override {
    std::cout << "assemble LoadBalancer\n";
    for (auto& _lf_port : out) {
      process.declare_antidependency(&_lf_port);
    }
    process.declare_trigger(&inbound);
    scale.declare_trigger(&scale_action);
    scale.declare_antidependency(&scale_bank);
  }
};
#endif // LOAD_BALANCER_HH
```

## lib/environment.cc (diff from PR #75)

```diff
@@ -41,23 +41,24 @@ Environment::Environment(const std::string& name, Environment* containing_enviro
     , top_environment_(containing_environment_->top_environment_)
     , scheduler_(this)
     , timeout_(containing_environment->timeout()) {
-  [[maybe_unused]] bool result = containing_environment->contained_environments_.insert(this).second;
+  [[maybe_unused]] const bool result = containing_environment->contained_environments_.insert(this).second;
   reactor_assert(result);
 }
 
 void Environment::register_reactor(Reactor* reactor) {
   reactor_assert(reactor != nullptr);
-  validate(this->phase() == Phase::Construction, "Reactors may only be registered during construction phase!");
+  validate(this->phase() == Phase::Construction || this->phase() == Phase::Mutation,
+           "Reactors may only be registered during construction phase!");
   validate(reactor->is_top_level(), "The environment may only contain top level reactors!");
-  [[maybe_unused]] bool result = top_level_reactors_.insert(reactor).second;
+  [[maybe_unused]] const bool result = top_level_reactors_.insert(reactor).second;
   reactor_assert(result);
 }
 
 void Environment::register_input_action(BaseAction* action) {
   reactor_assert(action != nullptr);
   validate(this->phase() == Phase::Construction || this->phase() == Phase::Assembly,
            "Input actions may only be registered during construction or assembly phase!");
-  [[maybe_unused]] bool result = input_actions_.insert(action).second;
+  [[maybe_unused]] const bool result = input_actions_.insert(action).second;
   reactor_assert(result);
   run_forever_ = true;
 }
@@ -144,6 +145,11 @@ void Environment::assemble() { // NOLINT(readability-function-cognitive-complexi
   }
 }
 
+void Environment::clear_dependency_graph() {
+  dependencies_.clear();
+  reactions_.clear();
+}
+
 void Environment::build_dependency_graph(Reactor* reactor) {
   // obtain dependencies from each contained reactor
   for (auto* sub_reactor : reactor->reactors()) {
@@ -273,7 +279,7 @@ void Environment::calculate_indexes() {
   }
 
   log_.debug() << "Reactions sorted by index:";
-  unsigned int index = 0;
+  int index = 0;
   while (!graph.empty()) {
     // find nodes with degree zero and assign index
     std::set<Reaction*> degree_zero;
```
