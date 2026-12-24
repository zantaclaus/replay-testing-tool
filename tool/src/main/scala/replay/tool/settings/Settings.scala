package replay.tool.settings

import cats.data.NonEmptyList
import cats.syntax.all.*
import replay.tool.settings.Environment.*

import java.nio.file.Path

/** Everything that can be set, read once at the start from the environment and nowhere else.
  *
  * @param webDir
  *   the folder of the built pages
  * @param examplesPerGroup
  *   example runs the report keeps for each group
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
    signOff: SignOffSettings,
    examplesPerGroup: Int
)

object Settings:

  /** Every wrong or missing variable is reported, not only the first.
    *
    * @param heap
    *   the heap this process runs with, which bounds what the speed test may hold
    */
  def load(variables: Map[String, String], heap: ByteSize): Either[NonEmptyList[SettingsError], Settings] =
    val env = Environment(variables)
    (
      env.optional("HTTP_PORT", 8080)(wholeNumber(from = 1, to = 65535)),
      env.optional("WEB_DIR", Path.of("/opt/replay/web"))(path),
      DatabaseSettings.read(env),
      RegistrySettings.read(env),
      BucketSettings.read(env),
      WarehouseSettings.read(env),
      ReplaySettings.read(env),
      QueueSettings.read(env),
      ImageCacheSettings.read(env),
      SpeedTestSettings.read(env, heap),
      SignOffSettings.read(env),
      env.optional("REPORT_EXAMPLES_PER_GROUP", 100)(wholeNumber(from = 1, to = 1000))
    ).mapN(Settings.apply).toEither.leftMap(_.toNonEmptyList)
