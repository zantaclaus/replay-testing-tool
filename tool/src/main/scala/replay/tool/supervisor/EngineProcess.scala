package replay.tool.supervisor

import cats.effect.{IO, Resource}

import java.lang.ProcessBuilder.Redirect
import scala.concurrent.duration.FiniteDuration
import scala.jdk.CollectionConverters.*

/** The replay JVM as a process. */
private[supervisor] final case class EngineProcess(exited: IO[Unit], kill: IO[Unit])

private[supervisor] object EngineProcess:

  /** Starts the process with only the environment given, so that nothing of the tool's own reaches handler code. Its
    * stdout and stderr go to the null device: handler code may print recorded values, and a pipe nobody reads fills up
    * and blocks the writer. When released the process is killed.
    */
  def start(
      command: List[String],
      environment: Map[String, String],
      stopDeadline: FiniteDuration
  ): Resource[IO, EngineProcess] =
    Resource
      .make(IO.blocking(spawn(command, environment)).map(over))(process =>
        process.kill *> process.exited.timeoutTo(stopDeadline, IO.unit)
      )

  private def spawn(command: List[String], environment: Map[String, String]): Process =
    val builder = ProcessBuilder(command.asJava).redirectOutput(Redirect.DISCARD).redirectError(Redirect.DISCARD)
    builder.environment.clear()
    builder.environment.putAll(environment.asJava)
    builder.start()

  private def over(process: Process): EngineProcess =
    EngineProcess(
      exited = IO.fromCompletableFuture(IO(process.onExit())).void,
      kill = IO(process.destroyForcibly()).void
    )
