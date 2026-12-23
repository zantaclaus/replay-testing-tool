package replay.protocol

import munit.FunSuite
import replay.protocol.Fixtures.*

class ChunkingSpec extends FunSuite:

  test("a few non-Match runs go in one frame"):
    val runs = List(nonMatchRun(row = 1), nonMatchRun(row = 2))

    assertEquals(FromEngine.nonMatchRuns(attempt, runs), List(FromEngine.NonMatchRuns(attempt, runs)))

  test("no non-Match runs need no frame"):
    assertEquals(FromEngine.nonMatchRuns(attempt, Nil), Nil)

  test("10,000 non-Match runs are cut into several frames, every one far under the frame limit"):
    val runs = (1 to 10_000).map(row => nonMatchRun(row))

    val frames = FromEngine.nonMatchRuns(attempt, runs)
    val sizes = frames.map(frame => Framing.encode[FromEngine](frame).map(_.length).getOrElse(Int.MaxValue))

    assert(frames.size > 1)
    assert(sizes.forall(_ < 2 * Protocol.ChunkBytes), sizes)

  test("the frames hold every non-Match run once, in the order given"):
    val runs = (1 to 10_000).map(row => nonMatchRun(row)).toList

    assertEquals(FromEngine.nonMatchRuns(attempt, runs).flatMap(_.runs), runs)

  test("a run larger than a chunk travels alone"):
    val large = nonMatchRun(row = 2, runId = "r" * (Protocol.ChunkBytes + 1))
    val runs = List(nonMatchRun(row = 1), large, nonMatchRun(row = 3))

    assertEquals(
      FromEngine.nonMatchRuns(attempt, runs).map(_.runs.map(_.position.row)),
      List(List(1L), List(2L), List(3L))
    )

  test("coverage data is cut into frames under the frame limit that join back to the data"):
    val data = Array.tabulate[Byte](3 * Protocol.ChunkBytes + 17)(index => (index % 251).toByte)

    val frames = FromEngine.coverage(attempt, data)

    assertEquals(frames.size, 4)
    assert(frames.forall(frame => Framing.encode[FromEngine](frame).isRight))
    assertEquals(frames.toArray.flatMap(_.chunk.bytes).toList, data.toList)

  test("empty coverage data is still one frame, so that it is not taken for no coverage"):
    assertEquals(FromEngine.coverage(attempt, Array.emptyByteArray).map(_.chunk.bytes.length), List(0))
