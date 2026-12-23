package replay.engine

import io.circe.syntax.*
import replay.engine.image.{Describe, Described}

import java.io.File
import java.nio.file.{Files, Path}

/** The entry of the replay JVM and of `describe`. Nothing is ever printed: what a mode has to say goes to the socket or
  * to the file it was given.
  *
  * {{{
  * replay <socket> <image folder> <handler> <lanes>            the bucket comes through BUCKET_* variables
  * describe image <image folder> <output file> [handler]
  * describe class-path <class path> <output file> [handler]
  * }}}
  */
object Main:

  val NoFault = 0
  val Faults = 1
  val UsageError = 64

  def main(arguments: Array[String]): Unit =
    arguments.toList match
      case List("replay", socket, imageFolder, handler, lanesText) =>
        val started =
          for
            lanes <- lanesText.toIntOption.filter(_ >= 1)
            bucket <- Bucket.from(sys.env)
          yield ReplayMode.run(Path.of(socket), Path.of(imageFolder), handler, lanes, bucket)
        if started.isEmpty then sys.exit(UsageError)

      case "describe" :: "image" :: folder :: output :: handler if handler.sizeIs <= 1 =>
        write(Describe.image(Path.of(folder), handler.headOption), output)

      case "describe" :: "class-path" :: classPath :: output :: handler if handler.sizeIs <= 1 =>
        val entries = classPath.split(File.pathSeparator).toList.filter(_.nonEmpty).map(Path.of(_))
        write(Describe.classPath(entries, handler.headOption), output)

      case _ => sys.exit(UsageError)

  private def write(described: Described, output: String): Unit =
    val _ = Files.writeString(Path.of(output), described.asJson.noSpaces)
    sys.exit(if described.failures.isEmpty then NoFault else Faults)
