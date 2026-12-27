package replay.imagebuild

import java.nio.file.Path

/** A jar of the handler's build and its path under the jars layer. */
final case class ImageJar(path: String, file: Path)

object ImageJar:

  /** Each jar under its file name. Jars of two organisations may share one: the first keeps the name, and a later one
    * goes into a folder named after its place in the list.
    */
  def placed(jars: List[Path]): List[ImageJar] =
    val names = jars.map(_.getFileName.toString)
    jars.zip(names).zipWithIndex.map { case ((jar, name), place) =>
      ImageJar(if names.indexOf(name) == place then name else s"$place/$name", jar)
    }
