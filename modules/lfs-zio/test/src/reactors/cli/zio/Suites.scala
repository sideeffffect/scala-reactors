package reactors.cli.zio

class ZioCliSuite extends reactors.cli.CliContract:
  def lfs = Main.lfs
  def runtime = "reactors.zio"
