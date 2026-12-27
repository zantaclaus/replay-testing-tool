package replay.protocol

import io.circe.Json
import io.circe.parser.parse
import io.circe.syntax.*
import munit.FunSuite
import replay.protocol.Fixtures.*

import scala.compiletime.constValue
import scala.deriving.Mirror

class FrameJsonSpec extends FunSuite:

  private inline def ordinalsOf[A](using frames: Mirror.SumOf[A]): List[Int] =
    List.range(0, constValue[Tuple.Size[frames.MirroredElemTypes]])

  for frame <- toEngine do
    test(s"the tool's frame ${frame.productPrefix} reads back from its JSON"):
      assertEquals(frame.asJson.as[ToEngine], Right(frame))

  for frame <- fromEngine do
    test(s"the engine's frame ${frame.productPrefix} reads back from its JSON"):
      assertEquals(frame.asJson.as[FromEngine], Right(frame))

  test("every frame of the protocol has a fixture, so none goes untested"):
    assertEquals(toEngine.map(_.ordinal).sorted, ordinalsOf[ToEngine])
    assertEquals(fromEngine.map(_.ordinal).sorted, ordinalsOf[FromEngine])

  test("a frame is a JSON object that names its type"):
    val expected = """{
      "type": "StartHour",
      "attempt": {"replay": "7f3c2a10-5b1e-4c1d-9a55-0d2f6f1f3b01", "hour": "2026120109", "number": 2},
      "runTimeLimit": 30000,
      "maxNonMatchRuns": 10000
    }"""

    assertEquals(Right(startHour.asJson), parse(expected))

  test("a frame without fields is only its type"):
    assertEquals((ToEngine.Shutdown: ToEngine).asJson, Json.obj("type" -> Json.fromString("Shutdown")))

  test("the first frame of an engine states the protocol and adapter-api versions as plain numbers"):
    assertEquals(Right(ready.asJson), parse("""{"type": "Ready", "protocol": 1, "adapterApi": 1}"""))

  private val hourFailed: FromEngine =
    FromEngine.HourFailed(attempt, HourFailure.UnreadableExport, exception = Some("java.io.IOException"))

  test("a failed hour carries a fixed word and the class of what was thrown, and nothing else"):
    val expected = """{
      "type": "HourFailed",
      "attempt": {"replay": "7f3c2a10-5b1e-4c1d-9a55-0d2f6f1f3b01", "hour": "2026120109", "number": 2},
      "failure": "unreadable export",
      "exception": "java.io.IOException"
    }"""

    assertEquals(Right(hourFailed.asJson), parse(expected))

  test("an hour's timings are written in milliseconds"):
    assertEquals(
      hourDone.asJson.hcursor.downField("timings").focus,
      parse("""{"waitingMillis": 40, "replayingMillis": 95000}""").toOption
    )

  test("a failure word outside the fixed words is not a frame"):
    val freeText = hourFailed.asJson.mapObject(_.add("failure", "ada@example.com".asJson))

    assert(freeText.as[FromEngine].isLeft)

  test("a frame of the other direction is not a frame"):
    assert((ToEngine.Shutdown: ToEngine).asJson.as[FromEngine].isLeft)
    assert(ready.asJson.as[ToEngine].isLeft)

  test("a field this version does not know is ignored"):
    val newer = ready.asJson.mapObject(_.add("build", "abc".asJson))

    assertEquals(newer.as[FromEngine], Right(ready))

  test("coverage data that is not base64 is not a frame"):
    val broken = coverage.asJson.mapObject(_.add("chunk", "not base64!".asJson))

    assert(broken.as[FromEngine].isLeft)

  test("the engine names a failed hour with fixed words"):
    assertEquals(
      HourFailure.values.toList.map(_.word),
      List("no export", "unreadable export", "bucket unreachable", "lanes exhausted")
    )

  test("the engine names a failed start with fixed words"):
    assertEquals(StartFailure.values.toList.map(_.word), List("adapter not loaded", "adapter-api unsupported"))
