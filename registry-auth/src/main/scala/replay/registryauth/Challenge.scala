package replay.registryauth

import java.net.URI
import scala.util.Try

/** How a registry that answered 401 wants to be told who is asking: its `WWW-Authenticate` header, read. */
enum Challenge:

  /** The user and the password go with every request. */
  case Basic

  /** The user and the password go to the token service at `realm`, and the token it gives goes with every request. */
  case Bearer(realm: URI, service: Option[String], scope: Option[String])

object Challenge:

  private val parameter = """(\w+)="([^"]*)"""".r

  /** The challenge, or nothing when the header asks in a way that cannot be answered with a user and a password. */
  def parse(header: String): Option[Challenge] =
    val (scheme, rest) = header.trim.span(!_.isWhitespace)
    val parameters = parameter.findAllMatchIn(rest).map(found => found.group(1).toLowerCase -> found.group(2)).toMap
    scheme.toLowerCase match
      case "basic" => Some(Basic)
      case "bearer" =>
        parameters
          .get("realm")
          .flatMap(realm => Try(URI.create(realm)).toOption)
          .filter(realm => Set("http", "https").contains(realm.getScheme))
          .map(Bearer(_, parameters.get("service"), parameters.get("scope")))
      case _ => None
