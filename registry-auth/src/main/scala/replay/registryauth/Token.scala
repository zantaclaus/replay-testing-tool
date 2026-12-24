package replay.registryauth

import io.circe.parser.parse

import java.net.{URI, URLEncoder}
import java.nio.charset.StandardCharsets.UTF_8

/** What a token service is asked and what it answers. The request carries the user and the password. */
object Token:

  /** Where the token is asked for.
    *
    * @param scope
    *   what the token must allow, such as `repository:<name>:pull`; asked for when the registry named no scope
    */
  def request(challenge: Challenge.Bearer, scope: String): URI =
    val query = (challenge.service.map("service" -> _).toList :+ ("scope" -> challenge.scope.getOrElse(scope)))
      .map((name, value) => s"$name=${URLEncoder.encode(value, UTF_8)}")
      .mkString("&")
    val separator = if challenge.realm.toString.contains('?') then '&' else '?'
    URI.create(s"${challenge.realm}$separator$query")

  /** The token in the answer. Token services name it `token`, `access_token`, or both. */
  def in(answer: String): Option[String] =
    parse(answer).toOption.flatMap: json =>
      List("token", "access_token").flatMap(json.hcursor.get[String](_).toOption).find(_.nonEmpty)
