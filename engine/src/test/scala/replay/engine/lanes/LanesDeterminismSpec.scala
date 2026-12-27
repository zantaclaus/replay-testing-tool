package replay.engine.lanes

import io.circe.Json
import io.circe.syntax.*
import munit.FunSuite
import replay.domain.Fixtures.hour
import replay.domain.{ReasonKind, RuleKind, VerdictCounts}
import replay.engine.fixture.EngineHarness.{attempt, Replayed}
import replay.engine.fixture.Values.{approved, proposed}
import replay.engine.fixture.{EngineHarness, Runs}
import replay.recording.RecordedRun

import scala.concurrent.duration.DurationInt

class LanesDeterminismSpec extends FunSuite:

  override val munitTimeout = 3.minutes

  private val lookup = Runs.ask("inventory", "lookup", Json.obj("sku" := "a", "traceId" := "new"))
  private val recordedLookup = lookup.copy(request = Json.obj("sku" := "a", "traceId" := "recorded"))

  /** Sixteen kinds of run, one per residue of the run's number, so that every verdict and every reason kind is in the
    * hour many times over, spread over its whole length.
    */
  private def run(number: Int): RecordedRun =
    val runId = s"run-$number"
    val faithful = Runs.faithful(runId, result = Json.obj("total" := number))
    number % 16 match
      // Could not replay, and no replay error: the task type is out of scope, the state is, the output is missing.
      case 0 => faithful.copy(taskType = "release-order")
      case 1 => faithful.copy(state = "ARCHIVED")
      case 2 => faithful.copy(output = None)
      // Could not replay, as a replay error: bad input, an output that is not JSON.
      case 3 => faithful.copy(input = Runs.bytes("{"))
      case 4 => faithful.copy(input = Runs.input(Nil, Json.obj(), ending = "garbage"))
      // Mismatch: an unrecorded call, a new-path error, a changed value.
      case 5 => faithful.copy(input = Runs.input(List(Runs.ask("fraud", "screen")), Json.obj("total" := number)))
      case 6 => faithful.copy(input = Runs.input(Nil, Json.obj(), ending = "throw"))
      case 7 => faithful.copy(output = Runs.output(Nil, Json.obj("total" := -1)))
      // Expected mismatch: the scripted adapter's rule on `renamed` is approved.
      case 8 => faithful.copy(output = Runs.output(Nil, Json.obj("total" := number, "renamed" := 1)))
      // Mismatch: its rule on `rounded` is only proposed.
      case 9 => faithful.copy(input = Runs.input(Nil, Json.obj("total" := number, "rounded" := 2)))
      // Match: the request differs by its trace id alone, which a rule ignores.
      case 10 =>
        faithful.copy(
          input = Runs.input(List(lookup), Json.obj()),
          calls = Runs.recordedCalls(List(recordedLookup)),
          output = Runs.output(List(recordedLookup), Json.obj())
        )
      // Mismatch: a recorded call is no longer made.
      case 11 => faithful.copy(calls = Runs.recordedCalls(List(Runs.ask("quota", "reserve"))))
      // Match.
      case _ => faithful

  // Two runs that would be a Match hang and time out instead: one in the first data file, one in the last.
  private val slowRuns = Set(700, 2909)

  private def runs(count: Int): Vector[RecordedRun] =
    Vector.tabulate(count): number =>
      if slowRuns(number) then Runs.faithful(s"run-$number").copy(input = Runs.input(Nil, Json.obj(), ending = "hang"))
      else run(number)

  private val files = runs(3200).grouped(1300).toVector

  private def replayed(lanes: Int): Replayed =
    EngineHarness(lanes, Map(hour("2026120109") -> files))
      .replay(attempt("2026120109"), runTimeLimit = 3.seconds, maxNonMatchRuns = 400)

  private lazy val oneLane = replayed(lanes = 1)
  private lazy val sixteenLanes = replayed(lanes = 16)

  test("an hour replayed in 1 lane and in 16 lanes gives the same counts"):
    assertEquals(sixteenLanes.done.counts, oneLane.done.counts)

  test("an hour replayed in 1 lane and in 16 lanes gives the same groups in the same order"):
    assertEquals(sixteenLanes.done.groups, oneLane.done.groups)

  test("an hour replayed in 1 lane and in 16 lanes gives the same rule hits"):
    assertEquals(sixteenLanes.done.ruleHits, oneLane.done.ruleHits)

  test("an hour replayed in 1 lane and in 16 lanes keeps the same non-Match runs in the same order"):
    assertEquals(sixteenLanes.nonMatchRuns, oneLane.nonMatchRuns)

  test("the hour holds every verdict: the counts are those of the runs that were written"):
    // 200 runs of each of the 16 kinds: 5 kinds are a Match, 1 an expected mismatch, 5 a mismatch, and 5 could not be
    // replayed, 2 of them as replay errors. The 2 slow runs are a timeout each and not a Match.
    assertEquals(
      oneLane.done.counts,
      VerdictCounts(matched = 998, expectedMismatch = 200, mismatch = 1000, couldNotReplay = 1002, replayErrors = 402)
    )

  test("the hour holds every reason kind"):
    assertEquals(oneLane.done.groups.map(_.reason.kind).toSet, ReasonKind.values.toSet)

  test("the kept non-Match runs are the first 400 of the hour by position"):
    val positions = oneLane.nonMatchRuns.map(_.position)

    assertEquals(positions.size, 400)
    assertEquals(positions, positions.sorted)
    assert(positions.forall(position => position.file == 0 && position.row < 600), positions.last)

  test("each rule is counted by the runs it applied in, and a proposed rule by those it would apply in"):
    val hits = oneLane.done.ruleHits

    assertEquals(hits.of(approved(RuleKind.Ignore, "call:*.*:request/traceId")), 200L)
    assertEquals(hits.of(approved(RuleKind.Expected, "state:/result/renamed")), 200L)
    assertEquals(hits.of(proposed(RuleKind.Expected, "state:/result/rounded")), 200L)
    assertEquals(hits.of(approved(RuleKind.Mask, "state:/result/never")), 0L)
