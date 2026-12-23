package replay.engine

import replay.recording.{BucketClient, BucketTimeouts, Export}

import java.net.URI
import java.time.Duration
import scala.util.Try

/** The bucket of recorded runs, as the tool describes it to the replay JVM. It comes through the environment, because
  * arguments show in the process list and two of these are secrets.
  */
private[engine] final case class Bucket(
    endpoint: URI,
    region: String,
    accessKey: String,
    secretKey: String,
    name: String,
    prefix: String,
    pathStyle: Boolean,
    timeouts: BucketTimeouts
):

  /** The export, read through a client that lives as long as the JVM. */
  def exported: Export =
    new Export(BucketClient(Some(endpoint), region, accessKey, secretKey, pathStyle, timeouts), name, prefix)

private[engine] object Bucket:

  /** None when a variable is missing or cannot be read. The tool sets every one of them, with its own defaults. */
  def from(environment: Map[String, String]): Option[Bucket] =
    def millis(variable: String) = environment.get(variable).flatMap(_.toLongOption).map(Duration.ofMillis)
    for
      endpoint <- environment.get("BUCKET_ENDPOINT").flatMap(text => Try(URI.create(text)).toOption)
      region <- environment.get("BUCKET_REGION")
      accessKey <- environment.get("BUCKET_ACCESS_KEY")
      secretKey <- environment.get("BUCKET_SECRET_KEY")
      name <- environment.get("BUCKET_NAME")
      prefix <- environment.get("BUCKET_PREFIX")
      pathStyle <- environment.get("BUCKET_PATH_STYLE").flatMap(_.toBooleanOption)
      connect <- millis("BUCKET_CONNECT_TIMEOUT_MILLIS")
      read <- millis("BUCKET_READ_TIMEOUT_MILLIS")
      total <- millis("BUCKET_CALL_TIMEOUT_MILLIS")
    yield Bucket(endpoint, region, accessKey, secretKey, name, prefix, pathStyle, BucketTimeouts(connect, read, total))
