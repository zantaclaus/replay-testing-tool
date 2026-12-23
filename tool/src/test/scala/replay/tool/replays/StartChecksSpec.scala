package replay.tool.replays

import io.circe.Json
import io.circe.syntax.*
import munit.FunSuite
import replay.tool.replays.Fixtures.*

class StartChecksSpec extends FunSuite:

  test("a replay of a single hour is in range"):
    assertEquals(StartChecks.range(request(from = "2026120800", to = "2026120800")), Right(()))

  test("a replay whose first hour is after its last is refused"):
    assertEquals(
      StartChecks.range(request(from = "2026120801", to = "2026120800")),
      Left(StartRefusal.FromAfterTo)
    )

  test("a replay of exactly 31 days is in range"):
    assertEquals(StartChecks.range(request(from = "2026120100", to = "2026123123")), Right(()))

  test("a replay of one hour more than 31 days is refused"):
    assertEquals(
      StartChecks.range(request(from = "2026120100", to = "2027010100")),
      Left(StartRefusal.TooManyHours)
    )

  test("a replay that names no lanes runs with the instance's"):
    assertEquals(StartChecks.lanes(request(lanes = None), default = 4), Right(4))

  test("a replay runs with the lanes it names"):
    assertEquals(StartChecks.lanes(request(lanes = Some(8)), default = 4), Right(8))

  for lanes <- List(1, 64) do
    test(s"$lanes lanes are allowed"):
      assertEquals(StartChecks.lanes(request(lanes = Some(lanes)), default = 4), Right(lanes))

  for lanes <- List(0, 65, -1) do
    test(s"$lanes lanes are refused"):
      assertEquals(StartChecks.lanes(request(lanes = Some(lanes)), default = 4), Left(StartRefusal.InvalidLanes))

  test("an image that holds the handler and was built against this tool's adapter-api is accepted"):
    assertEquals(StartChecks.image(request(), image(), supportedAdapterApi), Right(()))

  test("an image built against an older adapter-api is accepted"):
    assertEquals(StartChecks.image(request(), image(adapterApi = 1), supportedAdapterApi = 2), Right(()))

  test("an image built against a newer adapter-api than the tool has is refused"):
    assertEquals(
      StartChecks.image(request(), image(adapterApi = 2), supportedAdapterApi = 1),
      Left(StartRefusal.AdapterApiUnsupported)
    )

  test("a handler the image does not hold is refused"):
    assertEquals(
      StartChecks.image(request(handler = "release-order"), image(handlers = List("allocate-order")), 1),
      Left(StartRefusal.HandlerNotInImage)
    )

  for notAnHour <- List("20261208", "2026120824", "2026133100", "2026-12-08") do
    test(s"a request whose hour is written $notAnHour is not read"):
      val body = request().asJson.mapObject(_.add("from", Json.fromString(notAnHour)))

      assert(body.as[StartReplay].isLeft)

  test("every refusal names the field of the request at fault"):
    val fields = List(
      StartRefusal.FromAfterTo,
      StartRefusal.TooManyHours,
      StartRefusal.InvalidLanes,
      StartRefusal.NoImage(ImageProblem.UnknownImage),
      StartRefusal.AdapterApiUnsupported,
      StartRefusal.HandlerNotInImage
    ).map(_.field)

    assertEquals(fields, List("from", "to", "lanes", "image", "image", "handler"))
