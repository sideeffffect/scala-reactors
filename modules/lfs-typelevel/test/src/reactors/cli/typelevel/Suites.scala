package reactors.cli.typelevel

import reactors.lf.LfParser

class TypelevelToolsSuite extends reactors.tools.ToolsSuite:
  given parser: LfParser = reactors.lf.typelevel.Parser

class TypelevelDifferentialPropertySuite extends reactors.tools.DifferentialPropertySuite:
  given parser: LfParser = reactors.lf.typelevel.Parser
