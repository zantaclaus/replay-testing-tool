package replay.tool.settings

import cats.syntax.all.*
import replay.registryauth.Credentials
import replay.tool.settings.Environment.*

import java.net.URI
import scala.concurrent.duration.{DurationInt, FiniteDuration}

/** The OCI registry that holds the replay images, and the one repository in it that the tool reads.
  *
  * @param credentials
  *   the user to read as; none for a registry that lets anyone read
  */
final case class RegistrySettings(
    url: URI,
    repository: String,
    credentials: Option[Credentials],
    timeout: FiniteDuration
)

object RegistrySettings:

  private val User = "REGISTRY_USER"
  private val Password = "REGISTRY_PASSWORD"

  private[settings] def read(env: Environment): Read[RegistrySettings] = (
    env.required("REGISTRY_URL")(httpAddress),
    env.required("REGISTRY_REPOSITORY")(name),
    credentials(env),
    env.optional("REGISTRY_TIMEOUT", 30.seconds)(duration)
  ).mapN(RegistrySettings.apply)

  private def credentials(env: Environment): Read[Option[Credentials]] =
    (env.ifSet(User)(text), env.ifSet(Password)(text)).tupled.andThen:
      case (Some(user), Some(password)) => Some(Credentials(user, password)).validNec
      case (None, None) => None.validNec
      case (None, Some(_)) => SettingsError(User, s"is not set, and $Password is").invalidNec
      case (Some(_), None) => SettingsError(Password, s"is not set, and $User is").invalidNec
