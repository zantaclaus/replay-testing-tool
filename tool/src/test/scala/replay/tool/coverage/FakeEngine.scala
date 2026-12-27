package replay.tool.coverage

import cats.effect.{IO, Resource}
import fs2.io.file.Files as TemporaryFiles
import io.circe.syntax.*
import replay.domain.Description
import replay.protocol.{Described, DescribedHandler, EngineCommand}

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

/** Stands in for the engine's `describe`: a main class of the engine's name, in a jar, started as the real one is.
  *
  * It notes its process id and the names of its environment variables in the image folder, then answers with whatever
  * the image folder holds as the answer. The handler `hangs` never ends and the handler `crashes` exits with an error.
  * Its exit status says, as the engine's does, whether the answer holds a failure.
  */
object FakeEngine:

  private val main =
    s"""package replay.engine;
       |
       |import java.nio.file.*;
       |
       |public final class Main {
       |  public static void main(String[] arguments) throws Exception {
       |    if (!arguments[0].equals("${EngineCommand.Describe}") || !arguments[1].equals("${EngineCommand.Image}"))
       |      System.exit(64);
       |    Path imageFolder = Path.of(arguments[2]);
       |    Path output = Path.of(arguments[3]);
       |    String handler = arguments[4];
       |    Files.writeString(imageFolder.resolve("describe-runs"), ProcessHandle.current().pid() + "\\n",
       |        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
       |    Files.write(imageFolder.resolve("describe-environment"), System.getenv().keySet());
       |    if (handler.equals("hangs")) Thread.sleep(Long.MAX_VALUE);
       |    if (handler.equals("crashes")) System.exit(3);
       |    Files.copy(imageFolder.resolve("description.json"), output, StandardCopyOption.REPLACE_EXISTING);
       |    if (Files.readString(output).contains("\\"fault\\"")) System.exit(${EngineCommand.Faults});
       |  }
       |}
       |""".stripMargin

  /** A folder to start `describe` on, as the engine class path. */
  val classPath: Resource[IO, Path] =
    TemporaryFiles[IO].tempDirectory
      .map(_.toNioPath)
      .evalMap: folder =>
        IO.blocking:
          val classes = Files.createDirectories(folder.resolve("classes"))
          val jars = Files.createDirectories(folder.resolve("jars"))
          JavaCode.compile(Map("replay/engine/Main.java" -> main), folder.resolve("sources"), classes)
          JavaCode.jar(jars.resolve("engine.jar"), classes)(_ => true)
          jars

  /** An image folder that holds nothing but the answer `describe` will give. */
  def imageDescribedAs(answer: String): Resource[IO, Path] =
    TemporaryFiles[IO].tempDirectory
      .map(_.toNioPath)
      .evalTap(folder => IO.blocking(Files.writeString(folder.resolve("description.json"), answer)))

  def imageDescribedAs(description: Description): Resource[IO, Path] = imageDescribedAs(answerOf(description))

  /** What the engine's `describe` writes for an image with this one handler. */
  def answerOf(description: Description): String =
    val handler = DescribedHandler(adapter = "com.example.Replay", description)
    Described(adapterApi = 1, List(handler), failures = Nil).asJson.noSpaces

  /** The names of the environment variables the last `describe` JVM on the image folder had. */
  def environment(imageFolder: Path): IO[Set[String]] =
    IO.blocking(Files.readAllLines(imageFolder.resolve("describe-environment")).asScala.toSet)

  /** The process ids of the `describe` JVMs that ran on the image folder, in order. */
  def runs(imageFolder: Path): IO[List[Long]] = IO.blocking:
    val noted = imageFolder.resolve("describe-runs")
    if Files.exists(noted) then Files.readAllLines(noted).asScala.toList.map(_.toLong) else Nil
