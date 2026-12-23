package replay.tool.coverage

import cats.effect.{IO, Resource}
import io.circe.parser.decode
import org.typelevel.log4cats.slf4j.Slf4jLogger
import replay.domain.Description
import replay.tool.settings.ReplaySettings

import java.lang.ProcessBuilder.Redirect
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

/** The short-lived JVM that asks an image's adapter for its description. */
private[coverage] object DescribeJvm:

  private val logger = Slf4jLogger.getLogger[IO]

  /** @return
    *   none when the JVM did not end well within the deadline or wrote no description; the log says which
    */
  def describe(settings: ReplaySettings)(imageFolder: Path, handler: String): IO[Option[Description]] =
    outputFile.use: output =>
      exitCode(settings, DescribeCommand.line(settings.engineClassPath, imageFolder, handler, output)).flatMap:
        case Some(0) =>
          IO.blocking(String(Files.readAllBytes(output), UTF_8))
            .map(decode[Description])
            .flatMap:
              case Right(description) => IO.pure(Some(description))
              case Left(_) => failed("unreadable description")
        case Some(code) => failed(s"exit code $code")
        case None => failed("deadline")

  private val outputFile: Resource[IO, Path] =
    Resource.make(IO.blocking(Files.createTempFile("description", ".json")))(file => IO.blocking(Files.delete(file)))

  /** None when the deadline passed first. The process is gone when this ends, whichever way it ends. Its output goes to
    * the null device: adapter code may print anything.
    */
  private def exitCode(settings: ReplaySettings, command: List[String]): IO[Option[Int]] =
    val start = IO.blocking:
      ProcessBuilder(command.asJava).redirectOutput(Redirect.DISCARD).redirectError(Redirect.DISCARD).start()
    Resource
      .make(start)(process => IO.blocking(process.destroyForcibly()).void)
      .use(process => IO.interruptible(process.waitFor()).map(Option(_)).timeoutTo(settings.describeDeadline, IO.none))

  private def failed(why: String): IO[Option[Description]] = logger.warn(s"describe failed: $why").as(None)
