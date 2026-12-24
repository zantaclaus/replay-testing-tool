package replay.engine

import io.circe.syntax.*
import replay.engine.image.Describe
import replay.protocol.{Described, EngineCommand}

import java.io.File
import java.nio.file.{Files, Path}

/** The entry of the replay JVM and of `describe`, started as [[replay.protocol.EngineCommand]] says. Nothing is ever
  * printed: what a mode has to say goes to the socket or to the file it was given.
  */
object Main:

  val NoFault = 0
  val Faults = 1
  val UsageError = 64

  def main(arguments: Array[String]): Unit =
    arguments.toList match
      case List(EngineCommand.Replay, socket, imageFolder, handler, lanesText) =>
        val started =
          for
            lanes <- lanesText.toIntOption.filter(_ >= 1)
            bucket <- Bucket.from(sys.env)
          yield ReplayMode.run(Path.of(socket), Path.of(imageFolder), handler, lanes, bucket)
        if started.isEmpty then sys.exit(UsageError)

      case EngineCommand.Describe :: EngineCommand.Image :: folder :: output :: handler if handler.sizeIs <= 1 =>
        write(Describe.image(Path.of(folder), handler.headOption), output)

      case EngineCommand.Describe :: EngineCommand.ClassPath :: classPath :: output :: handler if handler.sizeIs <= 1 =>
        val entries = classPath.split(File.pathSeparator).toList.filter(_.nonEmpty).map(Path.of(_))
        write(Describe.classPath(entries, handler.headOption), output)

      case _ => sys.exit(UsageError)

  private def write(described: Described, output: String): Unit =
    val _ = Files.writeString(Path.of(output), described.asJson.noSpaces)
    sys.exit(if described.failures.isEmpty then NoFault else Faults)
