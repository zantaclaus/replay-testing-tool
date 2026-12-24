package replay.imagebuild

import java.nio.charset.StandardCharsets.UTF_8
import java.util.Base64

/** The user a registry lets push. Read from the environment, never from the command line, and never printed. */
final case class Credentials(user: String, password: String):

  /** The value of an `Authorization` header that names the user and the password. */
  def basic: String = s"Basic ${Base64.getEncoder.encodeToString(s"$user:$password".getBytes(UTF_8))}"

  override def toString: String = s"Credentials($user, <hidden>)"
