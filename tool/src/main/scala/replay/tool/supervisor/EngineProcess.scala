package replay.tool.supervisor

import cats.effect.{IO, Resource}

import java.lang.ProcessBuilder.Redirect
import scala.concurrent.duration.FiniteDuration
import scala.jdk.CollectionConverters.*

/** A JVM that runs code of an image, as a process.
  *
  * @param exited
  *   waits for the process to end and gives its exit code
  */
private[tool] final case class EngineProcess(exited: IO[Int], kill: IO[Unit])

private[tool] object EngineProcess:

  /** Starts the process with only the environment given, so that handler code is not handed the tool's settings. That
    * does not keep them from code that goes looking: the process runs as the tool's own user. Its stdout and stderr go
    * to the null device: handler code may print recorded values, and a pipe nobody reads fills up and blocks the
    * writer. When released the process is killed.
    */
  def start(
      command: List[String],
      environment: Map[String, String],
      stopDeadline: FiniteDuration
  ): Resource[IO, EngineProcess] =
    Resource
      .make(IO.blocking(spawn(command, environment)).map(over))(process =>
        process.kill *> process.exited.void.timeoutTo(stopDeadline, IO.unit)
      )

  private def spawn(command: List[String], environment: Map[String, String]): Process =
    val builder = ProcessBuilder(command.asJava).redirectOutput(Redirect.DISCARD).redirectError(Redirect.DISCARD)
    builder.environment.clear()
    builder.environment.putAll(environment.asJava)
    builder.start()

  private def over(process: Process): EngineProcess =
    EngineProcess(
      exited = IO.fromCompletableFuture(IO(process.onExit())).map(_.exitValue),
      kill = IO(process.destroyForcibly()).void
    )
