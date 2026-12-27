package replay.tool.api

import cats.effect.{IO, Resource}
import cats.syntax.all.*
import com.comcast.ip4s.{Port, ipv4}
import org.http4s.ember.server.EmberServerBuilder
import org.http4s.headers.{`Accept-Encoding`, `Cache-Control`}
import org.http4s.server.Server
import org.http4s.server.middleware.GZip
import org.http4s.{CacheDirective, EmptyBody, HttpApp, Method, Response}
import org.typelevel.log4cats.slf4j.Slf4jLogger

import java.nio.file.Path

/** The tool's HTTP side: the pages and the API on one port. */
object HttpApi:

  private val logger = Slf4jLogger.getLogger[IO]

  /** @param webDir the folder of the built pages */
  def app(api: Api, webDir: Path): HttpApp[IO] =
    val routes = StaticPages.of(webDir) <+> ApiRoutes.of(api)
    val answered = HttpApp[IO]: request =>
      routes
        .run(request)
        .getOrElseF(Answers.failed(ErrorWord.NotFound))
        // The message of an error may quote a row or a body, so no request answers or logs more than its class.
        .handleErrorWith: error =>
          logger.error(s"${request.method.name} ${request.pathInfo} failed: ${error.getClass.getName}") *>
            Answers.failed(ErrorWord.InternalError)
    CrossSite.refused(headAsGet(GZip(answered))).map(withStandingHeaders)

  /** A HEAD is answered as the GET of the same path: its status and its headers, without its body. The GET is asked for
    * uncompressed, so that the answer keeps the length of what a GET would send.
    */
  private def headAsGet(app: HttpApp[IO]): HttpApp[IO] = HttpApp: request =>
    if request.method != Method.HEAD then app.run(request)
    else app.run(request.withMethod(Method.GET).removeHeader[`Accept-Encoding`]).map(_.withBodyStream(EmptyBody))

  /** The headers of every answer. A page and the API share paths, so an answer is good only for the `Accept` it was
    * given for, and what the API says of a replay is out of date at once. No site may show the pages in a frame of its
    * own, where a click meant for that site could stop a replay.
    */
  private def withStandingHeaders(answer: Response[IO]): Response[IO] =
    val caching = answer.headers.get[`Cache-Control`].getOrElse(`Cache-Control`(CacheDirective.`no-store`))
    answer.putHeaders(
      caching,
      "Vary" -> "Accept, Accept-Encoding",
      "Content-Security-Policy" -> "frame-ancestors 'none'",
      "X-Content-Type-Options" -> "nosniff"
    )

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
            logger.error(s"a request failed: ${error.getClass.getName}") *> Answers.failed(ErrorWord.InternalError)
          .build
