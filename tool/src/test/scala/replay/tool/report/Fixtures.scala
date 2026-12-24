package replay.tool.report

import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import io.circe.parser.decode
import io.circe.syntax.*
import replay.domain.*
import replay.tool.TestSettings
import replay.tool.database.ReplayRows
import replay.tool.queue.{AttemptCause, HourStatus}
import replay.tool.replays.ReplayStatus
import replay.tool.settings.{QueueSettings, SignOffSettings}

import java.util.UUID

/** Replays as the queue leaves them for finalize: hours that have ended, with their groups and stored runs. */
private[report] object Fixtures:

  export ReplayRows.hour

  val midnight: Hour = hour("2026120800")

  def hoursFrom(first: Hour, count: Int): List[Hour] = List.iterate(first, count)(_.next)

  val statusChanged: Reason = Reason(ReasonKind.Difference, "state:/lines/*/status")
  val totalChanged: Reason = Reason(ReasonKind.Difference, "state:/lines/*/total")
  val renamed: Reason = Reason(ReasonKind.ApprovedRules, "state:/lines/*/warehouse")
  val fraudScreen: Reason = Reason(ReasonKind.UnrecordedCall, "fraud.screen")

  val statusDifference: Differences =
    Differences.of(List(Difference(Path.state(List("lines", "0", "status")), DifferenceKind.Changed)))

  val ignoreTraceId: Rule =
    Rule(RuleKind.Ignore, RulePattern.parse("call:*.*:request/traceId").get, approved = true, "A new id per request.")
  val expectTotal: Rule =
    Rule(RuleKind.Expected, RulePattern.parse("state:/lines/*/total").get, approved = false, "Rounding, not agreed.")

  def description(rules: Rule*): Description =
    Description(
      "allocate-order",
      Set("allocate-order"),
      Set("ALLOCATED"),
      CoverageScope(List("com.example.*"), Nil),
      rules.toList
    )

  def hits(runsPerRule: (Rule, Int)*): RuleHits =
    runsPerRule.flatMap((rule, runs) => List.fill(runs)(RuleHits.oneRun(List(rule)))).foldLeft(RuleHits.none)(_ + _)

  val queue: QueueSettings = TestSettings.queue

  val thresholds: SignOffSettings = SignOffSettings(maxErrorShare = 0.01, minFullDays = 3, maxGapLines = 20)

  val noGaps: Coverage = Coverage.Measured(LineCounts(covered = 10, partlyCovered = 0, missed = 0), 1, Nil, Nil)

  def claimOf(replay: UUID, coverage: Boolean = false): FinalizeClaim =
    FinalizeClaim(replay, attempt = 1, "allocate-order", ReplayRows.imageDigest, coverage, stopped = false)

  /** The counts of an hour that replayed these groups and `matched` runs besides. */
  def counts(matched: Long, groups: (Reason, Long)*): VerdictCounts =
    groups.foldLeft(VerdictCounts.none.copy(matched = matched)):
      case (sum, (reason, runs)) =>
        val one = VerdictCounts.oneRun(reason)
        sum + VerdictCounts(
          0,
          one.expectedMismatch * runs,
          one.mismatch * runs,
          one.couldNotReplay * runs,
          one.replayErrors * runs
        )

  def insertReplay(status: ReplayStatus = ReplayStatus.Running, coverage: Boolean = false): ConnectionIO[UUID] =
    ReplayRows.insertReplay(status, coverage, from = midnight.text, to = midnight.text)

  def insertHour(
      replay: UUID,
      hour: Hour,
      status: HourStatus = HourStatus.Finished,
      counts: VerdictCounts = VerdictCounts.none,
      failure: Option[String] = None,
      ruleHits: Option[RuleHits] = None
  ): ConnectionIO[Unit] =
    sql"""INSERT INTO replay_hour
            (replay_id, hour, status, failure, attempt, finished_at,
             matched, expected_mismatch, mismatch, could_not_replay, replay_errors, rule_hits)
          VALUES ($replay, ${hour.text}, ${status.word}, $failure, 1, now(),
                  ${counts.matched}, ${counts.expectedMismatch}, ${counts.mismatch}, ${counts.couldNotReplay},
                  ${counts.replayErrors}, ${ruleHits.map(_.asJson.noSpaces)}::jsonb)""".update.run.void

  /** A finished hour that counted these groups, in this order, and `matched` runs besides. */
  def insertFinishedHour(replay: UUID, hour: Hour, matched: Long, groups: (Reason, Long)*): ConnectionIO[Unit] =
    insertHour(replay, hour, counts = counts(matched, groups*)) *>
      groups.toList.zipWithIndex.traverse_ { case ((reason, runs), seq) =>
        insertGroup(replay, hour, seq, reason, runs)
      }

  def insertGroup(replay: UUID, hour: Hour, seq: Int, reason: Reason, runs: Long): ConnectionIO[Unit] =
    sql"""INSERT INTO hour_group (replay_id, hour, seq, reason_kind, reason_detail, runs, first_file, first_row)
          VALUES ($replay, ${hour.text}, $seq, ${reason.kind.word}, ${reason.detail}, $runs, 0, 0)""".update.run.void

  def runId(hour: Hour, row: Long): String = f"run-${hour.text}-$row%06d"

  /** A stored non-Match run at `row` of the hour's first file. */
  def insertRun(
      replay: UUID,
      hour: Hour,
      row: Long,
      reason: Reason,
      differences: Differences = Differences.none
  ): ConnectionIO[Unit] = insertRunAsStored(replay, hour, row, reason, differences.asJson.noSpaces)

  /** A stored non-Match run whose differences are the JSON another version of the tool wrote. */
  def insertRunAsStored(replay: UUID, hour: Hour, row: Long, reason: Reason, differences: String): ConnectionIO[Unit] =
    sql"""INSERT INTO non_match_run
            (replay_id, hour, position_file, position_row, run_id, reason_kind, reason_detail, differences)
          VALUES ($replay, ${hour.text}, 0, $row, ${runId(hour, row)}, ${reason.kind.word}, ${reason.detail},
                  $differences::jsonb)""".update.run.void

  /** Stored non-Match runs at the first `rows` rows of the hour's first file, all of one reason and with no difference.
    */
  def insertRuns(replay: UUID, hour: Hour, rows: Long, reason: Reason): ConnectionIO[Unit] =
    sql"""INSERT INTO non_match_run
            (replay_id, hour, position_file, position_row, run_id, reason_kind, reason_detail, differences)
          SELECT $replay, ${hour.text}, 0, row, 'run-' || ${hour.text} || '-' || lpad(row::text, 6, '0'),
                 ${reason.kind.word}, ${reason.detail}, ${Differences.none.asJson.noSpaces}::jsonb
          FROM generate_series(0, ${rows - 1}) AS row""".update.run.void

  def insertAttempt(
      replay: UUID,
      hour: Hour,
      number: Int,
      cause: AttemptCause,
      minutesAgo: Int,
      replayMillis: Option[Long]
  ): ConnectionIO[Unit] =
    sql"""INSERT INTO hour_attempt (replay_id, hour, number, instance, claimed_at, cause, replay_millis)
          VALUES ($replay, ${hour.text}, $number, ${UUID.randomUUID}, now() - $minutesAgo * interval '1 minute',
                  ${cause.word}, $replayMillis)""".update.run.void

  /** The replay as finalize left it. */
  final case class Ended(
      status: String,
      failure: Option[String],
      finished: Boolean,
      signOffReady: Option[Boolean],
      attempts: Int,
      holder: Option[UUID],
      report: Option[Report]
  )

  def ended(replay: UUID): ConnectionIO[Ended] =
    sql"""SELECT status, failure, finished_at IS NOT NULL, sign_off_ready, finalize_attempts, finalize_holder,
                 report::text
          FROM replay WHERE id = $replay"""
      .query[(String, Option[String], Boolean, Option[Boolean], Int, Option[UUID], Option[String])]
      .unique
      .map: (status, failure, finished, signOffReady, attempts, holder, report) =>
        Ended(status, failure, finished, signOffReady, attempts, holder, report.map(decode[Report](_).toTry.get))
