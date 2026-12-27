package replay.engine.lanes

import io.circe.Json
import munit.FunSuite
import replay.domain.Fixtures.hour
import replay.domain.{Position, Reason, VerdictCounts}
import replay.engine.ExitStatus
import replay.engine.fixture.EngineHarness.{attempt, inMemory}
import replay.engine.fixture.{EngineHarness, Runs, ScriptedAdapter}
import replay.protocol.{FromEngine, HourFailure}
import replay.recording.RecordedRun

import java.util.concurrent.{LinkedBlockingQueue, TimeUnit}
import scala.concurrent.duration.{DurationInt, DurationLong}

class TimeLimitSpec extends FunSuite:

  /** Long enough for a pause of the machine in an ordinary run, and well under the time a stubborn one goes on. */
  private val limit = 2.seconds

  private def ending(runId: String, how: String): RecordedRun =
    Runs.faithful(runId).copy(input = Runs.input(Nil, Json.obj(), ending = how))

  private def faithful(count: Int, from: Int = 0): Vector[RecordedRun] =
    Vector.tabulate(count)(number => Runs.faithful(s"run-${from + number}"))

  private def harness(lanes: Int, runs: Vector[RecordedRun]): EngineHarness =
    EngineHarness(lanes, Map(hour("2026120109") -> Vector(runs)))

  test("a run that exceeds its time limit is a timeout, and the lane replays the runs after it"):
    val runs = (faithful(10) :+ ending("slow", "hang")) ++ faithful(10, from = 10)

    val replayed = harness(lanes = 1, runs).replay(attempt("2026120109"), limit)

    assertEquals(
      replayed.done.counts,
      VerdictCounts(matched = 20, expectedMismatch = 0, mismatch = 0, couldNotReplay = 1, replayErrors = 1)
    )
    assertEquals(
      replayed.nonMatchRuns.map(run => (run.position, run.runId, run.reason)),
      List((Position(0, 10), "slow", Reason.timeout))
    )

  test("a timeout resets only its own lane: one new adapter instance is made, and the hour's other runs match"):
    val engine = harness(lanes = 4, ending("slow", "hang") +: faithful(400))

    val replayed = engine.replay(attempt("2026120109"), limit)

    assertEquals(replayed.done.counts.matched, 400L)
    assertEquals(replayed.done.counts.couldNotReplay, 1L)
    assertEquals(engine.adaptersMade.get, 4 + 1)

  test("a handler that ignores its interrupt is abandoned: the lane goes on while it is still running"):
    val runs = (faithful(5) :+ ending("stubborn", "ignore interrupts")) ++ faithful(5, from = 5)
    val engine = harness(lanes = 1, runs)
    val started = System.nanoTime()

    val replayed = engine.replay(attempt("2026120109"), limit)

    assert((System.nanoTime() - started).nanos < ScriptedAdapter.StubbornFor, "the hour waited for the handler")
    assertEquals(replayed.done.counts.matched, 10L)
    assertEquals(replayed.nonMatchRuns.map(_.reason), List(Reason.timeout))
    assertEquals(engine.halted, Nil)

  test("what a timed-out run returns in the end is dropped: its hour, still in flight, counts every run once"):
    val abandoned = new LinkedBlockingQueue[Thread]
    val firstFile = ending("stubborn", "ignore interrupts") +: faithful(20)
    val secondFile = faithful(20, from = 20)
    val whole = inMemory(Vector(firstFile, secondFile))
    val batches = whole.batches.toVector
    def onceTheStubbornHandlerIsBack[A](rest: A): A =
      abandoned.poll(1, TimeUnit.MINUTES).join(1.minute.toMillis)
      rest
    val heldOpen = whole.copy(batches = batches.take(1).iterator ++ onceTheStubbornHandlerIsBack(batches.drop(1)))
    val engine =
      new EngineHarness(lanes = 1, _ => Right(heldOpen), () => None, new ScriptedAdapter(_, abandoned.put))
    val warmUps = 2 // the stubborn run was the first thread's, and is not replayed again

    val replayed = engine.replay(attempt("2026120109"), limit)

    assertEquals(
      replayed.done.counts,
      VerdictCounts(matched = 40, expectedMismatch = 0, mismatch = 0, couldNotReplay = 1, replayErrors = 1)
    )
    assertEquals(engine.replays.get, 40 + warmUps, "the thread that was abandoned made the lane warm up again")
    assertEquals(engine.halted, Nil)

  test(
    "with more threads abandoned than there are lanes, the hours in flight fail as lanes exhausted and the JVM halts"
  ):
    // The run that hangs keeps the hour from being done in the moment between the second timeout and the halt.
    val runs = Vector(
      ending("stubborn-1", "ignore interrupts"),
      ending("stubborn-2", "ignore interrupts"),
      ending("slow", "hang")
    ) ++ faithful(5)
    val engine = harness(lanes = 1, runs)

    val replayed = engine.replay(attempt("2026120109"), limit)

    assertEquals(
      replayed.frames.last,
      FromEngine.HourFailed(attempt("2026120109"), HourFailure.LanesExhausted, exception = None)
    )
    assertEquals(engine.awaitHalt(), List(ExitStatus.LanesExhausted))
