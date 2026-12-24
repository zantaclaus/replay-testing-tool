package replay.engine

import io.circe.syntax.*
import replay.engine.image.Describe
import replay.protocol.{Described, EngineCommand}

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

      case List(EngineCommand.Describe, EngineCommand.Image, folder, output, handler) =>
        write(Describe.image(Path.of(folder), handler), output)

      case _ => sys.exit(UsageError)

  private def write(described: Described, output: String): Unit =
    val _ = Files.writeString(Path.of(output), described.asJson.noSpaces)
    sys.exit(if described.failures.isEmpty then NoFault else Faults)
