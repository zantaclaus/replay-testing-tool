package replay.engine

import replay.protocol.EngineCommand.Bucket as Variable
import replay.recording.{BucketClient, BucketTimeouts, Export}

import java.net.URI
import java.time.Duration
import scala.util.Try

/** The bucket of recorded runs, as the tool describes it to the replay JVM. It comes through the environment, because
  * arguments show in the process list and two of these are secrets. Not a case class, so that nothing prints them.
  */
private[engine] final class Bucket(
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
      endpoint <- environment.get(Variable.Endpoint).flatMap(text => Try(URI.create(text)).toOption)
      region <- environment.get(Variable.Region)
      accessKey <- environment.get(Variable.AccessKey)
      secretKey <- environment.get(Variable.SecretKey)
      name <- environment.get(Variable.Name)
      prefix <- environment.get(Variable.Prefix)
      pathStyle <- environment.get(Variable.PathStyle).flatMap(_.toBooleanOption)
      connect <- millis(Variable.ConnectTimeoutMillis)
      read <- millis(Variable.ReadTimeoutMillis)
      total <- millis(Variable.CallTimeoutMillis)
    yield new Bucket(
      endpoint,
      region,
      accessKey,
      secretKey,
      name,
      prefix,
      pathStyle,
      BucketTimeouts(connect, read, total)
    )
