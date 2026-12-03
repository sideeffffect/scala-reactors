package reactors.cli.typelevel

import reactors.cli.Lfs

/** `lfs-typelevel`: the `lfs` tool with the typelevel LF parser and runtime. */
object Main:
  val lfs: Lfs = Lfs("lfs-typelevel", reactors.lf.typelevel.Parser, "reactors.typelevel")

  def main(args: Array[String]): Unit = lfs.main(args)
