package replay.tool.supervisor

import cats.effect.{IO, Resource}
import replay.protocol.AttemptId
import replay.tool.settings.{BucketSettings, ReplaySettings}
import replay.tool.supervisor.HourOutcome.{JvmEnded, JvmLost}

import java.nio.file.Path
import scala.concurrent.duration.FiniteDuration

/** A running replay JVM, bound to one replay.
  *
  * @param startHour
  *   asks for an attempt; several may be in flight. On a JVM that has ended, the attempt ends at once the same way
  * @param cancel
  *   returns when the attempt's slot is free. A JVM that does not free it within the stop deadline is killed, and its
  *   other attempts end as `jvm lost`. An attempt that is not in flight needs no cancelling
  * @param ended
  *   why the JVM replays nothing more; none while it can
  * @param agentDropped
  *   coverage was asked for, but the JVM only started without the agent
  */
final case class ReplayJvm(
    startHour: (attempt: AttemptId, runTimeLimit: FiniteDuration, maxNonMatchRuns: Int) => IO[HourAttempt],
    cancel: AttemptId => IO[Unit],
    ended: IO[Option[JvmEnded]],
    agentDropped: Boolean
)

object ReplayJvm:

  /** Starts the JVM and waits for its `Ready` under the ready deadline. A JVM that fails to start is still handed out,
    * as one that has ended, so that each hour of its replay learns why. When released, the JVM is asked to shut down
    * and is killed if it has not exited within the stop deadline.
    */
  def start(replay: BoundReplay, settings: ReplaySettings, bucket: BucketSettings): Resource[IO, ReplayJvm] =
    orWithoutAgent(replay.agentOption): agentOption =>
      launch(
        JvmCommand.of(replay.copy(agentOption = agentOption), settings, _),
        JvmCommand.environment(bucket),
        settings
      )

  /** @param command
    *   the command line of a JVM that connects to the socket at the path given
    */
  private[supervisor] def launch(
      command: Path => List[String],
      environment: Map[String, String],
      settings: ReplaySettings
  ): Resource[IO, ReplayJvm] =
    for
      listening <- EngineSocket.listen
      process <- EngineProcess.start(command(listening.path), environment, settings.stopDeadline)
      jvm <- over(listening.accept, process, settings)
    yield jvm

  private[supervisor] def over(
      accept: IO[EngineSocket],
      process: EngineProcess,
      settings: ReplaySettings
  ): Resource[IO, ReplayJvm] =
    for
      client <- Resource.eval(EngineClient(process, settings))
      _ <- client.supervise(accept).background
      _ <- Resource.eval(client.awaitStart)
      _ <- Resource.onFinalize(client.shutdown)
    yield ReplayJvm(client.startHour, client.cancel, client.ended, agentDropped = false)

  /** A JVM that dies before `Ready` with the agent on is started once more without it. */
  private[supervisor] def orWithoutAgent(agentOption: Option[String])(
      launch: Option[String] => Resource[IO, ReplayJvm]
  ): Resource[IO, ReplayJvm] =
    agentOption.fold(launch(None)): option =>
      Resource
        .makeFull[IO, (ReplayJvm, IO[Unit])](poll =>
          poll(launch(Some(option)).allocated).flatMap: (jvm, release) =>
            jvm.ended.flatMap:
              case Some(JvmLost(JvmLoss.Exited | JvmLoss.SocketClosed)) =>
                release *> poll(launch(None).allocated)
                  .map((without, releaseIt) => (without.copy(agentDropped = true), releaseIt))
              case _ => IO.pure((jvm, release))
        )(_._2)
        .map(_._1)
