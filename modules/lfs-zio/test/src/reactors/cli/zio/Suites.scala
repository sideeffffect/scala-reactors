package reactors.cli.zio

import reactors.lf.LfParser

class ZioToolsSuite extends reactors.tools.ToolsSuite:
  given parser: LfParser = reactors.lf.zio.Parser

class ZioDifferentialPropertySuite extends reactors.tools.DifferentialPropertySuite:
  given parser: LfParser = reactors.lf.zio.Parser
