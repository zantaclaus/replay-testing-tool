package replay.tool.images

import cats.effect.{IO, Ref, Resource}
import cats.syntax.all.*
import org.http4s.client.Client
import org.http4s.{Header, Request, Response, Status, Uri}
import org.typelevel.ci.*
import replay.registryauth.{Challenge, Credentials, Origin, Token}
import replay.tool.settings.RegistrySettings

import java.net.URI
import java.nio.charset.StandardCharsets.UTF_8

/** Tells the registry who is asking, when it asks. A request goes out as it is; when the registry answers 401 with a
  * challenge the user and the password can answer, the request goes out once more with what the challenge asked for,
  * and that is kept for the requests that follow.
  *
  * Only the registry is told. A request to another host, where a registry sends its readers for a layer, goes there as
  * it is, and a challenge from that host is not answered. The one other place the user and the password go is the token
  * service the registry itself names.
  */
private[images] final class Authorized private (
    settings: RegistrySettings,
    user: Credentials,
    http: Client[IO],
    earned: Ref[IO, Option[String]]
):

  private val registry = Origin.of(settings.url)
  private val scope = s"repository:${settings.repository}:pull"

  private def run(request: Request[IO]): Resource[IO, Response[IO]] =
    if !atRegistry(request.uri) then http.run(request)
    else
      for
        known <- Resource.eval(earned.get)
        first <- http.run(authorized(request, known))
        answer <- if first.status == Status.Unauthorized then answering(first, request, known) else Resource.pure(first)
      yield answer

  /** The answer to the request sent again with what the refusal asks for. The refusal stands when it asks for nothing
    * the user and the password can give, or for what the request already carried.
    */
  private def answering(
      refusal: Response[IO],
      request: Request[IO],
      known: Option[String]
  ): Resource[IO, Response[IO]] =
    val challenge = refusal.headers.get(ci"WWW-Authenticate").flatMap(header => Challenge.parse(header.head.value))
    val asked: IO[Either[Response[IO], String]] = challenge match
      case None => IO.pure(Left(refusal))
      case Some(Challenge.Basic) => IO.pure(Right(user.basic))
      case Some(bearer: Challenge.Bearer) => token(bearer).map(_.bimap(Response[IO](_), token => s"Bearer $token"))
    Resource
      .eval(asked)
      .flatMap:
        case Right(authorization) if !known.contains(authorization) =>
          Resource.eval(earned.set(Some(authorization))) >> http.run(authorized(request, Some(authorization)))
        case Right(_) => Resource.pure(refusal)
        case Left(answer) => Resource.pure(answer)

  /** The token of the registry's token service, or the status the service refused with: the request is then answered
    * with that status, so a service that is down reads as a registry that is down. An answer without a token, or too
    * large to be one, counts as a refusal.
    */
  private def token(challenge: Challenge.Bearer): IO[Either[Status, String]] =
    IO.fromEither(Uri.fromString(Token.request(challenge, scope).toString))
      .flatMap: service =>
        http
          .run(authorized(Request[IO](uri = service), Some(user.basic)))
          .use: answer =>
            if answer.status == Status.Ok then
              SmallBody
                .of(answer)
                .map(_.flatMap(body => Token.in(String(body, UTF_8))).toRight(Status.Unauthorized))
            else IO.pure(Left(answer.status))
      .timeout(settings.timeout)

  private def authorized(request: Request[IO], authorization: Option[String]): Request[IO] =
    authorization.fold(request)(value => request.putHeaders(Header.Raw(ci"Authorization", value)))

  private def atRegistry(address: Uri): Boolean = Origin.of(URI.create(address.renderString)) == registry

private[images] object Authorized:

  /** `http` as it is when the settings name no user, for a registry that lets anyone read. */
  def apply(settings: RegistrySettings)(http: Client[IO]): IO[Client[IO]] =
    settings.credentials.fold(IO.pure(http)): user =>
      IO.ref(Option.empty[String]).map(earned => Client(new Authorized(settings, user, http, earned).run))
