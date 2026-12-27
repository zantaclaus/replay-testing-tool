package replay.recording

import software.amazon.awssdk.auth.credentials.{AwsBasicCredentials, StaticCredentialsProvider}
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration
import software.amazon.awssdk.http.apache5.Apache5HttpClient
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.s3.S3Client

import scala.jdk.DurationConverters.*

object BucketClient:

  /** An S3 client that cannot wait for ever. The caller closes it. */
  def apply(access: BucketAccess): S3Client =
    val timeouts = access.timeouts
    val http =
      Apache5HttpClient.builder().connectionTimeout(timeouts.connect.toJava).socketTimeout(timeouts.read.toJava)
    val keys =
      AwsBasicCredentials.create(access.credentials.accessKey.value, access.credentials.secretKey.value)
    S3Client
      .builder()
      .endpointOverride(access.endpoint)
      .region(Region.of(access.region))
      .credentialsProvider(StaticCredentialsProvider.create(keys))
      .forcePathStyle(access.pathStyle)
      .httpClientBuilder(http)
      .overrideConfiguration(ClientOverrideConfiguration.builder().apiCallTimeout(timeouts.total.toJava).build())
      .build()
