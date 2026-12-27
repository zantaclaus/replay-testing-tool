package replay.engine.lanes

import io.circe.Json
import munit.FunSuite
import replay.domain.Fixtures.hour
import replay.domain.VerdictCounts
import replay.engine.fixture.EngineHarness.attempt
import replay.engine.fixture.{EngineHarness, Runs}
import replay.recording.RecordedRun

/** What a handler does to the lane's thread stays with the run it did it in. */
class LaneThreadSpec extends FunSuite:

  private def run(runId: String, ending: String): RecordedRun =
    Runs.faithful(runId).copy(input = Runs.input(Nil, Json.obj(), ending))

  private val changesTheThread = run("changes the thread", "leave the thread changed")
  private val needsTheThread = run("needs the thread", "need the thread unchanged")

  private def allMatch(runs: Long): VerdictCounts =
    VerdictCounts(matched = runs, expectedMismatch = 0, mismatch = 0, couldNotReplay = 0, replayErrors = 0)

  test("an interrupt and a context class loader that a run leaves behind do not reach the next run"):
    val engine = EngineHarness(lanes = 1, Map(hour("2026120109") -> Vector(Vector(changesTheThread, needsTheThread))))

    assertEquals(engine.replay(attempt("2026120109")).done.counts, allMatch(2))

  test("an interrupt that the last run of an hour leaves behind does not end the lane"):
    val engine = EngineHarness(
      lanes = 1,
      Map(
        hour("2026120109") -> Vector(Vector(changesTheThread)),
        hour("2026120110") -> Vector(Vector(needsTheThread))
      )
    )
    val _ = engine.replay(attempt("2026120109"))

    assertEquals(engine.replay(attempt("2026120110")).done.counts, allMatch(1))
    assertEquals(engine.halted, Nil)
