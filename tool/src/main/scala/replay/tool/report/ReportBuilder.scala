package replay.tool.report

import cats.effect.IO
import cats.syntax.all.*
import doobie.Transactor
import doobie.implicits.*
import org.typelevel.log4cats.slf4j.Slf4jLogger
import replay.domain.{Description, Differences, Digest, Hour, Position, RuleHits, VerdictCounts}
import replay.tool.queue.HourStatus
import replay.tool.vocabulary.{ReportWarning, Totals}

import java.util.UUID
import scala.concurrent.duration.{DurationInt, FiniteDuration}

/** Builds the report of a replay whose hours have all ended, in memory that does not grow with the replay.
  *
  * Counts are sums the database makes over `replay_hour` and `hour_group`, exact for every run. The stored non-Match
  * runs are read only to find examples: one hour at a time, a page at a time, and no further than the groups need.
  */
private[report] final class ReportBuilder(
    transactor: Transactor[IO],
    examplesPerGroup: Int,
    description: (Digest, String) => IO[Option[Description]],
    coverage: UUID => IO[CoverageOutcome]
):

  private val logger = Slf4jLogger.getLogger[IO]

  def build(claim: FinalizeClaim): IO[Report] =
    for
      hourRows <- ReportRows.hours(claim.replay).transact(transactor)
      hours = hourRows.map(_.hour)
      totals = Totals(hours.map(_.totals.counts).foldLeft(VerdictCounts.none)(_ + _))
      groups <- groupsOf(claim.replay)
      finished = hours.collect { case hour if hour.status == HourStatus.Finished => hour.hour }
      examples <- finished.foldLeftM(Examples.noneYet(groups, examplesPerGroup))(fill(claim.replay))
      differences <- ReportRows.differences(claim.replay, groups.flatMap(examples.firstOf)).transact(transactor)
      measured <- coverageOf(claim)
      // Read after the coverage, which asks an adapter that has not described itself yet once more.
      described <- description(claim.imageDigest, claim.handler)
    yield
      val ruleHits = hourRows.flatMap(_.ruleHits).foldLeft(RuleHits.none)(_ + _)
      Report(
        totals,
        groups.map(group => shown(group, totals, examples, differences)),
        described.toList.flatMap(_.rules).map(rule => RuleRuns(rule, ruleHits.of(rule))),
        hours,
        measured.coverage,
        (measured.warnings ++ Option.when(described.isEmpty)(ReportWarning.RulesUnknown)).distinct
      )

  private def groupsOf(replay: UUID): IO[List[GroupRuns]] =
    ReportRows
      .groups(replay)
      .compile
      .fold(ReportGroups.upTo(ReportGroups.MaxGroups))(_.add(_))
      .transact(transactor)
      .map(_.largestFirst)

  private def fill(replay: UUID)(examples: Examples, hour: Hour): IO[Examples] =
    def from(examples: Examples, after: Option[Position]): IO[Examples] =
      if !examples.wants(hour) then IO.pure(examples)
      else
        ReportRows
          .storedRuns(replay, hour, after, ReportBuilder.PageRows)
          .transact(transactor)
          .flatMap: runs =>
            val filled = runs.foldLeft(examples)(_.add(hour, _))
            if runs.sizeIs < ReportBuilder.PageRows then IO.pure(filled)
            else from(filled, Some(runs.last.position))
    from(examples, None)

  private def shown(
      group: GroupRuns,
      totals: Totals,
      examples: Examples,
      differences: Map[RunPlace, Differences]
  ): Group =
    Group(
      group.reason,
      group.runs,
      share = group.runs.toDouble / totals.counts.runs,
      group.firstHour,
      group.lastHour,
      examples.of(group),
      examples.firstOf(group).flatMap(differences.get).filter(_.total > 0)
    )

  /** A failure in coverage never fails a replay: it becomes a warning, and the log keeps only its class. */
  private def coverageOf(claim: FinalizeClaim): IO[CoverageOutcome] =
    if !claim.coverage then IO.pure(CoverageOutcome(Coverage.Off, Nil))
    else
      coverage(claim.replay)
        .timeout(ReportBuilder.CoverageDeadline)
        .handleErrorWith: error =>
          logger
            .warn(s"coverage of replay ${claim.replay} failed: ${error.getClass.getName}")
            .as(CoverageOutcome(Coverage.NotMeasured, List(ReportWarning.CoverageAnalysisFailed)))

private[report] object ReportBuilder:

  /** Stored non-Match runs read by one query. */
  val PageRows = 1000

  /** Analysing coverage may have to pull the image first. Past this, the report says coverage was not measured. */
  val CoverageDeadline: FiniteDuration = 10.minutes
