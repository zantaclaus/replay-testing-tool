package replay.tool.coverage

import java.io.File
import java.nio.file.Path

/** How the engine's `describe` is started. The engine's main class reads its arguments in this order and writes the
  * description, as JSON, to the output file.
  */
object DescribeCommand:

  val mainClass = "replay.engine.Main"
  val describe = "describe"

  /** `java -cp <every jar of the engine class path> replay.engine.Main describe <image folder> <handler> <output file>`
    */
  def line(engineClassPath: Path, imageFolder: Path, handler: String, outputFile: Path): List[String] =
    List(
      Path.of(sys.props("java.home"), "bin", "java").toString,
      "-cp",
      s"$engineClassPath${File.separator}*",
      mainClass,
      describe,
      imageFolder.toString,
      handler,
      outputFile.toString
    )
