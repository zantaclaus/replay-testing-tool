package replay.tool.report

import cats.effect.IO
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.domain.*
import replay.tool.database.PostgresSuite
import replay.tool.queue.{AttemptCause, HourFailureCause, HourStatus}
import replay.tool.replays.Totals
import replay.tool.report.Fixtures.*

import java.util.UUID

class ReportBuilderSpec extends PostgresSuite:

  private val later = midnight.next

  private def reportOf(
      replay: UUID,
      examplesPerGroup: Int = 3,
      description: Option[Description] = None,
      coverage: Option[IO[CoverageOutcome]] = None
  ): IO[Report] =
    ReportBuilder(
      transactor,
      thresholds,
      examplesPerGroup,
      (_, _) => IO.pure(description),
      _ => coverage.getOrElse(IO.raiseError(AssertionError("coverage was asked for")))
    ).build(claimOf(replay, coverage = coverage.isDefined))

  private def stored(setUp: UUID => ConnectionIO[Unit]): IO[UUID] =
    insertReplay().flatTap(setUp).transact(transactor)

  private def nonMatch(report: Report): Long = report.totals.counts.runs - report.totals.counts.matched

  test("the totals are the sums of the counts of every hour"):
    val replay = stored: replay =>
      insertFinishedHour(replay, midnight, matched = 90, statusChanged -> 6, renamed -> 3, Reason.badInput -> 1) *>
        insertFinishedHour(replay, later, matched = 50, statusChanged -> 4)

    assertIO(
      replay.flatMap(reportOf(_)).map(_.totals),
      Totals(VerdictCounts(matched = 140, expectedMismatch = 3, mismatch = 10, couldNotReplay = 1, replayErrors = 1))
    )

  test("a group has the runs of its reason in every hour, its share of all runs, and its first and last hour"):
    val replay = stored: replay =>
      insertFinishedHour(replay, midnight, matched = 60, renamed -> 10) *>
        insertFinishedHour(replay, later, matched = 0, statusChanged -> 6) *>
        insertFinishedHour(replay, later.next, matched = 10, statusChanged -> 14)

    assertIO(
      replay.flatMap(reportOf(_)).map(_.groups.map(_.copy(examples = Nil))),
      List(
        Group(statusChanged, runs = 20, share = 0.2, later, later.next, Nil, None),
        Group(renamed, runs = 10, share = 0.1, midnight, midnight, Nil, None)
      )
    )

  test("groups are sorted by run count, then by reason kind and detail whatever the collation of the database"):
    val lowerCase = Reason(ReasonKind.Difference, "state:/lines")
    val upperCase = Reason(ReasonKind.Difference, "state:/Lines")
    val replay = stored: replay =>
      insertFinishedHour(
        replay,
        midnight,
        0,
        fraudScreen -> 5,
        lowerCase -> 5,
        upperCase -> 5,
        renamed -> 5,
        statusChanged -> 9
      )

    assertIO(
      replay.flatMap(reportOf(_)).map(_.groups.map(_.reason)),
      List(statusChanged, renamed, upperCase, lowerCase, fraudScreen)
    )

  test("the groups add up to the runs that are not a Match when an hour stored only its first 10,000 of them"):
    val replay = stored: replay =>
      insertFinishedHour(replay, midnight, matched = 500, statusChanged -> 9000, totalChanged -> 3500) *>
        sql"""INSERT INTO non_match_run
                (replay_id, hour, position_file, position_row, run_id, reason_kind, reason_detail, differences)
              SELECT $replay, ${midnight.text}, 0, row, 'run-' || row, 'difference', ${statusChanged.detail},
                     '{"kept": [], "total": 0}'::jsonb
              FROM generate_series(0, 9999) AS row""".update.run.void

    for report <- replay.flatMap(reportOf(_))
    yield
      assertEquals(report.groups.map(_.runs), List(9000L, 3500L))
      assertEquals(report.groups.map(_.runs).sum, nonMatch(report))
      assertEquals(report.groups.map(_.examples.size), List(3, 0))

  test("more distinct reasons than a report holds are counted as other, and the groups still add up"):
    val reasons = ReportGroups.MaxGroups + 25
    val replay = stored: replay =>
      insertHour(replay, midnight, counts = VerdictCounts(0, 0, mismatch = reasons * 2L + 1, 0, 0)) *>
        sql"""INSERT INTO hour_group (replay_id, hour, seq, reason_kind, reason_detail, runs, first_file, first_row)
              SELECT $replay, ${midnight.text}, n, 'difference', 'state:/field' || n, CASE n WHEN 0 THEN 3 ELSE 2 END,
                     0, n
              FROM generate_series(0, ${reasons - 1}) AS n""".update.run.void

    for report <- replay.flatMap(reportOf(_))
    yield
      assertEquals(report.groups.size, ReportGroups.MaxGroups + 1)
      assertEquals(report.groups.find(_.reason == Reason.other(ReasonKind.Difference)).map(_.runs), Some(50L))
      assertEquals(report.groups.map(_.runs).sum, nonMatch(report))

  test("the examples of a group are its first runs in hour and position order"):
    val replay = stored: replay =>
      insertFinishedHour(replay, midnight, 0, statusChanged -> 2, renamed -> 1) *>
        insertFinishedHour(replay, later, 0, statusChanged -> 2) *>
        insertRun(replay, later, row = 1, statusChanged) *>
        insertRun(replay, later, row = 8, statusChanged) *>
        insertRun(replay, midnight, row = 9, statusChanged) *>
        insertRun(replay, midnight, row = 4, renamed) *>
        insertRun(replay, midnight, row = 2, statusChanged)

    assertIO(
      replay.flatMap(reportOf(_, examplesPerGroup = 3)).map(_.groups.map(_.examples)),
      List(
        List(
          ExampleRun(midnight, runId(midnight, 2)),
          ExampleRun(midnight, runId(midnight, 9)),
          ExampleRun(later, runId(later, 1))
        ),
        List(ExampleRun(midnight, runId(midnight, 4)))
      )
    )

  test("an hour with more stored runs than one query reads gives its examples from every page"):
    val lastRow = ReportBuilder.PageRows + 5L
    val replay = stored: replay =>
      insertFinishedHour(replay, midnight, 0, renamed -> (lastRow + 1), statusChanged -> 1) *>
        sql"""INSERT INTO non_match_run
                (replay_id, hour, position_file, position_row, run_id, reason_kind, reason_detail, differences)
              SELECT $replay, ${midnight.text}, 0, row, 'run-' || row, 'approved rules', ${renamed.detail},
                     '{"kept": [], "total": 0}'::jsonb
              FROM generate_series(0, ${lastRow - 1}) AS row""".update.run *>
        insertRun(replay, midnight, lastRow, statusChanged)

    assertIO(
      replay.flatMap(reportOf(_)).map(_.groups.find(_.reason == statusChanged).map(_.examples)),
      Some(List(ExampleRun(midnight, runId(midnight, lastRow))))
    )

  test("a group shows the differences of its first example, and none when that run has no differences"):
    val totalDifference =
      Differences.of(List(Difference(Path.state(List("lines", "3", "total")), DifferenceKind.Changed)))
    val replay = stored: replay =>
      insertFinishedHour(replay, midnight, 0, statusChanged -> 2, fraudScreen -> 1) *>
        insertRun(replay, midnight, row = 0, statusChanged, statusDifference) *>
        insertRun(replay, midnight, row = 1, statusChanged, totalDifference) *>
        insertRun(replay, midnight, row = 2, fraudScreen)

    assertIO(
      replay.flatMap(reportOf(_)).map(_.groups.map(group => group.reason -> group.differences)),
      List(statusChanged -> Some(statusDifference), fraudScreen -> None)
    )

  test("the stored runs of a later hour are not read once every group has its examples"):
    val replay = stored: replay =>
      insertFinishedHour(replay, midnight, 0, statusChanged -> 5) *>
        insertFinishedHour(replay, later, 0, statusChanged -> 5) *>
        insertRun(replay, midnight, row = 0, statusChanged) *>
        insertRun(replay, midnight, row = 1, statusChanged) *>
        // No reader of this row survives it, so a report means it was never read.
        insertRun(replay, later, row = 0, statusChanged.copy(detail = "state:/unread")) *>
        sql"UPDATE non_match_run SET reason_kind = 'unreadable' WHERE replay_id = $replay AND hour = ${later.text}".update.run.void

    assertIO(replay.flatMap(reportOf(_, examplesPerGroup = 2)).map(_.groups.map(_.examples.size)), List(2))

  test("every rule of the description is in the report with its runs summed over the hours, also a rule no run hit"):
    val replay = stored: replay =>
      insertHour(replay, midnight, ruleHits = Some(hits(ignoreTraceId -> 4))) *>
        insertHour(replay, later, ruleHits = Some(hits(ignoreTraceId -> 3))) *>
        insertHour(replay, later.next, HourStatus.Failed, failure = Some("no export"))

    assertIO(
      replay.flatMap(reportOf(_, description = Some(description(ignoreTraceId, expectTotal)))).map(_.rules),
      List(RuleRuns(ignoreTraceId, 7), RuleRuns(expectTotal, 0))
    )

  test("a report of an image that was never described has no rules"):
    val replay = stored(insertHour(_, midnight, ruleHits = Some(hits(ignoreTraceId -> 4))))

    assertIO(replay.flatMap(reportOf(_)).map(_.rules), Nil)

  test(
    "an hour is shown with its status, counts, attempts, failure, first claim and the time its saved attempt replayed"
  ):
    val replay = stored: replay =>
      insertFinishedHour(replay, midnight, matched = 7, statusChanged -> 1) *>
        insertAttempt(replay, midnight, number = 1, AttemptCause.JvmLost, minutesAgo = 9, replayMillis = Some(100)) *>
        insertAttempt(replay, midnight, number = 2, AttemptCause.Saved, minutesAgo = 5, replayMillis = Some(60480)) *>
        sql"UPDATE replay_hour SET attempt = 2 WHERE replay_id = $replay".update.run *>
        insertHour(replay, later, HourStatus.Failed, failure = Some("attempts exhausted"))
    val firstClaim = (replay: UUID) =>
      sql"SELECT min(claimed_at) FROM hour_attempt WHERE replay_id = $replay".query[java.time.Instant].unique

    for
      replay <- replay
      report <- reportOf(replay)
      claimed <- firstClaim(replay).transact(transactor)
    yield
      val List(finished, failed) = report.hours: @unchecked
      assertEquals(
        finished.copy(finishedAt = None),
        ReportHour(
          midnight,
          HourStatus.Finished,
          None,
          2,
          Totals(counts(7, statusChanged -> 1)),
          Some(60480L),
          Some(claimed),
          None
        )
      )
      assert(finished.finishedAt.isDefined)
      assertEquals(
        failed.copy(finishedAt = None),
        ReportHour(
          later,
          HourStatus.Failed,
          Some(HourFailureCause.AttemptsExhausted),
          1,
          Totals(VerdictCounts.none),
          None,
          None,
          None
        )
      )

  test("a replay started without coverage has coverage off, and its coverage is not asked for"):
    val replay = stored(insertFinishedHour(_, midnight, matched = 1))

    assertIO(
      replay.flatMap(reportOf(_, coverage = None)).map(report => (report.coverage, report.warnings)),
      (Coverage.Off, Nil)
    )

  test("the coverage and its warnings are those the coverage of the replay came to"):
    val outcome = CoverageOutcome(Coverage.NotMeasured, List(ReportWarning.HourWithoutCoverage))
    val replay = stored(insertFinishedHour(_, midnight, matched = 1))

    assertIO(
      replay.flatMap(reportOf(_, coverage = Some(IO.pure(outcome)))).map(report => (report.coverage, report.warnings)),
      (Coverage.NotMeasured, List(ReportWarning.HourWithoutCoverage))
    )

  test("coverage that fails is not measured, with a warning, and the report is built all the same"):
    val failing = IO.raiseError(IllegalStateException("execution data of run-2026120800-000017"))
    val replay = stored(insertFinishedHour(_, midnight, matched = 1, statusChanged -> 1))

    for report <- replay.flatMap(reportOf(_, coverage = Some(failing)))
    yield
      assertEquals(report.coverage, Coverage.NotMeasured)
      assertEquals(report.warnings, List(ReportWarning.CoverageAnalysisFailed))
      assertEquals(report.groups.map(_.runs), List(1L))

  test("the sign-off holds the hours, the totals and the coverage against the thresholds"):
    val replay = stored: replay =>
      insertFinishedHour(replay, midnight, matched = 99, Reason.badInput -> 1) *>
        insertHour(replay, later, HourStatus.Stopped)

    assertIO(
      replay.flatMap(reportOf(_, coverage = Some(IO.pure(CoverageOutcome(noGaps, Nil))))).map(_.signOff.checks),
      List(
        SignOffCheck.EveryHourFinished(finished = 1, total = 2),
        SignOffCheck.ErrorShare(share = 0.01, atMost = 0.01),
        SignOffCheck.FullDays(days = 0, atLeast = 3),
        SignOffCheck.CoverageMeasured(measured = true),
        SignOffCheck.CoverageGaps(longestGap = Some(0), atMost = 20)
      )
    )
