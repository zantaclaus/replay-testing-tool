package replay.tool.api

import cats.data.OptionT
import cats.effect.IO
import fs2.io.file.Path as FilePath
import org.http4s.headers.{Accept, `Cache-Control`}
import org.http4s.{CacheDirective, HttpRoutes, MediaType, Method, Request, Response, StaticFile}

import java.nio.file.{Files, InvalidPathException, Path}
import scala.concurrent.duration.DurationInt

/** The built pages, served by the tool itself.
  *
  * A GET for a file that is in the folder gets the file. Any other GET that asks for a page and not for JSON gets
  * `index.html`, because the pages have routes of their own (`/replays/...`) that share their paths with the API.
  * Everything else is left to the API.
  */
private[api] object StaticPages:

  def of(webDir: Path): HttpRoutes[IO] =
    val root = webDir.toAbsolutePath.normalize
    HttpRoutes: request =>
      if request.method != Method.GET then OptionT.none
      else
        OptionT(fileIn(root, request))
          .orElse(OptionT.when(asksForAPage(request))(root.resolve("index.html")))
          .flatMap(file => StaticFile.fromPath(FilePath.fromNioPath(file), Some(request)).map(cached(root, file)))

  /** The file the request's path names, when it is a file and lies in the folder. */
  private def fileIn(root: Path, request: Request[IO]): IO[Option[Path]] =
    IO.blocking:
      try
        val named = root.resolve(request.pathInfo.segments.map(_.decoded()).mkString("/")).normalize
        Option.when(named.startsWith(root) && Files.isRegularFile(named))(named)
      catch case _: InvalidPathException => None

  private def asksForAPage(request: Request[IO]): Boolean =
    val asked = request.headers.get[Accept].toList.flatMap(_.values.toList).map(_.mediaRange)
    asked.contains(MediaType.text.html) && !asked.contains(MediaType.application.json)

  /** The build names every file under `assets/` after its content, so those never change. Everything else is asked for
    * again each time, `index.html` above all: it is what names the assets.
    */
  private def cached(root: Path, file: Path)(response: Response[IO]): Response[IO] =
    val directives =
      if file.startsWith(root.resolve("assets")) then
        `Cache-Control`(CacheDirective.public, CacheDirective.`max-age`(365.days), CacheDirective("immutable"))
      else `Cache-Control`(CacheDirective.`no-cache`())
    response.putHeaders(directives)
