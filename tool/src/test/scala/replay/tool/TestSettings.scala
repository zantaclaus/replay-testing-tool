package replay.tool

import replay.tool.settings.{ByteSize, QueueSettings, ReplaySettings}

import java.nio.file.Path
import scala.concurrent.duration.{Duration, DurationInt}

/** The settings tests run with. A test that depends on one of them says which with `copy`. */
object TestSettings:

  val replay: ReplaySettings = ReplaySettings(
    lanes = 4,
    hoursInFlight = 2,
    runTimeLimit = 30.seconds,
    maxNonMatchRuns = 10_000,
    jvmHeap = ByteSize.megabytes(256),
    engineClassPath = Path.of("/opt/replay/engine"),
    jacocoAgent = Path.of("/opt/replay/jacocoagent.jar"),
    readyDeadline = 1.minute,
    readDeadline = 30.seconds,
    stopDeadline = 10.seconds,
    describeDeadline = 1.minute
  )

  /** No pause before a retry, so that a test which fails an hour can claim it again at once. */
  val queue: QueueSettings =
    QueueSettings(
      hourAttempts = 3,
      lease = 30.seconds,
      heartbeat = 10.seconds,
      poll = 2.seconds,
      retryPause = Duration.Zero,
      outageLimit = 1.hour
    )
