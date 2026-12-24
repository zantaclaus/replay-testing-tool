package replay.tool.api

import cats.effect.IO
import munit.CatsEffectSuite
import org.http4s.Method.{GET, POST}
import org.http4s.headers.{Accept, `Cache-Control`}
import org.http4s.implicits.*
import org.http4s.{MediaType, Method, Request, Status, Uri}
import replay.tool.api.Fixtures.*
import replay.tool.replays.ReplayList

import java.nio.file.{Files, Path}

class StaticPagesSpec extends CatsEffectSuite:

  private val index = "<!doctype html><title>Replay Tool</title>"
  private val script = "console.log('pages')"

  /** A folder of built pages, with a file beside it that is not one of them. */
  private val webDir: Path =
    val parent = Files.createTempDirectory("static-pages")
    val pages = Files.createDirectories(parent.resolve("web"))
    Files.writeString(pages.resolve("index.html"), index)
    Files.writeString(Files.createDirectories(pages.resolve("assets")).resolve("index-4f2a9c1d.js"), script)
    Files.writeString(pages.resolve("favicon.svg"), "<svg/>")
    Files.writeString(parent.resolve("secret.txt"), "not a page")
    pages

  private val api = unused.copy(replays = _ => IO.pure(ReplayList(Nil)))
  private val app = HttpApi.app(api, webDir)

  private val asAPage = Accept(MediaType.text.html, MediaType.application.`xhtml+xml`, MediaType.image.webp)
  private val asJson = Accept(MediaType.application.json)

  private final case class Served(status: Status, text: String, caching: Option[String], mediaType: Option[MediaType])

  private def get(uri: Uri, accept: Accept, method: Method = GET): IO[Served] =
    app
      .run(Request[IO](method, uri).putHeaders(accept))
      .flatMap: response =>
        response
          .as[String]
          .map: text =>
            Served(
              response.status,
              text,
              response.headers.get[`Cache-Control`].map(_.values.toList.map(_.renderString).mkString(", ")),
              response.contentType.map(_.mediaType)
            )

  test("a GET for a file of the pages gets that file, with its type"):
    get(uri"/assets/index-4f2a9c1d.js", asJson).map: served =>
      assertEquals((served.status, served.text), (Status.Ok, script))
      assertEquals(served.mediaType, Some(MediaType.application.javascript))

  test("a file under assets, which the build names after its content, may be kept for good"):
    get(uri"/assets/index-4f2a9c1d.js", asAPage).map: served =>
      assertEquals(served.caching, Some("public, max-age=31536000, immutable"))

  test("a GET that asks for a page gets index.html, which is asked for again each time"):
    get(uri"/", asAPage).map: served =>
      assertEquals((served.status, served.text, served.caching), (Status.Ok, index, Some("no-cache")))

  test("a route of the pages that is no file gets index.html"):
    get(uri"/replays/7f3c2a10-5b1e-4c1d-9a55-0d2f6f1f3b01/coverage", asAPage).map: served =>
      assertEquals((served.status, served.text), (Status.Ok, index))

  test("a path the pages and the API share gets index.html when a page is asked for, and the API when JSON is"):
    for
      page <- get(uri"/replays", asAPage)
      json <- get(uri"/replays", asJson)
    yield
      assertEquals(page.text, index)
      assertEquals((json.status, json.text), (Status.Ok, """{"replays":[]}"""))

  test("a GET that asks for both a page and JSON gets the API"):
    get(uri"/replays", Accept(MediaType.text.html, MediaType.application.json)).map: served =>
      assertEquals(served.text, """{"replays":[]}""")

  test("a file of the pages other than the assets is asked for again each time"):
    get(uri"/favicon.svg", asJson).map(served => assertEquals(served.caching, Some("no-cache")))

  test("a path that leaves the folder of the pages gets no file"):
    get(uri"/..%2Fsecret.txt", asJson).map: served =>
      assertEquals((served.status, served.text), (Status.NotFound, """{"error":"not found"}"""))

  test("a request that is not a GET never gets a page"):
    get(uri"/", asAPage, method = POST).map: served =>
      assertEquals((served.status, served.text), (Status.NotFound, """{"error":"not found"}"""))

  test("a folder without pages leaves every request to the API"):
    ask(HttpApi.app(api, noPages), Request[IO](GET, uri"/").putHeaders(asAPage)).map: answer =>
      assertEquals(answer.status, Status.NotFound)
