package replay.protocol

import io.circe.syntax.*
import munit.FunSuite
import replay.protocol.Fixtures.*

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.UTF_8

class FramingSpec extends FunSuite:

  private val decoder = FrameDecoder[FromEngine]

  private def lengthPrefixed(payload: Array[Byte]): Array[Byte] =
    ByteBuffer.allocate(4 + payload.length).putInt(payload.length).put(payload).array

  /** Feeds the pieces one after another and collects every frame, up to the first error. */
  private def feedAll(pieces: Iterable[Array[Byte]]): (Vector[FromEngine], Option[FrameError]) =
    pieces.foldLeft((Vector.empty[FromEngine], Right(decoder): Either[FrameError, FrameDecoder[FromEngine]])) {
      case ((frames, Right(reading)), piece) =>
        val step = reading.feed(piece)
        (frames ++ step.frames, step.next)
      case (stopped, _) => stopped
    } match
      case (frames, next) => (frames, next.left.toOption)

  test("a frame is written as its length in 4 big-endian bytes, then its JSON"):
    val bytes = bytesOf[ToEngine](ToEngine.Shutdown)
    val json = """{"type":"Shutdown"}"""

    assertEquals(bytes.take(4).toList, List[Byte](0, 0, 0, json.length.toByte))
    assertEquals(String(bytes.drop(4), UTF_8), json)

  test("frames read back in the order they were written"):
    assertEquals(feedAll(List(bytesOf(fromEngine*))), (fromEngine.toVector, None))

  test("frames read back when the bytes arrive one at a time"):
    val oneByOne = bytesOf(fromEngine*).map(Array(_))

    assertEquals(feedAll(oneByOne), (fromEngine.toVector, None))

  for size <- List(2, 3, 5, 7, 64, 1000) do
    test(s"frames read back when the bytes arrive $size at a time"):
      assertEquals(feedAll(bytesOf(fromEngine*).grouped(size).toList), (fromEngine.toVector, None))

  test("a frame is given only once its last byte has arrived"):
    val bytes = bytesOf(hourDone)

    val early = decoder.feed(bytes.dropRight(1))
    val complete = early.next.map(_.feed(bytes.takeRight(1)).frames)

    assertEquals(early.frames, Vector.empty)
    assertEquals(complete, Right(Vector(hourDone)))

  test("a read that ends inside the length of the next frame loses nothing"):
    val bytes = bytesOf(hourDone, ready)
    val cut = bytesOf(hourDone).length + 2

    assertEquals(feedAll(List(bytes.take(cut), bytes.drop(cut))), (Vector(hourDone, ready), None))

  test("a read of no bytes changes nothing"):
    val bytes = bytesOf(hourDone)

    assertEquals(feedAll(List(bytes.take(10), Array.emptyByteArray, bytes.drop(10))), (Vector(hourDone), None))

  test("feeding the same decoder twice gives the same frames, because feeding does not change it"):
    val half = decoder.feed(bytesOf(hourDone).take(20)).next.toOption.get
    val rest = bytesOf(hourDone).drop(20)

    assertEquals(half.feed(rest).frames, half.feed(rest).frames)

  test("a frame longer than 8 MiB is refused when it is written"):
    val tooManyRuns =
      FromEngine.NonMatchRuns(attempt, List(nonMatchRun(row = 1, runId = "r" * (Protocol.MaxFrameBytes + 1))))

    assertEquals(Framing.encode[FromEngine](tooManyRuns).left.toOption, Some(FrameError.Oversize))

  test("a length over 8 MiB is refused as soon as it is read, before any of the frame is kept"):
    val length = ByteBuffer.allocate(4).putInt(Protocol.MaxFrameBytes + 1).array

    assertEquals(decoder.feed(length).next.left.toOption, Some(FrameError.Oversize))

  test("a frame of exactly 8 MiB is not refused for its size"):
    val length = ByteBuffer.allocate(4).putInt(Protocol.MaxFrameBytes).array

    assert(decoder.feed(length).next.isRight)

  test("a negative length is refused as oversize"):
    val length = ByteBuffer.allocate(4).putInt(-1).array

    assertEquals(decoder.feed(length).next.left.toOption, Some(FrameError.Oversize))

  for (what, payload) <- List(
      "text that is not JSON" -> "ready when you are",
      "JSON that is not a frame" -> """{"type": "Greeting"}""",
      "JSON that is not an object" -> "[1, 2, 3]",
      "a frame with a field missing" -> """{"type": "Ready", "protocol": 1}""",
      "an empty frame" -> ""
    )
  do
    test(s"$what is reported as malformed"):
      assertEquals(feedAll(List(lengthPrefixed(payload.getBytes(UTF_8)))), (Vector.empty, Some(FrameError.Malformed)))

  for (what, millis) <- List("longer than a duration can hold" -> Long.MaxValue, "below zero" -> -1L) do
    test(s"a frame with a time limit $what is reported as malformed"):
      val frame = startHour.asJson.mapObject(_.add("runTimeLimit", millis.asJson)).noSpaces

      val step = FrameDecoder[ToEngine].feed(lengthPrefixed(frame.getBytes(UTF_8)))

      assertEquals(step, FrameDecoder.Step(Vector.empty[ToEngine], Left(FrameError.Malformed)))

  test("non-Match runs with a call whose name looks like an id are reported as malformed"):
    val frame = (FromEngine.NonMatchRuns(attempt, List(nonMatchRun(row = 17))): FromEngine).asJson.noSpaces
      .replace("state:/lines/*/total", "call:inventory.CANARY-7f3a")

    assertEquals(feedAll(List(lengthPrefixed(frame.getBytes(UTF_8)))), (Vector.empty, Some(FrameError.Malformed)))

  test("garbage bytes are reported as an error and never thrown"):
    val random = scala.util.Random(7)
    val garbage = List.fill(50)(random.nextBytes(64))

    val (frames, error) = feedAll(garbage)

    assertEquals(frames, Vector.empty)
    assert(error.isDefined)

  test("the frames before a malformed one are still given"):
    val bytes = bytesOf(ready) ++ lengthPrefixed("{}".getBytes(UTF_8)) ++ bytesOf(hourDone)

    assertEquals(feedAll(List(bytes)), (Vector(ready), Some(FrameError.Malformed)))
