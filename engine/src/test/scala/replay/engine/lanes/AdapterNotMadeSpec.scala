package replay.engine.lanes

import io.circe.syntax.*
import munit.FunSuite
import replay.domain.{Reason, VerdictCounts}
import replay.engine.fixture.EngineHarness.{attempt, inMemory}
import replay.engine.fixture.{EngineHarness, Runs, ScriptedAdapter}

class AdapterNotMadeSpec extends FunSuite:

  test("when the adapter's constructor throws in a lane, every run is unit failed and nothing it threw is sent"):
    val runs = Vector.tabulate(20)(number => Runs.faithful(s"run-$number"))
    val engine = new EngineHarness(
      lanes = 2,
      _ => Right(inMemory(Vector(runs))),
      () => None,
      make = _ => throw new IllegalStateException(ScriptedAdapter.Canary)
    )

    val replayed = engine.replay(attempt("2026120109"))

    assertEquals(
      replayed.done.counts,
      VerdictCounts(matched = 0, expectedMismatch = 0, mismatch = 0, couldNotReplay = 20, replayErrors = 20)
    )
    assertEquals(replayed.nonMatchRuns.map(_.reason).distinct, List(Reason.adapterNotMade))
    assert(!replayed.frames.map(_.asJson.noSpaces).mkString.contains(ScriptedAdapter.Canary))
    assertEquals(engine.halted, Nil)
