# Bank: deterministic deposit and withdrawal

Two users send a deposit and a withdrawal to one account. Logical time orders the requests, so the result is always the same.

## Source

- Menard, Lohstroh et al.: "High-Performance Deterministic Concurrency Using Lingua Franca",
  arXiv 2301.02444, <https://arxiv.org/abs/2301.02444>; ACM TACO 20(4), 2023, doi:10.1145/3617687.
- Figure numbers below are from the arXiv version: Fig. 1 (actors), Fig. 2a (reactors), Fig. 2c (`ProxyDelay`).
  In the TACO version, these are Fig. 1, Fig. 2 and Fig. 3b-c.
- Local copies:
  [raw/runtimes/2023-01-06-menard-high-performance-deterministic-concurrency.md](../../../../../raw/runtimes/2023-01-06-menard-high-performance-deterministic-concurrency.md) (arXiv),
  [raw/runtimes/2023-10-26-menard-taco-high-performance-deterministic-concurrency.md](../../../../../raw/runtimes/2023-10-26-menard-taco-high-performance-deterministic-concurrency.md) (TACO)
- Code: [Bank.scala](Bank.scala), test: [BankSuite.scala](../../../test/src/literature/bank/BankSuite.scala)

## What it teaches

- With actors (Fig. 1), the account can get the two messages in any order. The withdrawal is granted or denied by chance.
- With reactors, each request has a tag. The account handles requests in tag order.
- `Simple` (Fig. 2a): the deposit (+20) is at 1 s, the withdrawal (-10) at 2 s. The withdrawal is granted.
- If two requests had the same tag, the account would run its reactions in declaration order (`fromA` first). This is also deterministic.
- `WithProxy` (Fig. 2c): a `ProxyDelay` adds 2 s of logical delay to the deposit. The deposit moves to 3 s.
  Now the withdrawal at 2 s comes first and is denied.
- The delay changes the outcome, but in a deterministic way. Physical execution time has no effect.

## Structure (`WithProxy`)

```mermaid
flowchart LR
  subgraph WithProxy
    subgraph userA ["userA: User(1 s, +20)"]
      tA(["timer t (1 s)"]) --> rA["reaction 1"]
    end
    subgraph userB ["userB: User(2 s, -10)"]
      tB(["timer t (2 s)"]) --> rB["reaction 1"]
    end
    subgraph proxy ["proxy: ProxyDelay(2 s)"]
      pIn["reaction 2: in"] -- "schedule" --> act{{"logical action a (2 s)"}}
      act --> pOut["reaction 1: a"]
    end
    subgraph account ["account: Account"]
      aA["reaction 1: fromA"]
      aB["reaction 2: fromB"]
      bal[("balance = 0")]
    end
    rA -- "out" --> pIn
    pOut -- "out to fromA" --> aA
    rB -- "out to fromB" --> aB
    aA -.- bal
    aB -.- bal
    aA -- "log" --> logOut(["account.log"])
    aB -- "log" --> logOut
  end
```

`Simple` is the same graph without `proxy`: `userA.out` connects directly to `account.fromA`.

## Timeline (`WithProxy`)

```mermaid
sequenceDiagram
  participant A as userA
  participant P as proxy
  participant B as userB
  participant Acc as account
  Note over A,Acc: 1 s
  A->>P: +20
  Note over P: schedule a, delay 2 s
  Note over A,Acc: 2 s
  B->>Acc: -10
  Note over Acc: 0 - 10 is negative: denied, balance 0
  Note over A,Acc: 3 s
  P->>Acc: +20
  Note over Acc: 0 + 20: granted, balance 20
```

## Expected behaviour

The test reads `main.account.log`. Each value is (amount, granted, balance after).

| Program | Tag | `account.log` |
| --- | --- | --- |
| `Simple` | (1 s, 0) | (20.0, true, 20.0) |
| `Simple` | (2 s, 0) | (-10.0, true, 10.0) |
| `WithProxy` | (2 s, 0) | (-10.0, false, 0.0) |
| `WithProxy` | (3 s, 0) | (20.0, true, 20.0) |

A third test scales `WithProxy` down to 10 ms, 20 ms and a 20 ms delay. It runs the program in fast mode and in real time. The two traces are equal.

## Why it is implemented this way

- `Account` writes each decision to a `log` output port. It does not print "Accepted" or "Denied".
  The test reads the trace with `RunResult.valuesOf("main.account.log")`.
- Both reactions call the helper `apply(amount)(using Ctx[log.type])`. The `using` type says that
  the helper writes `log`, so only a reaction that declares `log` can call it.
- The tests run in fast mode (`Run.fast`). Logical time jumps from 1 s to 2 s to 3 s at once, so a test takes milliseconds, not seconds.
- The real-time test shows that fast mode does not change the result. It uses milliseconds to keep the test short.
- `ProxyDelay` uses a `logicalAction` with `minDelay = delay`, as in the paper. A connection with `after` would give the same result.
- The reaction to the action (`a`) is declared before the reaction to `in`, as in the paper.

## Deviations from the source

- The paper's `User` has the output `req`. Here it is `out`. The paper's `Account` inputs are `reqA` and `reqB`. Here they are `fromA` and `fromB`.
- The paper prints "Accepted" or "Denied". Here the account writes (amount, granted, balance) to `log`.
- The paper uses the C++ target. This code uses the Scala DSL on the zio-blocks runtime.

## How to run

```sh
./mill literature-zio.runMain literature.bank.bankMain
./mill literature-zio.test.testOnly literature.bank.BankSuite
```
