package replay.tool.settings

import cats.data.NonEmptyList
import cats.syntax.all.*
import replay.tool.settings.Environment.*

import java.nio.file.Path
import scala.concurrent.duration.{DurationInt, FiniteDuration}

/** Everything that can be set, read once at the start from the environment and nowhere else.
  *
  * @param webDir
  *   the folder of the built pages
  * @param examplesPerGroup
  *   example runs the report keeps for each group
  * @param keepReplays
  *   how long an ended replay and its report are kept; none for ever
  * @param buildCommit
  *   the commit the running tool was built from, for the log
  */
final case class Settings(
    httpPort: Int,
    webDir: Path,
    database: DatabaseSettings,
    registry: RegistrySettings,
    bucket: BucketSettings,
    warehouse: WarehouseSettings,
    replay: ReplaySettings,
    queue: QueueSettings,
    imageCache: ImageCacheSettings,
    speedTest: SpeedTestSettings,
    examplesPerGroup: Int,
    keepReplays: Option[FiniteDuration],
    buildCommit: String
)

object Settings:

  /** What a kept non-Match run is counted as: its reason and up to twenty differences, each a path of some length. */
  private val KeptRun = ByteSize.bytes(4 * 1024)

  /** Every wrong or missing variable is reported, not only the first.
    *
    * @param heap
    *   the heap this process runs with, which bounds what the speed test and the hours in flight may hold
    */
  def load(variables: Map[String, String], heap: ByteSize): Either[NonEmptyList[SettingsError], Settings] =
    val env = Environment(variables)
    val bucket = BucketSettings.read(env)
    val replay = ReplaySettings.read(env)
    val settings = (
      env.optional("HTTP_PORT", 8080)(wholeNumber(from = 1, to = 65535)),
      env.optional("WEB_DIR", Path.of("/opt/replay/web"))(path),
      DatabaseSettings.read(env),
      RegistrySettings.read(env),
      bucket,
      WarehouseSettings.read(env),
      replay,
      QueueSettings.read(env),
      ImageCacheSettings.read(env),
      SpeedTestSettings.read(env, heap),
      env.optional("REPORT_EXAMPLES_PER_GROUP", 100)(wholeNumber(from = 1, to = 1000)),
      env.ifSet("REPLAY_KEEP_FOR")(durationUpTo(3650.days)),
      env.optional("BUILD_COMMIT", "unknown")(name)
    ).mapN(Settings.apply)
    // Checked only where both sides are valid on their own: a value that is already reported is not reported twice.
    val crossChecks = replay.toOption.traverse_(keptRunsFit(_, heap)) *>
      (bucket.toOption, replay.toOption).tupled.traverse_(callEndsBeforeStall)
    (settings <* crossChecks).toEither.leftMap(_.toNonEmptyList)

  /** The kept runs of every hour in flight are in the tool's heap until the hour is saved. */
  private def keptRunsFit(replay: ReplaySettings, heap: ByteSize): Read[Unit] =
    val atOnce = ByteSize.bytes(KeptRun.toBytes * replay.maxNonMatchRuns * replay.hoursInFlight)
    if Ordering[ByteSize].lteq(atOnce, heap.half) then ().validNec
    else
      SettingsError(
        "REPLAY_MAX_NON_MATCH_RUNS",
        "times REPLAY_HOURS_IN_FLIGHT must fit in half the heap of the tool, at 4 KiB a run"
      ).invalidNec

  /** Else a bucket that is slow to answer would be taken for a replay JVM that hangs. */
  private def callEndsBeforeStall(bucket: BucketSettings, replay: ReplaySettings): Read[Unit] =
    if bucket.access.timeouts.total < replay.runTimeLimit + replay.readDeadline then ().validNec
    else
      SettingsError(
        "BUCKET_CALL_TIMEOUT",
        "must be shorter than REPLAY_RUN_TIME_LIMIT and REPLAY_JVM_READ_DEADLINE together"
      ).invalidNec
