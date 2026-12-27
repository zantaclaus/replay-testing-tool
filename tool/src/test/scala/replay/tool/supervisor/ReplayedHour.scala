package replay.tool.supervisor

import replay.domain.Fixtures.{path, rule}
import replay.domain.*
import replay.protocol.{AttemptId, CoverageChunk, FromEngine, HourGroup, HourTimings}

import scala.concurrent.duration.DurationInt

/** An hour of three runs that all differ, as an engine sends it. */
object ReplayedHour:

  val counts: VerdictCounts =
    VerdictCounts(matched = 0, expectedMismatch = 0, mismatch = 3, couldNotReplay = 0, replayErrors = 0)
  val timings: HourTimings = HourTimings(waiting = 5.millis, replaying = 40.millis)
  val ruleHits: RuleHits = RuleHits.oneRun(List(rule(RuleKind.Ignore, "state:/traceId")))

  private val totalChanged = Differences.of(List(Difference(path("state:/total"), DifferenceKind.Changed)))
  val groups: List[HourGroup] = List(HourGroup(Reason.difference(totalChanged), runs = 3, first = Position(0, 0)))

  /** The runs name their attempt, so a run that reached another attempt shows. */
  def nonMatchRuns(attempt: AttemptId): List[NonMatchRun] =
    List(0L, 1L, 2L).map(row => nonMatchRun(attempt, Position(file = 0, row)))

  val coverage: Array[Byte] = Array[Byte](1, 2, 3, 4, 5)

  /** What becomes of an attempt the engine sends all of [[frames]] for. */
  def outcome(attempt: AttemptId): HourOutcome.Done =
    HourOutcome.Done(counts, groups, ruleHits, nonMatchRuns(attempt), Some(coverage), timings)

  /** The runs and the coverage data each come in two frames. */
  def frames(attempt: AttemptId): List[FromEngine] =
    val (firstRuns, lastRuns) = nonMatchRuns(attempt).splitAt(2)
    val (firstBytes, lastBytes) = coverage.splitAt(3)
    List(
      FromEngine.Progress(attempt, runsDone = 1, runsTotal = 3),
      FromEngine.NonMatchRuns(attempt, firstRuns),
      FromEngine.Coverage(attempt, CoverageChunk(firstBytes)),
      FromEngine.NonMatchRuns(attempt, lastRuns),
      FromEngine.Coverage(attempt, CoverageChunk(lastBytes)),
      done(attempt, coverageChunks = 2)
    )

  def done(attempt: AttemptId, coverageChunks: Int): FromEngine =
    FromEngine.HourDone(attempt, counts, groups, ruleHits, coverageChunks, timings)

  /** A run that is none of [[nonMatchRuns]]. */
  def strayRun(attempt: AttemptId): FromEngine =
    FromEngine.NonMatchRuns(attempt, List(nonMatchRun(attempt, Position(file = 9, row = 9))))

  private def nonMatchRun(attempt: AttemptId, position: Position) =
    NonMatchRun(position, s"run-${attempt.number}-${position.row}", Reason.difference(totalChanged), totalChanged)
