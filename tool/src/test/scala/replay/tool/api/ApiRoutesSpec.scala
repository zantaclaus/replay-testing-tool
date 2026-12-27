package replay.tool.api

import cats.effect.IO
import io.circe.Json
import io.circe.syntax.*
import munit.CatsEffectSuite
import org.http4s.Method.{DELETE, GET, POST}
import org.http4s.headers.`Content-Type`
import org.http4s.implicits.*
import org.http4s.{Headers, MediaType, Method, Request, Status, Uri}
import replay.tool.CapturedLogs
import replay.tool.api.Fixtures.*
import replay.tool.coverage.SourceText
import replay.tool.health.ServiceReadiness
import replay.tool.images.{Image, ImageList}
import replay.tool.replays.*
import replay.tool.speedtest.*
import replay.tool.vocabulary.ReplayStatus

import java.util.UUID

class ApiRoutesSpec extends CatsEffectSuite:

  private val id = UUID.fromString("7f3c2a10-5b1e-4c1d-9a55-0d2f6f1f3b01")

  private def asked(api: Api, method: Method, uri: Uri, body: String = "", headers: Headers = Headers.empty) =
    val asJson = `Content-Type`(MediaType.application.json)
    ask(HttpApi.app(api, noPages), Request[IO](method, uri).withEntity(body).putHeaders(asJson).putHeaders(headers))

  private def error(word: String, field: Option[String] = None): Option[Json] =
    Some(Json.obj("error" -> word.asJson, "field" -> field.asJson).dropNullValues)

  test("POST /replays starts the replay that was asked for and answers 202 with its id"):
    val started = sampleAs[ReplayStarted]("replays.start.response.json")
    for
      requests <- IO.ref(List.empty[StartReplay])
      api = unused.copy(startReplay = request => requests.update(_ :+ request).as(Right(started)))
      answer <- asked(api, POST, uri"/replays", sampleText("replays.start.request.json"))
      requests <- requests.get
    yield
      assertEquals((answer.status, answer.body), (Status.Accepted, Some(sample("replays.start.response.json"))))
      assertEquals(requests, List(sampleAs[StartReplay]("replays.start.request.json")))

  test("POST /replays takes a request that leaves coverage out"):
    val started = sampleAs[ReplayStarted]("replays.start.response.json")
    val api = unused.copy(startReplay = _ => IO.pure(Right(started)))

    asked(api, POST, uri"/replays", sampleText("replays.start.request.minimal.json")).map: answer =>
      assertEquals(answer.status, Status.Accepted)

  private val refusals = List(
    StartRefusal.FromAfterTo -> (Status.BadRequest, "from after to", "from"),
    StartRefusal.TooManyHours -> (Status.BadRequest, "more than 31 days", "to"),
    StartRefusal.HandlerNotInImage -> (Status.BadRequest, "handler not in image", "handler"),
    StartRefusal.AdapterApiUnsupported -> (Status.BadRequest, "adapter-api unsupported", "image"),
    StartRefusal.NoImage(ImageProblem.InvalidReference) -> (Status.BadRequest, "invalid image reference", "image"),
    StartRefusal.NoImage(ImageProblem.AmbiguousCommit) -> (Status.BadRequest, "ambiguous commit", "image"),
    StartRefusal.NoImage(ImageProblem.NotAReplayImage) -> (Status.BadRequest, "not a replay image", "image"),
    StartRefusal.NoImage(ImageProblem.UnknownImage) -> (Status.NotFound, "unknown image", "image"),
    StartRefusal.NoImage(ImageProblem.RegistryFailed) -> (Status.BadGateway, "registry failed", "image")
  )

  for (refusal, (status, word, field)) <- refusals do
    test(s"POST /replays refused as '$word' answers ${status.code} and names the field $field"):
      val api = unused.copy(startReplay = _ => IO.pure(Left(refusal)))

      asked(api, POST, uri"/replays", sampleText("replays.start.request.json")).map: answer =>
        assertEquals((answer.status, answer.body), (status, error(word, Some(field))))

  test("a body with a field that is not what it must be answers 400 invalid request and names the field"):
    val request = sample("replays.start.request.json").mapObject(_.add("from", "next tuesday".asJson)).noSpaces

    asked(unused, POST, uri"/replays", request).map: answer =>
      assertEquals((answer.status, answer.body), (Status.BadRequest, Some(sample("error.validation.json"))))

  test("a body that leaves a required field out answers 400 invalid request and names the field"):
    val request = sample("replays.start.request.json").mapObject(_.remove("handler")).noSpaces

    asked(unused, POST, uri"/replays", request).map: answer =>
      assertEquals((answer.status, answer.body), (Status.BadRequest, error("invalid request", Some("handler"))))

  test("a body that is not JSON answers 400 invalid request"):
    asked(unused, POST, uri"/replays", "{ not json").map: answer =>
      assertEquals((answer.status, answer.body), (Status.BadRequest, error("invalid request")))

  test("a body that is not sent as JSON answers 400 invalid request, whatever it holds"):
    val asText = Headers(`Content-Type`(MediaType.text.plain))

    asked(unused, POST, uri"/replays", sampleText("replays.start.request.json"), asText).map: answer =>
      assertEquals((answer.status, answer.body), (Status.BadRequest, error("invalid request")))

  private val toTheTool = "Host" -> "replay.example.com:8080"
  private val fromOtherSites = List(
    Headers("Sec-Fetch-Site" -> "cross-site"),
    Headers("Sec-Fetch-Site" -> "same-site"),
    Headers(toTheTool, "Origin" -> "http://elsewhere.example.com"),
    Headers(toTheTool, "Origin" -> "http://replay.example.com:9090"),
    Headers(toTheTool, "Origin" -> "null")
  )
  private val fromTheTool = List(
    Headers("Sec-Fetch-Site" -> "same-origin", "Origin" -> "https://replay.example.com"),
    Headers(toTheTool, "Origin" -> "http://replay.example.com:8080"),
    Headers(toTheTool)
  )

  for headers <- fromOtherSites do
    test(s"a POST that a page of another site makes a browser send answers 403: ${headers.headers.mkString(", ")}"):
      asked(unused, POST, uri"/replays" / id.toString / "stop", headers = headers).map: answer =>
        assertEquals((answer.status, answer.body), (Status.Forbidden, error("cross-site request")))

  for headers <- fromTheTool do
    test(s"a POST of the tool's own pages, or of no browser, is let through: ${headers.headers.mkString(", ")}"):
      val api = unused.copy(stopReplay = _ => IO.pure(Right(())))

      asked(api, POST, uri"/replays" / id.toString / "stop", headers = headers).map: answer =>
        assertEquals(answer.status, Status.NoContent)

  test("a GET that comes from another site is answered, as a link to the tool is"):
    val api = unused.copy(alive = IO.pure(true))

    asked(api, GET, uri"/liveness", headers = Headers("Sec-Fetch-Site" -> "cross-site")).map: answer =>
      assertEquals(answer.status, Status.NoContent)

  test("a body over the size limit answers 400 invalid request"):
    val padded = sample("replays.start.request.json").mapObject(_.add("padding", ("x" * Answers.MaxBodyBytes).asJson))

    asked(unused, POST, uri"/replays", padded.noSpaces).map: answer =>
      assertEquals((answer.status, answer.body), (Status.BadRequest, error("invalid request")))

  test("nothing that was sent in a body that does not read comes back in the answer or reaches the log"):
    val request = sample("replays.start.request.json").mapObject(_.add("from", "CANARY-7f3c2a10".asJson)).noSpaces

    CapturedLogs
      .during(asked(unused, POST, uri"/replays", request).flatMap(answer => answer.response.as[String].as(answer)))
      .map: captured =>
        assertEquals(captured.result.status, Status.BadRequest)
        assert(!captured.result.body.exists(_.noSpaces.contains("CANARY-")), captured.result.body)
        assertEquals(captured.logs.filter(_.contains("CANARY-")), Nil)

  test("GET /replays answers the list, filtered by what was sent"):
    val list = sampleAs[ReplayList]("replays.list.json")
    for
      filters <- IO.ref(List.empty[ReplayFilter])
      api = unused.copy(replays = filter => filters.update(_ :+ filter).as(list))
      answer <- asked(api, GET, uri"/replays?status=running&handler=allocate-order&q=7f3c")
      filters <- filters.get
    yield
      assertEquals((answer.status, answer.body), (Status.Ok, Some(sample("replays.list.json"))))
      assertEquals(filters, List(ReplayFilter(Some(ReplayStatus.Running), Some("allocate-order"), Some("7f3c"))))

  test("GET /replays takes a filter that is sent empty as a filter left out"):
    for
      filters <- IO.ref(List.empty[ReplayFilter])
      api = unused.copy(replays = filter => filters.update(_ :+ filter).as(ReplayList(Nil, more = false)))
      _ <- asked(api, GET, uri"/replays?status=&handler=&q=")
      filters <- filters.get
    yield assertEquals(filters, List(ReplayFilter()))

  test("GET /replays with a status that is none of the statuses answers 400 and names the parameter"):
    asked(unused, GET, uri"/replays?status=sleeping").map: answer =>
      assertEquals((answer.status, answer.body), (Status.BadRequest, error("invalid request", Some("status"))))

  for parameter <- List("handler", "q") do
    test(s"GET /replays with a control character in $parameter answers 400 and names the parameter"):
      asked(unused, GET, uri"/replays".withQueryParam(parameter, "a\u0000b")).map: answer =>
        assertEquals((answer.status, answer.body), (Status.BadRequest, error("invalid request", Some(parameter))))

  private val replaySamples = List(
    "replay.queued.json",
    "replay.running.json",
    "replay.done.json",
    "replay.done.coverage-off.json",
    "replay.failed.json",
    "replay.stopped.json"
  )

  for file <- replaySamples do
    test(s"GET /replays/{id} answers a replay as $file has it"):
      val api = unused.copy(replay = asked => IO.pure(Option.when(asked == id)(sampleAs[ReplayDetail](file))))

      asked(api, GET, uri"/replays" / id.toString).map: answer =>
        assertEquals((answer.status, answer.body), (Status.Ok, Some(sample(file))))

  test("GET /replays/{id} of an id that names no replay answers 404 unknown replay"):
    asked(unused.copy(replay = _ => IO.none), GET, uri"/replays" / id.toString).map: answer =>
      assertEquals((answer.status, answer.body), (Status.NotFound, Some(sample("error.not-found.json"))))

  for file <- List("replay.timings.json", "replay.timings.in-flight.json") do
    test(s"GET /replays/{id}/timings answers the timings as $file has them"):
      val api = unused.copy(timings = _ => IO.pure(Some(sampleAs[ReplayTimings](file))))

      asked(api, GET, uri"/replays" / id.toString / "timings").map: answer =>
        assertEquals((answer.status, answer.body), (Status.Ok, Some(sample(file))))

  test("GET /replays/{id}/timings of an id that names no replay answers 404 unknown replay"):
    asked(unused.copy(timings = _ => IO.none), GET, uri"/replays" / id.toString / "timings").map: answer =>
      assertEquals((answer.status, answer.body), (Status.NotFound, error("unknown replay")))

  test("GET /replays/{id}/source/{path} answers the text of the file, whose path has slashes of its own"):
    val source = sampleAs[SourceText]("replay.source.json")
    val api = unused.copy(source = (replay, path) => IO.pure(Option.when((replay, path) == (id, source.path))(source)))
    val uri = source.path.split('/').foldLeft(uri"/replays" / id.toString / "source")(_ / _)

    asked(api, GET, uri).map: answer =>
      assertEquals((answer.status, answer.body), (Status.Ok, Some(sample("replay.source.json"))))

  test("GET /replays/{id}/source/{path} of a file that was not kept answers 404 unknown source file"):
    val api = unused.copy(source = (_, _) => IO.none, replayExists = _ => IO.pure(true))

    asked(api, GET, uri"/replays" / id.toString / "source" / "com" / "Gone.scala").map: answer =>
      assertEquals((answer.status, answer.body), (Status.NotFound, error("unknown source file")))

  test("GET /replays/{id}/source/{path} of an id that names no replay answers 404 unknown replay"):
    val api = unused.copy(source = (_, _) => IO.none, replayExists = _ => IO.pure(false))

    asked(api, GET, uri"/replays" / id.toString / "source" / "com" / "Gone.scala").map: answer =>
      assertEquals((answer.status, answer.body), (Status.NotFound, error("unknown replay")))

  test("POST /replays/{id}/stop answers 204 with no body"):
    val api = unused.copy(stopReplay = asked => IO.pure(Either.cond(asked == id, (), StopRefusal.UnknownReplay)))

    asked(api, POST, uri"/replays" / id.toString / "stop").map: answer =>
      assertEquals((answer.status, answer.body), (Status.NoContent, None))

  test("POST /replays/{id}/stop of an id that names no replay answers 404 unknown replay"):
    val api = unused.copy(stopReplay = _ => IO.pure(Left(StopRefusal.UnknownReplay)))

    asked(api, POST, uri"/replays" / id.toString / "stop").map: answer =>
      assertEquals((answer.status, answer.body), (Status.NotFound, error("unknown replay")))

  test("POST /replays/{id}/stop of a replay whose hours have all ended answers 409 replay already ended"):
    val api = unused.copy(stopReplay = _ => IO.pure(Left(StopRefusal.ReplayEnded)))

    asked(api, POST, uri"/replays" / id.toString / "stop").map: answer =>
      assertEquals((answer.status, answer.body), (Status.Conflict, error("replay already ended")))

  test("GET /images answers the list of images"):
    val api = unused.copy(images = IO.pure(Right(sampleAs[ImageList]("images.list.json"))))

    asked(api, GET, uri"/images").map: answer =>
      assertEquals((answer.status, answer.body), (Status.Ok, Some(sample("images.list.json"))))

  test("GET /images/latest answers the newest image"):
    val api = unused.copy(latestImage = IO.pure(Right(sampleAs[Image]("images.latest.json"))))

    asked(api, GET, uri"/images/latest").map: answer =>
      assertEquals((answer.status, answer.body), (Status.Ok, Some(sample("images.latest.json"))))

  test("GET /images/{reference} answers the image the reference names, a pin with its @ and : included"):
    val image = sampleAs[Image]("image.json")
    val api = unused.copy(image =
      reference => IO.pure(Either.cond(reference == image.pin.text, image, ImageProblem.UnknownImage))
    )

    asked(api, GET, uri"/images" / image.pin.text).map: answer =>
      assertEquals((answer.status, answer.body), (Status.Ok, Some(sample("image.json"))))

  private val imageProblems = List(
    ImageProblem.InvalidReference -> (Status.BadRequest, "invalid image reference"),
    ImageProblem.AmbiguousCommit -> (Status.BadRequest, "ambiguous commit"),
    ImageProblem.NotAReplayImage -> (Status.BadRequest, "not a replay image"),
    ImageProblem.UnknownImage -> (Status.NotFound, "unknown image"),
    ImageProblem.RegistryFailed -> (Status.BadGateway, "registry failed")
  )

  for (problem, (status, word)) <- imageProblems do
    test(s"GET /images/{reference} that ends in '$word' answers ${status.code}"):
      asked(unused.copy(image = _ => IO.pure(Left(problem))), GET, uri"/images/PR-128").map: answer =>
        assertEquals((answer.status, answer.body), (status, error(word)))

  test("GET /images and /images/latest answer 502 when the registry fails"):
    val api = unused.copy(
      images = IO.pure(Left(ImageProblem.RegistryFailed)),
      latestImage = IO.pure(Left(ImageProblem.RegistryFailed))
    )
    for
      list <- asked(api, GET, uri"/images")
      latest <- asked(api, GET, uri"/images/latest")
    yield assertEquals(List(list, latest).map(_.status), List.fill(2)(Status.BadGateway))

  test("POST /pull-tests starts the speed test that was asked for and answers 202 with its id"):
    val started = sampleAs[SpeedTestStarted]("pull-tests.start.response.json")
    val expected = sampleAs[StartSpeedTest]("pull-tests.start.request.json")
    val api = unused.copy(startSpeedTest =
      request => if request == expected then IO.pure(Right(started)) else IO.raiseError(IllegalStateException())
    )

    asked(api, POST, uri"/pull-tests", sampleText("pull-tests.start.request.json")).map: answer =>
      assertEquals((answer.status, answer.body), (Status.Accepted, Some(sample("pull-tests.start.response.json"))))

  test("POST /pull-tests while the instance runs a speed test answers 409 speed test already running"):
    val api = unused.copy(startSpeedTest = _ => IO.pure(Left(SpeedTestRefusal.AlreadyRunning)))

    asked(api, POST, uri"/pull-tests", sampleText("pull-tests.start.request.json")).map: answer =>
      assertEquals((answer.status, answer.body), (Status.Conflict, error("speed test already running")))

  test("POST /pull-tests with a source that is none of the sources answers 400 and names the field"):
    asked(unused, POST, uri"/pull-tests", """{"source":"tape","hour":"2026120800"}""").map: answer =>
      assertEquals((answer.status, answer.body), (Status.BadRequest, error("invalid request", Some("source"))))

  test("GET /pull-tests answers the list of speed tests"):
    val api = unused.copy(speedTests = IO.pure(sampleAs[SpeedTestList]("pull-tests.list.json")))

    asked(api, GET, uri"/pull-tests").map: answer =>
      assertEquals((answer.status, answer.body), (Status.Ok, Some(sample("pull-tests.list.json"))))

  for file <- List("pull-test.running.json", "pull-test.done.json", "pull-test.failed.json") do
    test(s"GET /pull-tests/{id} answers a speed test as $file has it"):
      val api = unused.copy(speedTest = _ => IO.pure(Some(sampleAs[SpeedTest](file))))

      asked(api, GET, uri"/pull-tests" / id.toString).map: answer =>
        assertEquals((answer.status, answer.body), (Status.Ok, Some(sample(file))))

  test("GET /pull-tests/{id} of an id that names no speed test answers 404 unknown speed test"):
    asked(unused.copy(speedTest = _ => IO.none), GET, uri"/pull-tests" / id.toString).map: answer =>
      assertEquals((answer.status, answer.body), (Status.NotFound, error("unknown speed test")))

  test("GET /service/readiness answers every dependency and the queue"):
    val api = unused.copy(serviceReadiness = IO.pure(sampleAs[ServiceReadiness]("service.readiness.json")))

    asked(api, GET, uri"/service/readiness").map: answer =>
      assertEquals((answer.status, answer.body), (Status.Ok, Some(sample("service.readiness.json"))))

  test("GET /startup answers 204 once the instance has started, and 503 not ready before"):
    for
      before <- asked(unused.copy(started = IO.pure(false)), GET, uri"/startup")
      after <- asked(unused.copy(started = IO.pure(true)), GET, uri"/startup")
    yield
      assertEquals((before.status, before.body), (Status.ServiceUnavailable, error("not ready")))
      assertEquals((after.status, after.body), (Status.NoContent, None))

  test("GET /readiness answers 204 while the database answers, and 503 not ready while it does not"):
    val started = unused.copy(started = IO.pure(true))
    for
      up <- asked(started.copy(ready = IO.pure(true)), GET, uri"/readiness")
      down <- asked(started.copy(ready = IO.pure(false)), GET, uri"/readiness")
    yield
      assertEquals((up.status, up.body), (Status.NoContent, None))
      assertEquals((down.status, down.body), (Status.ServiceUnavailable, error("not ready")))

  test("GET /readiness answers 503 before the instance has started, without asking the database"):
    asked(unused.copy(started = IO.pure(false)), GET, uri"/readiness").map: answer =>
      assertEquals(answer.status, Status.ServiceUnavailable)

  test("GET /liveness answers 204 while the instance works, before it has started too, and 503 when it is stuck"):
    for
      working <- asked(unused.copy(alive = IO.pure(true)), GET, uri"/liveness")
      stuck <- asked(unused.copy(alive = IO.pure(false)), GET, uri"/liveness")
    yield
      assertEquals((working.status, working.body), (Status.NoContent, None))
      assertEquals(stuck.status, Status.ServiceUnavailable)

  for (method, uri) <- List(GET -> uri"/nowhere", DELETE -> uri"/replays", GET -> uri"/replays/not-an-id") do
    test(s"$method $uri is no endpoint and answers 404 not found"):
      asked(unused, method, uri).map: answer =>
        assertEquals((answer.status, answer.body), (Status.NotFound, error("not found")))

  test("a request that breaks down answers 500 internal error, and logs the class of the error without its message"):
    val api = unused.copy(replay = _ => IO.raiseError(IllegalStateException("CANARY-row")))

    CapturedLogs
      .during(asked(api, GET, uri"/replays" / id.toString))
      .map: captured =>
        assertEquals(
          (captured.result.status, captured.result.body),
          (Status.InternalServerError, error("internal error"))
        )
        assert(captured.logs.exists(_.contains("java.lang.IllegalStateException")), captured.logs)
        assertEquals(captured.logs.filter(_.contains("CANARY-")), Nil)
