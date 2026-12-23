package replay.tool.settings

import cats.syntax.all.*
import replay.tool.settings.Environment.*

import java.net.URI
import scala.concurrent.duration.{DurationInt, FiniteDuration}

/** The S3 bucket of recorded runs. An hour's export is under `<prefix>-<yyyyMMdd>-<HH>/`.
  *
  * @param callTimeout
  *   the limit of one S3 call with its retries
  */
final case class BucketSettings(
    endpoint: URI,
    region: String,
    accessKey: Secret,
    secretKey: Secret,
    bucket: String,
    prefix: String,
    pathStyle: Boolean,
    connectTimeout: FiniteDuration,
    readTimeout: FiniteDuration,
    callTimeout: FiniteDuration
)

object BucketSettings:

  private[settings] def read(env: Environment): Read[BucketSettings] = (
    env.required("BUCKET_ENDPOINT")(httpAddress),
    env.optional("BUCKET_REGION", "us-east-1")(name),
    env.required("BUCKET_ACCESS_KEY")(secret),
    env.required("BUCKET_SECRET_KEY")(secret),
    env.required("BUCKET_NAME")(name),
    env.required("BUCKET_PREFIX")(name),
    env.optional("BUCKET_PATH_STYLE", true)(flag),
    env.optional("BUCKET_CONNECT_TIMEOUT", 5.seconds)(duration),
    env.optional("BUCKET_READ_TIMEOUT", 30.seconds)(duration),
    env.optional("BUCKET_CALL_TIMEOUT", 2.minutes)(duration)
  ).mapN(BucketSettings.apply)
