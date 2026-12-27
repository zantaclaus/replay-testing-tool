package replay.engine.hour

import munit.FunSuite
import replay.domain.{Position, Reason}
import replay.engine.fixture.EngineHarness.attempt
import replay.engine.fixture.Runs
import replay.engine.verdict.RunResult
import replay.protocol.{FromEngine, HourFailure}
import replay.recording.PositionedRun

import scala.collection.mutable
import scala.concurrent.duration.DurationInt

/** Which frames an hour sends, and that none follows the one that ends it. */
class HourInFlightSpec extends FunSuite:

  private val nine = attempt("2026120109")
  private val cancelled = FromEngine.HourCancelled(nine)
  private val aTimeout = RunResult.without(Reason.timeout)

  /** An hour of one non-Match run, with coverage data, and the names of the frames it sent.
    *
    * @param whenSent
    *   runs right after a frame was sent, as a cancel that comes just then would
    */
  private final class OneRunHour(whenSent: PartialFunction[(FromEngine, HourInFlight), Unit] = PartialFunction.empty):
    private val frames = mutable.ListBuffer.empty[FromEngine]

    val hour: HourInFlight =
      new HourInFlight(nine, runTimeLimit = 30.seconds, maxNonMatchRuns = 10, send, () => Some(Array[Byte](1, 2)))

    private def send(frame: FromEngine): Unit =
      frames += frame
      whenSent.applyOrElse((frame, hour), _ => ())

    def sent: List[String] = frames.toList.map(_.productPrefix)

    def last: FromEngine = frames.last

    def replayItsRun(): Unit =
      hour.feeding()
      hour.runStarting()
      hour.record(PositionedRun(Position(0, 0), Runs.faithful("run-0")), aTimeout)

  test("an hour whose runs are all replayed sends its non-Match runs, its coverage data and that it is done"):
    val replayed = new OneRunHour
    replayed.replayItsRun()

    replayed.hour.batchDone()
    replayed.hour.allRead()

    assertEquals(replayed.sent, List("NonMatchRuns", "Coverage", "HourDone"))

  test("an hour that is read to its end is done only when the lanes have replayed its last batch"):
    val replayed = new OneRunHour
    replayed.replayItsRun()

    replayed.hour.allRead()
    val beforeTheLastBatch = replayed.sent
    replayed.hour.batchDone()

    assertEquals(beforeTheLastBatch, Nil)
    assertEquals(replayed.sent, List("NonMatchRuns", "Coverage", "HourDone"))

  test("a cancel that comes while an hour sends its closing frames is acknowledged, and none of the rest follows"):
    val replayed = new OneRunHour({ case (_: FromEngine.NonMatchRuns, hour) => hour.cancel() })
    replayed.replayItsRun()

    replayed.hour.batchDone()
    replayed.hour.allRead()

    assertEquals(replayed.sent, List("NonMatchRuns", "HourCancelled"))

  test(
    "an hour that ends before the cancel for it comes acknowledges it all the same, because the tool waits for that"
  ):
    val replayed = new OneRunHour
    replayed.replayItsRun()
    replayed.hour.batchDone()
    replayed.hour.allRead()

    replayed.hour.cancel()

    assertEquals(replayed.last, cancelled)

  for (ending, end) <- List[(String, HourInFlight => Unit)](
      ("cancelled", _.cancel()),
      ("failed", _.fail(HourFailure.BucketUnreachable, exception = None))
    )
  do
    test(s"what the lanes and the reader still do for an hour that is $ending sends nothing"):
      val replayed = new OneRunHour
      end(replayed.hour)
      val atItsEnd = replayed.sent

      replayed.replayItsRun()
      replayed.hour.reportProgress()
      replayed.hour.batchDone()
      replayed.hour.allRead()
      replayed.hour.fail(HourFailure.UnreadableExport, exception = None)

      assertEquals(atItsEnd.size, 1)
      assertEquals(replayed.sent, atItsEnd)
