package reactors.cli.typelevel

import reactors.lf.LfParser

class TypelevelCliSuite extends reactors.cli.CliContract:
  def lfs = Main.lfs
  def runtime = "reactors.typelevel"

class TypelevelToolsSuite extends reactors.tools.ToolsSuite:
  given parser: LfParser = reactors.lf.typelevel.Parser

class TypelevelDifferentialPropertySuite extends reactors.tools.DifferentialPropertySuite:
  given parser: LfParser = reactors.lf.typelevel.Parser
