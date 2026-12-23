package replay.tool.settings

import cats.syntax.all.*
import replay.tool.settings.Environment.*

import java.net.URI
import scala.concurrent.duration.{DurationInt, FiniteDuration}

/** The OCI registry that holds the replay images, and the one repository in it that the tool reads. */
final case class RegistrySettings(url: URI, repository: String, timeout: FiniteDuration)

object RegistrySettings:

  private[settings] def read(env: Environment): Read[RegistrySettings] = (
    env.required("REGISTRY_URL")(httpAddress),
    env.required("REGISTRY_REPOSITORY")(name),
    env.optional("REGISTRY_TIMEOUT", 30.seconds)(duration)
  ).mapN(RegistrySettings.apply)
