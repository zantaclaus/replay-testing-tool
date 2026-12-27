package replay.tool.settings

import cats.syntax.all.*
import replay.tool.settings.Environment.*

import java.nio.file.Path
import scala.concurrent.duration.{DurationInt, FiniteDuration}

/** How hours are replayed, and the replay JVM that replays them.
  *
  * @param lanes
  *   runs replayed at once, for every replay this instance starts
  * @param hoursInFlight
  *   hours one instance keeps in its replay JVM at once
  * @param runTimeLimit
  *   a run that takes longer is a `timeout`
  * @param maxNonMatchRuns
  *   non-Match runs kept per hour; all of them are counted
  * @param engineClassPath
  *   the folder of jars the replay JVM starts on, before the image's own
  * @param readyDeadline
  *   from starting the replay JVM to its `Ready`
  * @param readDeadline
  *   added to the run time limit: a replay JVM none of whose attempts moves for that long is lost. An attempt does not
  *   move while the JVM waits for the bucket, so one S3 call has to end sooner
  * @param stopDeadline
  *   the wait for `HourCancelled`, and for the process to exit after `Shutdown`
  * @param describeDeadline
  *   the whole life of the short-lived JVM that reads a description
  */
final case class ReplaySettings(
    lanes: Int,
    hoursInFlight: Int,
    runTimeLimit: FiniteDuration,
    maxNonMatchRuns: Int,
    jvmHeap: ByteSize,
    engineClassPath: Path,
    jacocoAgent: Path,
    readyDeadline: FiniteDuration,
    readDeadline: FiniteDuration,
    stopDeadline: FiniteDuration,
    describeDeadline: FiniteDuration
)

object ReplaySettings:

  private[settings] def read(env: Environment): Read[ReplaySettings] = (
    env.optional("REPLAY_LANES", 4)(wholeNumber(from = 1, to = 64)),
    env.optional("REPLAY_HOURS_IN_FLIGHT", 2)(wholeNumber(from = 1, to = 8)),
    env.optional("REPLAY_RUN_TIME_LIMIT", 30.seconds)(duration),
    env.optional("REPLAY_MAX_NON_MATCH_RUNS", 10_000)(wholeNumber(from = 1, to = 1_000_000)),
    env.optional("REPLAY_JVM_HEAP", ByteSize.gigabytes(2))(size(atLeast = ByteSize.megabytes(256))),
    env.optional("REPLAY_ENGINE_CLASS_PATH", Path.of("/opt/replay/engine"))(path),
    env.optional("REPLAY_JACOCO_AGENT", Path.of("/opt/replay/jacocoagent.jar"))(path),
    env.optional("REPLAY_JVM_READY_DEADLINE", 1.minute)(duration),
    env.optional("REPLAY_JVM_READ_DEADLINE", 2.minutes)(duration),
    env.optional("REPLAY_JVM_STOP_DEADLINE", 10.seconds)(duration),
    env.optional("REPLAY_DESCRIBE_DEADLINE", 1.minute)(duration)
  ).mapN(ReplaySettings.apply)
