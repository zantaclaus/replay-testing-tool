package replay.tool.health

import cats.effect.{IO, Resource}
import org.testcontainers.containers.MinIOContainer
import replay.domain.Hour
import replay.recording.MinioImage
import replay.tool.settings.{BucketSettings, Secret}
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.{CreateBucketRequest, PutObjectRequest}

import java.net.URI
import scala.concurrent.duration.DurationInt

/** A MinIO in a container, for tests. */
object Minio:

  /** An empty bucket, gone when the resource is released. */
  val emptyBucket: Resource[IO, BucketSettings] =
    Resource
      .make(IO.blocking { val container = MinIOContainer(MinioImage.name); container.start(); container })(container =>
        IO.blocking(container.stop())
      )
      .map: container =>
        BucketSettings(
          endpoint = URI.create(container.getS3URL),
          region = "us-east-1",
          accessKey = Secret(container.getUserName),
          secretKey = Secret(container.getPassword),
          bucket = "recorded-runs",
          prefix = "task-runs",
          pathStyle = true,
          connectTimeout = 5.seconds,
          readTimeout = 10.seconds,
          callTimeout = 30.seconds
        )
      .evalTap: settings =>
        Bucket.client(settings).use(client => IO.blocking(client.createBucket(named(settings.bucket))).void)

  /** Writes one file into the hour's folder, as the export would. */
  def put(client: S3Client, settings: BucketSettings, hour: Hour, file: String, bytes: Array[Byte]): IO[Unit] =
    val request =
      PutObjectRequest.builder().bucket(settings.bucket).key(s"${hour.folder(settings.prefix)}/$file").build()
    IO.blocking(client.putObject(request, RequestBody.fromBytes(bytes))).void

  private def named(bucket: String) = CreateBucketRequest.builder().bucket(bucket).build()
