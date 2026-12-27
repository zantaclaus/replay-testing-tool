package replay.imagebuild

import java.nio.file.{Files, Path}
import java.time.temporal.ChronoUnit.SECONDS
import java.time.{Duration, Instant}
import scala.jdk.StreamConverters.*
import scala.util.Using

/** The command a handler repository's CI runs once its jars are built: checks the adapters, builds the replay image and
  * pushes it. It prints the pushed image on success and one line per thing to fix otherwise.
  */
object Main:

  val Pushed = 0
  val Failed = 1
  val UsageError = 64

  private val connectTimeout = Duration.ofSeconds(10)

  // One request uploads a whole layer, and the jars of a handler can be hundreds of megabytes.
  private val requestTimeout = Duration.ofMinutes(10)

  def main(arguments: Array[String]): Unit = sys.exit(run(arguments.toList, sys.env))

  /** The exit status. */
  private[imagebuild] def run(arguments: List[String], environment: Map[String, String]): Int =
    Options.parse(arguments, environment) match
      case Left(problem) =>
        Console.err.println(s"$problem\n\n${Options.usage}")
        UsageError
      case Right(options) =>
        val folder = Files.createTempDirectory("image-build")
        try
          pushed(options, folder) match
            case Left(toFix) =>
              toFix.foreach(Console.err.println)
              Failed
            case Right(image) =>
              println(s"pushed ${options.repository} as ${options.tags.mkString(" and ")}, digest ${image.digest.text}")
              Pushed
        finally delete(folder)

  private def pushed(options: Options, folder: Path): Either[List[String], BuiltImage] =
    val builtAt = options.builtAt.getOrElse(Instant.now().truncatedTo(SECONDS))
    val registry =
      new Registry(options.registry, options.repository, options.credentials, connectTimeout, requestTimeout)
    for
      image <- ImageBuild.image(options.build, builtAt, folder).left.map(_.lines)
      _ <- registry.push(image, options.tags).left.map(failure => List(failure.message))
    yield image

  private def delete(folder: Path): Unit =
    Using.resource(Files.list(folder))(_.toScala(List)).foreach(Files.delete)
    Files.delete(folder)
