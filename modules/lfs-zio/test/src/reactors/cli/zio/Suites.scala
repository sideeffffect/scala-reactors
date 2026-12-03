package reactors.cli.zio

import reactors.lf.LfParser

class ZioCliSuite extends reactors.cli.CliContract:
  def lfs = Main.lfs
  def runtime = "reactors.zio"

class ZioToolsSuite extends reactors.tools.ToolsSuite:
  given parser: LfParser = reactors.lf.zio.Parser

class ZioDifferentialPropertySuite extends reactors.tools.DifferentialPropertySuite:
  given parser: LfParser = reactors.lf.zio.Parser
