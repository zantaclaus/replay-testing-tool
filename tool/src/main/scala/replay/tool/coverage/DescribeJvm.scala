package replay.tool.coverage

import cats.effect.{IO, Resource}
import io.circe.parser.decode
import org.typelevel.log4cats.slf4j.Slf4jLogger
import replay.domain.Description
import replay.protocol.{Described, EngineCommand}
import replay.tool.settings.ReplaySettings
import replay.tool.supervisor.{EngineProcess, JvmCommand}

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.util.Using

/** The short-lived JVM that asks an image's adapter for its description: the engine's `describe`, as
  * [[replay.protocol.EngineCommand]] says it is started.
  */
private[coverage] object DescribeJvm:

  private val logger = Slf4jLogger.getLogger[IO]

  /** @return
    *   none when the JVM did not end within the deadline or wrote no description; the log says why
    */
  def describe(settings: ReplaySettings)(imageFolder: Path, handler: String): IO[Option[Description]] =
    outputFile.use: output =>
      exitCode(settings, command(settings, imageFolder, handler, output)).flatMap:
        case Some(code @ (EngineCommand.NoFault | EngineCommand.Faults)) =>
          written(output).flatMap:
            case Some(text) =>
              decode[Described](text) match
                case Right(described) => descriptionOf(handler, described)
                case Left(_) => failed(s"exit code $code, unreadable description")
            case None => failed("description too large")
        case Some(code) => failed(s"exit code $code")
        case None => failed("deadline")

  /** The faults are fixed words and names of classes, never a message of the adapter's code. */
  private def descriptionOf(handler: String, described: Described): IO[Option[Description]] =
    described.handlers.map(_.description).find(_.handler == handler) match
      case Some(description) if described.failures.isEmpty => IO.pure(Some(description))
      case _ if described.failures.isEmpty => failed("described another handler")
      case _ => failed(described.failures.map(_.text).mkString("; "))

  /** A description is a few names, a scope and the rules. The adapter's code decides how long they are. */
  private[coverage] val MaxOutputBytes = 4 * 1024 * 1024

  /** None when more than a description ever takes was written. */
  private def written(output: Path): IO[Option[String]] =
    IO.blocking(Using.resource(Files.newInputStream(output))(_.readNBytes(MaxOutputBytes + 1)))
      .map(bytes => Option.when(bytes.length <= MaxOutputBytes)(String(bytes, UTF_8)))

  /** Loading an adapter and asking it a few questions takes little. Without a limit the JVM would take a quarter of the
    * machine's memory, beside the replay JVM.
    */
  private val Heap = "-Xmx256m"

  /** The adapter's code runs in this JVM too, so it gets the flags of the replay JVM. */
  private[coverage] def command(
      settings: ReplaySettings,
      imageFolder: Path,
      handler: String,
      output: Path
  ): List[String] =
    List(JvmCommand.java, Heap) ++ JvmCommand.safetyFlags ++ JvmCommand.engineClassPath(settings) ++
      List(EngineCommand.MainClass) ++
      EngineCommand.describeImage(imageFolder.toString, output.toString, handler)

  private val outputFile: Resource[IO, Path] =
    Resource.make(IO.blocking(Files.createTempFile("description", ".json")))(file => IO.blocking(Files.delete(file)))

  /** None when the deadline passed first. The process is gone when this ends, whichever way it ends. Describing needs
    * no variable, so the JVM gets none.
    */
  private def exitCode(settings: ReplaySettings, command: List[String]): IO[Option[Int]] =
    EngineProcess
      .start(command, environment = Map.empty, settings.stopDeadline)
      .use(_.exited.map(Option(_)).timeoutTo(settings.describeDeadline, IO.none))

  private def failed(why: String): IO[Option[Description]] = logger.warn(s"describe failed: $why").as(None)
