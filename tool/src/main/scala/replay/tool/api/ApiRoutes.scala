package replay.tool.api

import cats.effect.IO
import cats.syntax.all.*
import org.http4s.dsl.io.*
import org.http4s.{HttpRoutes, Response, Uri}
import replay.tool.api.Answers.{failed, reading, given}
import replay.tool.replays.{ImageProblem, ReplayFilter, StartReplay}
import replay.tool.speedtest.StartSpeedTest
import replay.tool.vocabulary.ReplayStatus

import java.util.UUID
import scala.util.Try

/** Every endpoint of `docs/api.md`. */
private[api] object ApiRoutes:

  def of(api: Api): HttpRoutes[IO] = HttpRoutes.of[IO]:
    case request @ POST -> Root / "replays" =>
      reading[StartReplay](request): start =>
        api
          .startReplay(start)
          .flatMap:
            case Right(started) => Accepted(started)
            case Left(refusal) => failed(Refusals.error(refusal), Some(refusal.field))

    case request @ GET -> Root / "replays" =>
      filter(request.params) match
        case Right(filter) => api.replays(filter).flatMap(Ok(_))
        case Left(parameter) => failed(ErrorWord.InvalidRequest, Some(parameter))

    case GET -> Root / "replays" / UUIDVar(id) =>
      api.replay(id).flatMap(_.fold(failed(ErrorWord.UnknownReplay))(Ok(_)))

    case GET -> Root / "replays" / UUIDVar(id) / "timings" =>
      api.timings(id).flatMap(_.fold(failed(ErrorWord.UnknownReplay))(Ok(_)))

    case GET -> SourceFile(id, path) =>
      api
        .source(id, path)
        .flatMap:
          case Some(source) => Ok(source)
          case None =>
            api.replayExists(id).ifM(failed(ErrorWord.UnknownSourceFile), failed(ErrorWord.UnknownReplay))

    case POST -> Root / "replays" / UUIDVar(id) / "stop" =>
      api.stopReplay(id).flatMap(_.fold(refusal => failed(Refusals.error(refusal)), _ => NoContent()))

    case GET -> Root / "images" => api.images.flatMap(found(_))
    case GET -> Root / "images" / "latest" => api.latestImage.flatMap(found(_))
    case GET -> Root / "images" / reference => api.image(reference).flatMap(found(_))

    case request @ POST -> Root / "pull-tests" =>
      reading[StartSpeedTest](request): start =>
        api.startSpeedTest(start).flatMap(_.fold(refusal => failed(Refusals.error(refusal)), Accepted(_)))

    case GET -> Root / "pull-tests" => api.speedTests.flatMap(Ok(_))

    case GET -> Root / "pull-tests" / UUIDVar(id) =>
      api.speedTest(id).flatMap(_.fold(failed(ErrorWord.UnknownSpeedTest))(Ok(_)))

    case GET -> Root / "service" / "readiness" => api.serviceReadiness.flatMap(Ok(_))

    case GET -> Root / "startup" => healthy(api.started)
    // An instance whose tables are not there yet cannot answer for its database.
    case GET -> Root / "readiness" => healthy(api.started.ifM(api.ready, IO.pure(false)))
    case GET -> Root / "liveness" => healthy(api.alive)

  private def found[A: io.circe.Encoder](image: Either[ImageProblem, A]): IO[Response[IO]] =
    image.fold(problem => failed(Refusals.error(problem)), Ok(_))

  private def healthy(check: IO[Boolean]): IO[Response[IO]] = check.ifM(NoContent(), failed(ErrorWord.NotReady))

  /** A filter that is sent empty is a filter left out. One with a control character is in no name and no id, and
    * Postgres refuses some of them in any text.
    *
    * @return
    *   the filter, or the name of the query parameter that is not what it must be
    */
  private def filter(parameters: Map[String, String]): Either[String, ReplayFilter] =
    def sent(name: String) = parameters.get(name).filter(_.nonEmpty)
    def text(name: String) = sent(name).traverse(value => Either.cond(!value.exists(_.isControl), value, name))
    for
      status <- sent("status").traverse(word => ReplayStatus.values.find(_.word == word).toRight("status"))
      handler <- text("handler")
      q <- text("q")
    yield ReplayFilter(status, handler, q)

  /** `/replays/{id}/source/{path}`, where the path of the file has segments of its own. */
  private object SourceFile:
    def unapply(path: Uri.Path): Option[(UUID, String)] =
      path.segments.toList.map(_.decoded()) match
        case "replays" :: id :: "source" :: file if file.nonEmpty =>
          Try(UUID.fromString(id)).toOption.map((_, file.mkString("/")))
        case _ => None
