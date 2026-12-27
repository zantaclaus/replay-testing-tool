package replay.engine.hour

import munit.FunSuite
import replay.domain.{Differences, Position, Reason, ReasonKind, RuleHits, RuleKind, VerdictCounts}
import replay.engine.fixture.Runs
import replay.engine.fixture.Values.approved
import replay.engine.verdict.RunResult
import replay.protocol.HourGroup
import replay.recording.PositionedRun

import scala.util.Random

class HourResultSpec extends FunSuite:

  private val aMatch = RunResult(reason = None, Differences.none, Nil)

  private def difference(detail: String): RunResult = RunResult.without(Reason(ReasonKind.Difference, detail))

  private def at(file: Int, row: Long): PositionedRun =
    PositionedRun(Position(file, row), Runs.faithful(s"run-$file-$row"))

  private def resultOf(runs: Seq[(PositionedRun, RunResult)], maxNonMatchRuns: Int = 10_000): HourResult =
    val result = new HourResult(maxNonMatchRuns)
    runs.foreach(result.add(_, _))
    result

  test("every run is counted under its verdict, and replay errors among those that could not be replayed"):
    val result = resultOf(
      List(
        at(0, 0) -> aMatch,
        at(0, 1) -> aMatch,
        at(0, 2) -> RunResult.without(Reason.approvedRules(Nil)),
        at(0, 3) -> difference("state:/total"),
        at(0, 4) -> RunResult.without(Reason.stateOutOfScope),
        at(0, 5) -> RunResult.without(Reason.timeout)
      )
    )

    assertEquals(
      result.counts,
      VerdictCounts(matched = 2, expectedMismatch = 1, mismatch = 1, couldNotReplay = 2, replayErrors = 1)
    )

  test("runs with the same reason form one group, counted, with the position of its first run"):
    val result = resultOf(
      List(at(1, 4) -> difference("state:/total"), at(0, 9) -> difference("state:/total"), at(1, 0) -> aMatch)
    )

    assertEquals(
      result.groups,
      List(HourGroup(Reason(ReasonKind.Difference, "state:/total"), runs = 2, Position(0, 9)))
    )

  test("groups come in the order of their first run"):
    val result = resultOf(
      List(
        at(0, 7) -> difference("state:/late"),
        at(0, 2) -> difference("state:/early"),
        at(0, 5) -> difference("state:/late")
      )
    )

    assertEquals(result.groups.map(_.reason.detail), List("state:/early", "state:/late"))

  test(
    "of more than 500 groups of one size an hour keeps the first 500, and the rest counts into one group per reason kind"
  ):
    val differences = (0 until 520).map(row => at(0, row.toLong) -> difference(s"state:/field$row"))
    val errors =
      (520 until 530).map(row => at(0, row.toLong) -> RunResult.without(Reason(ReasonKind.NewPathError, s"Error$row")))

    val groups = resultOf(Random(7).shuffle(differences ++ errors)).groups

    assertEquals(groups.take(500).map(_.reason.detail), (0 until 500).toList.map(row => s"state:/field$row"))
    assertEquals(
      groups.drop(500),
      List(
        HourGroup(Reason.other(ReasonKind.Difference), runs = 20, first = Position(0, 500)),
        HourGroup(Reason.other(ReasonKind.NewPathError), runs = 10, first = Position(0, 520))
      )
    )
    assertEquals(groups.map(_.runs).sum, 530L)

  test("a large group is kept whole, however many small ones come before it in the hour"):
    val small = (0 until 500).map(row => at(0, row.toLong) -> difference(s"state:/field$row"))
    val large = (500 until 520).map(row => at(0, row.toLong) -> difference("state:/total"))

    val groups = resultOf(Random(5).shuffle(small ++ large)).groups

    assertEquals(
      groups.takeRight(2),
      List(
        HourGroup(Reason(ReasonKind.Difference, "state:/total"), runs = 20, first = Position(0, 500)),
        HourGroup(Reason.other(ReasonKind.Difference), runs = 1, first = Position(0, 499))
      )
    )

  test("the non-Match runs kept are the first by position, in position order, whatever order they finished in"):
    val runs = for file <- 0 to 1; row <- 0 until 50 yield at(file, row.toLong) -> difference("state:/total")

    val result = resultOf(Random(11).shuffle(runs), maxNonMatchRuns = 60)

    val firstSixty = (0 until 50).map(Position(0, _)) ++ (0 until 10).map(Position(1, _))
    assertEquals(result.nonMatchRuns.map(_.position), firstSixty.toList)
    assertEquals(result.counts.mismatch, 100L)

  test("a kept non-Match run holds its run id, its reason and its differences"):
    val kept = resultOf(List(at(0, 3) -> difference("state:/total"))).nonMatchRuns

    assertEquals(
      kept.map(run => (run.runId, run.reason.detail, run.differences)),
      List(("run-0-3", "state:/total", Differences.none))
    )

  test("Matches are counted and not kept"):
    val result = resultOf(List(at(0, 0) -> aMatch))

    assertEquals(result.nonMatchRuns, Nil)
    assertEquals(result.groups, Nil)

  test("a rule's hits are the runs it applied in, Matches included"):
    val ignore = approved(RuleKind.Ignore, "call:*.*:request/traceId")
    val expected = approved(RuleKind.Expected, "state:/total")
    val result = resultOf(
      List(
        at(0, 0) -> aMatch.copy(applied = List(ignore)),
        at(0, 1) -> difference("state:/status").copy(applied = List(ignore, expected)),
        at(0, 2) -> aMatch
      )
    )

    assertEquals(result.ruleHits, RuleHits.oneRun(List(ignore)) + RuleHits.oneRun(List(ignore, expected)))
    assertEquals(result.ruleHits.of(ignore), 2L)
    assertEquals(result.ruleHits.of(expected), 1L)
