package reactors.cli.zio

import reactors.cli.Lfs

/** `lfs-zio`: the `lfs` tool with the zio LF parser and runtime. */
object Main:
  val lfs: Lfs = Lfs("lfs-zio", reactors.lf.zio.Parser, "reactors.zio")

  def main(args: Array[String]): Unit = lfs.main(args)
