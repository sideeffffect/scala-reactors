package reactors

import munit.FunSuite
import LfOptions.FederationRole

class LfOptionsSuite extends FunSuite:

  test("federation roles: default all, --rti, --federate by index or name; other flags stay"):
    assertEquals(LfOptions.federationRole(List("-f")), Right(FederationRole.All -> List("-f")))
    assertEquals(
      LfOptions.federationRole(List("--rti", "-k")),
      Right(FederationRole.Rti -> List("-k"))
    )
    assertEquals(
      LfOptions.federationRole(List("-f", "--federate", "sink", "--trace")),
      Right(FederationRole.Federate("sink") -> List("-f", "--trace"))
    )
    assert(LfOptions.federationRole(List("--rti", "--federate", "0")).isLeft)
    assert(LfOptions.federationRole(List("--federate")).isLeft)

  test("federate index: by index or instance name"):
    val asm = Assembly.of(FedPrograms.Pipeline(Coordination.Decentralized))
    assertEquals(LfOptions.federateIndex(asm, "2"), Right(2))
    assertEquals(LfOptions.federateIndex(asm, "relay"), Right(1))
    assert(LfOptions.federateIndex(asm, "nope").left.exists(_.contains("src, relay, sink")))
