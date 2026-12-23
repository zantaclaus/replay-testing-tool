package replay.engine.fixture

import replay.engine.Main

import java.io.File
import java.nio.file.{Files, Path}
import java.util.concurrent.TimeUnit
import scala.concurrent.duration.FiniteDuration
import scala.jdk.CollectionConverters.*

/** The engine's `Main` in a JVM of its own, on this JVM's class path. What it prints is kept, so a test can show that
  * it prints nothing.
  */
final class ChildJvm private (process: Process, printed: Path) extends AutoCloseable:

  /** The exit status, when the JVM ends within the time given. */
  def exitStatus(within: FiniteDuration): Option[Int] =
    Option.when(process.waitFor(within.toMillis, TimeUnit.MILLISECONDS))(process.exitValue)

  def output: String = Files.readString(printed)

  def close(): Unit =
    val _ = process.destroyForcibly()

object ChildJvm:

  /** The JaCoCo agent jar, which the build puts on the test class path. */
  def jacocoAgent: Path =
    classPath.map(Path.of(_)).find(_.getFileName.toString.startsWith("org.jacoco.agent")).get

  def start(
      arguments: List[String],
      environment: Map[String, String] = Map.empty,
      jvmOptions: List[String] = Nil
  ): ChildJvm =
    val printed = Files.createTempFile("engine", ".out")
    val javaBinary = Path.of(System.getProperty("java.home"), "bin", "java").toString
    val mainClass = Main.getClass.getName.stripSuffix("$")
    val command =
      List(javaBinary, "-Xmx256m") ++ jvmOptions ++ List(
        "-cp",
        classPath.mkString(File.pathSeparator),
        mainClass
      ) ++ arguments
    val builder = new ProcessBuilder(command.asJava).redirectErrorStream(true).redirectOutput(printed.toFile)
    builder.environment.putAll(environment.asJava)
    new ChildJvm(builder.start(), printed)

  private def classPath: List[String] = System.getProperty("java.class.path").split(File.pathSeparator).toList
