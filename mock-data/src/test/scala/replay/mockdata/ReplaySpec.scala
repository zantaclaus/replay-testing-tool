package replay.mockdata

import munit.FunSuite
import replay.mockdata.Fixtures.*
import replay.mockdata.SampleBuild.v1
import replay.mockdata.SampleHandler.{AllocateOrder, ReleaseOrder}

class ReplaySpec extends FunSuite:

  test("every run of a clean hour replays through v1's adapter to the output that was recorded, byte for byte"):
    val runs = runsOf(hour("2026120105"), peak = 50_000).map(_.row.run)

    val replayedDifferently = runs.filter(run => replayThrough(v1, AllocateOrder, run) != text(run.output))

    assert(runs.size > 2_000)
    assertEquals(replayedDifferently.map(_.runId), Vector.empty)

  test("every release-order run replays through v1's adapter to the output that was recorded"):
    val runs = runsOf(afternoon, peak = 5_000).filter(_.planted == Planted.Release).map(_.row.run)

    val replayedDifferently = runs.filter(run => replayThrough(v1, ReleaseOrder, run) != text(run.output))

    assert(runs.nonEmpty)
    assertEquals(replayedDifferently.map(_.runId), Vector.empty)

  test("a recorded state is the state of the recorded output"):
    val runs =
      runsOf(afternoon).filter(run => run.planted.isInstanceOf[Planted.Allocation] || run.planted == Planted.Release)

    assert(runs.forall(run => text(run.row.run.output).contains(s""""state":"${run.row.run.state}"""")))

  test("a run with a dropped call asks for a call its recording lacks, and that is the call the oracle names"):
    val dropped = runsOf(afternoon, peak = 5_000).collect:
      case GeneratedRun(row, Planted.DroppedCall(call)) => row.run -> call.text

    val asked = dropped.map((run, _) => intercept[Unrecorded](replayThrough(v1, AllocateOrder, run)).call)

    assert(dropped.nonEmpty)
    assertEquals(asked, dropped.map((_, call) => call))

  test("a malformed input is refused by v1's adapter"):
    val malformed = runsOf(afternoon).filter(_.planted == Planted.MalformedInput).map(_.row.run)

    // The exception is of the JSON library the sample handler was built with, which is not the one on this class path.
    val refusedAs = malformed.map(run => intercept[Exception](replayThrough(v1, AllocateOrder, run)).getClass.getName)

    assert(malformed.nonEmpty)
    assertEquals(refusedAs.distinct, Vector("io.circe.ParsingFailure"))
