package replay.engine.lanes

import io.circe.Json
import munit.FunSuite
import replay.domain.Fixtures.hour
import replay.domain.Reason
import replay.engine.fixture.EngineHarness.attempt
import replay.engine.fixture.Values.call
import replay.engine.fixture.{EngineHarness, Runs}
import replay.recording.RecordedRun

/** Handlers whose `replay` returns although the run went wrong, replayed in a lane. */
class HandlerEndingsSpec extends FunSuite:

  private def reasonFor(run: RecordedRun): List[Reason] =
    EngineHarness(lanes = 1, Map(hour("2026120109") -> Vector(Vector(run))))
      .replay(attempt("2026120109"))
      .nonMatchRuns
      .map(_.reason)

  test("a handler that catches the refusal of an unrecorded call and returns is still an unrecorded call"):
    val asks = List(Runs.ask("inventory", "lookup"))
    val run = Runs.faithful("run-0").copy(input = Runs.input(asks, Json.obj(), ending = "swallow"))

    assertEquals(reasonFor(run), List(Reason.unrecordedCall(call("inventory", "lookup"))))

  test("a handler that returns null is unit failed"):
    val run = Runs.faithful("run-0").copy(input = Runs.input(Nil, Json.obj(), ending = "null"))

    assertEquals(reasonFor(run), List(Reason.outputNotJson))
