package replay.recording

import software.amazon.awssdk.auth.credentials.{AwsBasicCredentials, StaticCredentialsProvider}
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration
import software.amazon.awssdk.http.apache5.Apache5HttpClient
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.s3.S3Client

import java.net.URI
import java.time.Duration

/** How long a request to the bucket may take: to connect, between two reads from the socket, and in all, retries
  * included.
  */
final case class BucketTimeouts(connect: Duration, read: Duration, total: Duration)

object BucketClient:

  /** An S3 client that cannot wait for ever. `endpoint` is for a store that is not AWS; `pathStyle` puts the bucket in
    * the path, which MinIO needs. The caller closes the client.
    */
  def apply(
      endpoint: Option[URI],
      region: String,
      accessKeyId: String,
      secretAccessKey: String,
      pathStyle: Boolean,
      timeouts: BucketTimeouts
  ): S3Client =
    val http = Apache5HttpClient.builder().connectionTimeout(timeouts.connect).socketTimeout(timeouts.read)
    val deadline = ClientOverrideConfiguration.builder().apiCallTimeout(timeouts.total).build()
    val builder = S3Client
      .builder()
      .region(Region.of(region))
      .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKeyId, secretAccessKey)))
      .forcePathStyle(pathStyle)
      .httpClientBuilder(http)
      .overrideConfiguration(deadline)
    endpoint.foldLeft(builder)(_.endpointOverride(_)).build()
