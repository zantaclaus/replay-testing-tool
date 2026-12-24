package replay.tool.api

import cats.effect.{IO, Resource}
import cats.syntax.all.*
import com.comcast.ip4s.{Port, ipv4}
import org.http4s.ember.server.EmberServerBuilder
import org.http4s.server.Server
import org.http4s.{HttpApp, Response, Status}
import org.typelevel.log4cats.slf4j.Slf4jLogger

import java.nio.file.Path

/** The tool's HTTP side: the pages and the API on one port. */
object HttpApi:

  private val logger = Slf4jLogger.getLogger[IO]

  /** @param webDir the folder of the built pages */
  def app(api: Api, webDir: Path): HttpApp[IO] =
    val routes = StaticPages.of(webDir) <+> ApiRoutes.of(api)
    HttpApp: request =>
      routes
        .run(request)
        .getOrElseF(Answers.failed(ErrorWord.NotFound))
        // The message of an error may quote a row or a body, so no request answers or logs more than its class.
        .handleErrorWith: error =>
          logger.error(s"${request.method.name} ${request.pathInfo} failed: ${error.getClass.getName}") *>
            Answers.failed(ErrorWord.InternalError)

  def server(port: Int, app: HttpApp[IO]): Resource[IO, Server] =
    Resource
      .eval(IO.fromOption(Port.fromInt(port))(IllegalArgumentException("not a port")))
      .flatMap: port =>
        EmberServerBuilder
          .default[IO]
          .withHost(ipv4"0.0.0.0")
          .withPort(port)
          .withHttpApp(app)
          .withErrorHandler: error =>
            logger.error(s"a request failed: ${error.getClass.getName}").as(Response[IO](Status.InternalServerError))
          .build
