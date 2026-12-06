package reactors

import reactors.typelevel.Runtime

import munit.CatsEffectSuite

class RuntimeSuite extends CatsEffectSuite:

  private val fast = RunConfig(fast = true, timeout = Some(3.sec))

  private def ms(n: Long) = Tag(n * 1000000L, 0)
  private def at(t: Long, m: Long) = Tag(t, m)

