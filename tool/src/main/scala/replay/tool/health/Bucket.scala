package replay.tool.health

import cats.effect.{IO, Resource}
import replay.recording.BucketClient
import replay.tool.settings.BucketSettings
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request

/** The tool's own connection to the bucket of recorded runs, for the speed test and for readiness. */
object Bucket:

  def client(settings: BucketSettings): Resource[IO, S3Client] =
    Resource.fromAutoCloseable(IO.blocking(BucketClient(settings.access)))

  /** Succeeds when the bucket is there and the tool's user may list it. It asks for one key at most. */
  def probe(client: S3Client, bucket: String): IO[Unit] =
    IO.interruptible(client.listObjectsV2(ListObjectsV2Request.builder().bucket(bucket).maxKeys(1).build())).void
