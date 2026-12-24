package replay.imagebuild

import io.circe.parser.parse

import java.io.IOException
import java.net.http.HttpResponse.BodyHandlers
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.net.{URI, URLEncoder}
import java.nio.charset.StandardCharsets.UTF_8
import java.time.Duration
import scala.jdk.OptionConverters.*

/** Sends the requests of one push. When the registry answers 401 it answers the registry's challenge with the
  * credentials, once per request, and keeps what it earned for the requests that follow.
  */
private[imagebuild] final class RegistryClient(
    http: HttpClient,
    repository: String,
    credentials: Option[Credentials],
    requestTimeout: Duration
):

  private var authorization = Option.empty[String]

  /** The response, when its status is one of `expected`. `step` says what was being asked, for the failure. */
  def send(step: String, request: HttpRequest.Builder, expected: Int*): Either[PushFailure, HttpResponse[Void]] =
    for
      first <- exchange(step, request)
      response <-
        if first.statusCode == 401 then authorize(step, first).flatMap(_ => exchange(step, request)) else Right(first)
      _ <- Either.cond(expected.contains(response.statusCode), (), PushFailure.Refused(step, response.statusCode))
    yield response

  private def exchange(step: String, request: HttpRequest.Builder): Either[PushFailure, HttpResponse[Void]] =
    val asking = request.copy().timeout(requestTimeout)
    authorization.foreach(asking.setHeader("Authorization", _))
    try Right(http.send(asking.build(), BodyHandlers.discarding()))
    catch case error: IOException => Left(PushFailure.Unreachable(step, error.getClass.getName))

  /** Earns the `Authorization` the registry asked for in `refusal`. A challenge this command cannot answer leaves the
    * refusal as the failure.
    */
  private def authorize(step: String, refusal: HttpResponse[Void]): Either[PushFailure, Unit] =
    val challenge = refusal.headers.firstValue("WWW-Authenticate").toScala.flatMap(Challenge.parse)
    for
      user <- credentials.toRight(PushFailure.CredentialsNeeded(step))
      earned <- challenge
        .toRight(PushFailure.Refused(step, 401))
        .flatMap:
          case Challenge.Basic => Right(user.basic)
          case bearer: Challenge.Bearer => token(user, bearer).map(token => s"Bearer $token")
    yield authorization = Some(earned)

  private def token(user: Credentials, challenge: Challenge.Bearer): Either[PushFailure, String] =
    val step = "a token request"
    val scope = challenge.scope.getOrElse(s"repository:$repository:pull,push")
    val query = (challenge.service.map("service" -> _).toList :+ ("scope" -> scope))
      .map((name, value) => s"$name=${URLEncoder.encode(value, UTF_8)}")
      .mkString("&")
    val separator = if challenge.realm.toString.contains('?') then '&' else '?'
    val request = HttpRequest
      .newBuilder(URI.create(s"${challenge.realm}$separator$query"))
      .timeout(requestTimeout)
      .header("Authorization", user.basic)
    try
      val response = http.send(request.build(), BodyHandlers.ofString())
      for
        _ <- Either.cond(response.statusCode == 200, (), PushFailure.Refused(step, response.statusCode))
        token <- tokenIn(response.body).toRight(PushFailure.NoToken)
      yield token
    catch case error: IOException => Left(PushFailure.Unreachable(step, error.getClass.getName))

  /** Token services name the token `token`, `access_token`, or both. */
  private def tokenIn(body: String): Option[String] =
    parse(body).toOption.flatMap: answer =>
      List("token", "access_token").flatMap(answer.hcursor.get[String](_).toOption).find(_.nonEmpty)
