package replay.tool.api

import cats.effect.IO
import munit.CatsEffectSuite
import org.http4s.Method.{GET, HEAD, POST}
import org.http4s.headers.{Accept, `Accept-Encoding`, `Cache-Control`, `Content-Encoding`}
import org.http4s.implicits.*
import org.http4s.{ContentCoding, MediaType, Method, Request, Response, Status, Uri}
import org.typelevel.ci.*
import replay.tool.api.Fixtures.*
import replay.tool.replays.ReplayList

import java.nio.file.{Files, Path}

class StaticPagesSpec extends CatsEffectSuite:

  private val index = "<!doctype html><title>Replay Tool</title>"

  /** Long enough for the server to find it worth compressing. */
  private val script = "console.log('pages');\n" * 100

  /** A folder of built pages, with a file beside it that is not one of them. */
  private val webDir: Path =
    val parent = Files.createTempDirectory("static-pages")
    val pages = Files.createDirectories(parent.resolve("web"))
    Files.writeString(pages.resolve("index.html"), index)
    Files.writeString(Files.createDirectories(pages.resolve("assets")).resolve("index-4f2a9c1d.js"), script)
    Files.writeString(pages.resolve("favicon.svg"), "<svg/>")
    Files.writeString(parent.resolve("secret.txt"), "not a page")
    pages

  private val api = unused.copy(replays = _ => IO.pure(ReplayList(Nil, more = false)), alive = IO.pure(true))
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

  private def valuesOf(answer: Response[IO], header: CIString): List[String] =
    answer.headers.get(header).toList.flatMap(_.toList).map(_.value)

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
      assertEquals((json.status, json.text), (Status.Ok, """{"replays":[],"more":false}"""))

  test("a page and the JSON of one path are told apart by a cache, and the JSON is kept by none"):
    for
      page <- app.run(Request[IO](GET, uri"/replays").putHeaders(asAPage))
      json <- app.run(Request[IO](GET, uri"/replays").putHeaders(asJson, `Accept-Encoding`(ContentCoding.gzip)))
      served <- get(uri"/replays", asJson)
    yield
      assertEquals(List(page, json).map(valuesOf(_, ci"Vary")), List.fill(2)(List("Accept, Accept-Encoding")))
      assertEquals(served.caching, Some("no-store"))

  for (what, uri) <- List("a page" -> uri"/", "an answer of the API" -> uri"/replays", "an error" -> uri"/nothing") do
    test(s"$what may be shown in no frame, and its type is not guessed"):
      val accept = if what == "a page" then asAPage else asJson

      app
        .run(Request[IO](GET, uri).putHeaders(accept))
        .map: answer =>
          assertEquals(valuesOf(answer, ci"Content-Security-Policy"), List("frame-ancestors 'none'"))
          assertEquals(valuesOf(answer, ci"X-Content-Type-Options"), List("nosniff"))

  test("a GET that asks for both a page and JSON gets the API"):
    get(uri"/replays", Accept(MediaType.text.html, MediaType.application.json)).map: served =>
      assertEquals(served.text, """{"replays":[],"more":false}""")

  test("a file of the pages other than the assets is asked for again each time"):
    get(uri"/favicon.svg", asJson).map(served => assertEquals(served.caching, Some("no-cache")))

  test("a path that leaves the folder of the pages gets no file"):
    get(uri"/..%2Fsecret.txt", asJson).map: served =>
      assertEquals((served.status, served.text), (Status.NotFound, """{"error":"not found"}"""))

  test("a request that is not a GET never gets a page"):
    get(uri"/", asAPage, method = POST).map: served =>
      assertEquals((served.status, served.text), (Status.NotFound, """{"error":"not found"}"""))

  test("a HEAD is answered as the GET of the same file, with its headers and no body"):
    for
      head <- app.run(Request[IO](HEAD, uri"/assets/index-4f2a9c1d.js"))
      body <- head.as[String]
    yield
      assertEquals((head.status, body), (Status.Ok, ""))
      assertEquals(head.contentType.map(_.mediaType), Some(MediaType.application.javascript))
      assertEquals(head.contentLength, Some(script.length.toLong))

  test("a HEAD on a path of the API is answered as its GET, without the body"):
    for
      head <- app.run(Request[IO](HEAD, uri"/liveness"))
      body <- head.as[String]
    yield assertEquals((head.status, body), (Status.NoContent, ""))

  test("a HEAD on a path that is nothing is not found, as its GET is"):
    app.run(Request[IO](HEAD, uri"/nothing").putHeaders(asJson)).map(head => assertEquals(head.status, Status.NotFound))

  test("a file is sent compressed to whoever takes gzip, and is the same file once unpacked"):
    val takingGzip = Request[IO](GET, uri"/assets/index-4f2a9c1d.js").putHeaders(`Accept-Encoding`(ContentCoding.gzip))

    for
      served <- app.run(takingGzip)
      unpacked <- served.body.through(fs2.compression.Compression[IO].gunzip()).flatMap(_.content).compile.to(Array)
    yield
      assertEquals(served.headers.get[`Content-Encoding`].map(_.contentCoding), Some(ContentCoding.gzip))
      assertEquals(String(unpacked), script)

  test("a folder without pages leaves every request to the API"):
    ask(HttpApi.app(api, noPages), Request[IO](GET, uri"/").putHeaders(asAPage)).map: answer =>
      assertEquals(answer.status, Status.NotFound)
