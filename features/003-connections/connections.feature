Feature: Connections
  A connection carries the value of an output to an input. A direct connection delivers at the same
  tag; `after d` delivers at the delayed tag; `~>` delivers at a tag from physical time. A port has
  at most one source.
  Spec: specs/003-connections.allium. Document: docs/features/003-connections.md.

  @obligation:rule-success.ConnectionAccepted @obligation:rule-entity-creation.ConnectionAccepted.1
  Scenario: rule ConnectionAccepted — a pipeline of siblings assembles with one edge per connection
    Given a counter connected to a doubler connected to a sink, with a direct connection
    Then the program assembles with the connections "main.c.out -> main.d.in, main.d.out -> main.s.in"

  @obligation:rule-failure.ConnectionAccepted.1
  Scenario: rule ConnectionAccepted — an input of a child cannot be the source of a connection
    Given a connection from the input of one child to the input of another child
    Then assembly rejects the program with an error that contains "main.s.in cannot be a source here"
    And a connection from a child input to a child output also fails with "cannot be a source"

  @obligation:rule-failure.ConnectionAccepted.2
  Scenario: rule ConnectionAccepted — an output of a child cannot be the destination of a connection
    Given a connection from the output of one child to the output of another child
    Then assembly rejects the program with an error that contains "main.b.out cannot be a destination here"

  @obligation:rule-failure.ConnectionAccepted.3 @obligation:invariant.OneSourcePerPort
  Scenario: rule ConnectionAccepted — a port with two sources is rejected
    Given two children connected to the input of one sink
    Then assembly rejects the program with an error that contains "main.s.in has 2 sources"
    And an output written by a reaction and by a connection also has 2 sources

  @obligation:rule-success.DirectConnectionDelivers @obligation:rule-entity-creation.DirectConnectionDelivers.1
  Scenario: rule DirectConnectionDelivers — values flow through a direct connection at the same tag
    Given a counter connected to a doubler connected to a sink, with a direct connection
    When the program runs in fast mode with timeout 3 s
    Then the run writes 2, 4, 6, 8 to port "main.d.out" at the tags (0 s, 0), (1 s, 0), (2 s, 0), (3 s, 0)
    And the run ends at the tag (3 s, 0)

  @obligation:rule-failure.DirectConnectionDelivers.1 @obligation:rule-success.DelayedConnectionDelivers @obligation:rule-entity-creation.DelayedConnectionDelivers.1
  Scenario: rule DelayedConnectionDelivers — after 10 ms shifts the tag by 10 ms
    Given a counter connected to a doubler connected to a sink, with a connection after 10 ms
    When the program runs in fast mode with timeout 3 s
    Then the first value of port "main.d.out" is 2 at the tag (10 ms, 0)

  @obligation:rule-success.DelayedConnectionDelivers
  Scenario: rule DelayedConnectionDelivers — after 0 adds one microstep
    Given a counter connected to a doubler connected to a sink, with a connection after 0 ms
    When the program runs in fast mode with timeout 3 s
    Then the first value of port "main.d.out" is 2 at the tag (0 ms, 1)

  @obligation:rule-failure.DelayedConnectionDelivers.1
  Scenario: rule DelayedConnectionDelivers — a direct connection does not delay
    Given a counter connected to a doubler connected to a sink, with a direct connection
    When the program runs in fast mode with timeout 3 s
    Then the first value of port "main.d.out" is 2 at the tag (0 ms, 0)

  @obligation:rule-success.PhysicalConnectionDelivers @obligation:rule-entity-creation.PhysicalConnectionDelivers.1
  Scenario: rule PhysicalConnectionDelivers — a physical connection delivers at a later tag
    Given a source that sends 42 at startup over a physical connection
    When the program runs in fast mode with timeout 1 s
    Then the linked receiver gets 42 at a tag after (0 ms, 0)

  @obligation:rule-success.PhysicalConnectionDelivers
  Scenario: rule PhysicalConnectionDelivers — a physical connection with a delay delivers at least that delay later
    Given a source that sends 42 at startup over a physical connection after 5 ms
    When the program runs in fast mode with timeout 1 s
    Then the linked receiver gets 42 at a tag after (5 ms, 0)

  @obligation:rule-failure.PhysicalConnectionDelivers.1
  Scenario: rule PhysicalConnectionDelivers — in real time, a direct connection still delivers at the sending tag
    Given a source that sends 42 at startup over a direct connection
    When the program runs in real time with timeout 20 ms
    Then the linked receiver gets 42 at the tag (0 ms, 0)

  @obligation:invariant.DelayedMessagesArriveLater
  Scenario: invariant DelayedMessagesArriveLater — a delayed connection always delivers at the delayed tag
    Then for every delay from 0 ms to 5 ms, a connection after the delay delivers at the delayed tag

  @obligation:invariant.FanOutDeliversOneValueAtOneTag
  Scenario: invariant FanOutDeliversOneValueAtOneTag — one output connected to two inputs
    Given an output that sends 9 at startup to two receivers
    When the program runs in fast mode with timeout 10 ms
    Then both receivers get 9 at the tag (0 ms, 0)

  @obligation:invariant.FanOutDeliversOneValueAtOneTag
  Scenario: invariant FanOutDeliversOneValueAtOneTag — broadcast repeats one output on every channel of a multiport
    Given an output that sends 9 at startup, broadcast to a multiport of width 3
    When the program runs in fast mode with timeout 10 ms
    Then the multiport receives "9,9,9" at the tag (0 ms, 0)

  @obligation:rule-success.PortsAreAbsentAtTheNextTag
  Scenario: rule PortsAreAbsentAtTheNextTag — a value is present only at its tag
    Given an output that sends 9 at startup to a reader that looks every 10 ms
    When the program runs in fast mode with timeout 20 ms
    Then the reader sees "9, absent, absent"
