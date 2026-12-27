package replay.tool.settings

import cats.syntax.all.*
import replay.recording.{BucketAccess, BucketCredentials, BucketTimeouts}
import replay.tool.settings.Environment.*

import scala.concurrent.duration.DurationInt

/** The S3 bucket of recorded runs. An hour's export is under `<prefix>-<yyyyMMdd>-<HH>/`. */
final case class BucketSettings(access: BucketAccess, name: String, prefix: String)

object BucketSettings:

  private[settings] def read(env: Environment): Read[BucketSettings] =
    val credentials =
      (env.required("BUCKET_ACCESS_KEY")(secret), env.required("BUCKET_SECRET_KEY")(secret))
        .mapN(BucketCredentials.apply)
    val timeouts = (
      env.optional("BUCKET_CONNECT_TIMEOUT", 5.seconds)(duration),
      env.optional("BUCKET_READ_TIMEOUT", 30.seconds)(duration),
      env.optional("BUCKET_CALL_TIMEOUT", 1.minute)(duration)
    ).mapN(BucketTimeouts.apply)
    val access = (
      env.required("BUCKET_ENDPOINT")(httpAddress),
      env.optional("BUCKET_REGION", "us-east-1")(name),
      credentials,
      env.optional("BUCKET_PATH_STYLE", true)(flag),
      timeouts
    ).mapN(BucketAccess.apply)
    (access, env.required("BUCKET_NAME")(name), env.required("BUCKET_PREFIX")(name)).mapN(BucketSettings.apply)
