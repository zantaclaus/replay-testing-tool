package replay.tool.health

import cats.effect.{IO, Resource}
import replay.recording.{BucketClient, BucketTimeouts}
import replay.tool.settings.BucketSettings
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request

import scala.jdk.DurationConverters.*

/** The tool's own connection to the bucket of recorded runs, for the speed test and for readiness. */
object Bucket:

  def client(settings: BucketSettings): Resource[IO, S3Client] =
    Resource.fromAutoCloseable:
      IO.blocking:
        BucketClient(
          endpoint = Some(settings.endpoint),
          region = settings.region,
          accessKeyId = settings.accessKey.value,
          secretAccessKey = settings.secretKey.value,
          pathStyle = settings.pathStyle,
          timeouts =
            BucketTimeouts(settings.connectTimeout.toJava, settings.readTimeout.toJava, settings.callTimeout.toJava)
        )

  /** Succeeds when the bucket is there and the tool's user may list it. It asks for one key at most. */
  def probe(client: S3Client, bucket: String): IO[Unit] =
    IO.interruptible(client.listObjectsV2(ListObjectsV2Request.builder().bucket(bucket).maxKeys(1).build())).void
