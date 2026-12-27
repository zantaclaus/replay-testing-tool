package replay.engine

import replay.domain.Secret
import replay.protocol.EngineCommand.Bucket as Variable
import replay.recording.{BucketAccess, BucketClient, BucketCredentials, BucketTimeouts, Export}

import java.net.URI
import scala.concurrent.duration.DurationLong
import scala.util.Try

/** The bucket of recorded runs, as the tool describes it to the replay JVM. It comes through the environment, because
  * arguments show in the process list and two of these are secrets.
  */
private[engine] final case class Bucket(access: BucketAccess, name: String, prefix: String):

  /** The export, read through a client that lives as long as the JVM. */
  def exported: Export = new Export(BucketClient(access), name, prefix)

private[engine] object Bucket:

  /** None when a variable is missing or cannot be read. The tool sets every one of them, with its own defaults. */
  def from(environment: Map[String, String]): Option[Bucket] =
    def secret(variable: String) = environment.get(variable).map(Secret(_))
    def millis(variable: String) = environment.get(variable).flatMap(_.toLongOption).map(_.millis)
    for
      endpoint <- environment.get(Variable.Endpoint).flatMap(text => Try(URI.create(text)).toOption)
      region <- environment.get(Variable.Region)
      accessKey <- secret(Variable.AccessKey)
      secretKey <- secret(Variable.SecretKey)
      name <- environment.get(Variable.Name)
      prefix <- environment.get(Variable.Prefix)
      pathStyle <- environment.get(Variable.PathStyle).flatMap(_.toBooleanOption)
      connect <- millis(Variable.ConnectTimeoutMillis)
      read <- millis(Variable.ReadTimeoutMillis)
      total <- millis(Variable.CallTimeoutMillis)
    yield
      val credentials = BucketCredentials(accessKey, secretKey)
      Bucket(BucketAccess(endpoint, region, credentials, pathStyle, BucketTimeouts(connect, read, total)), name, prefix)
