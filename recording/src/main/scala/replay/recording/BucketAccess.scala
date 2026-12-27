package replay.recording

import replay.domain.Secret

import java.net.URI
import scala.concurrent.duration.FiniteDuration

/** Where the bucket of recorded runs answers, as whom, and how long to wait for it.
  *
  * @param pathStyle
  *   puts the bucket in the path of an address and not in its host, which MinIO needs
  */
final case class BucketAccess(
    endpoint: URI,
    region: String,
    credentials: BucketCredentials,
    pathStyle: Boolean,
    timeouts: BucketTimeouts
)

/** The two keys of a bucket user. */
final case class BucketCredentials(accessKey: Secret, secretKey: Secret)

/** How long a request to the bucket may take: to connect, between two reads from the socket, and in all, retries
  * included.
  */
final case class BucketTimeouts(connect: FiniteDuration, read: FiniteDuration, total: FiniteDuration)
