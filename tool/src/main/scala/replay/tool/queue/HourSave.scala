package replay.tool.queue

import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import io.circe.syntax.*
import replay.domain.{Hour, ReasonKind}
import replay.protocol.AttemptId
import replay.tool.database.StoredWords.given

import java.util.UUID

/** Saving a replayed hour: one transaction that writes everything or, when the attempt no longer holds the hour,
  * nothing.
  */
private[queue] object HourSave:

  def apply(attempt: AttemptId, holder: UUID, result: HourResult, steps: AttemptSteps): ConnectionIO[Boolean] =
    lock(attempt, holder).option.flatMap:
      case None => false.pure[ConnectionIO]
      case Some(_) =>
        (groups(attempt, result) *> nonMatchRuns(attempt, result) *> finish(attempt, result).run *>
          AttemptEnd.close(attempt, AttemptCause.Saved, None, steps).update.run).as(true)

  /** Held until the transaction ends, so the reaper and a Stop wait and then see the hour finished. */
  private def lock(attempt: AttemptId, holder: UUID): Query0[Int] =
    sql"""SELECT 1
          FROM replay_hour
          WHERE replay_id = ${attempt.replay} AND hour = ${attempt.hour}
            AND holder = $holder AND attempt = ${attempt.number} AND status = ${HourStatus.Running}
          FOR UPDATE""".query[Int]

  private def groups(attempt: AttemptId, result: HourResult): ConnectionIO[Int] =
    val rows = result.groups.zipWithIndex.map: (group, seq) =>
      (
        attempt.replay,
        attempt.hour,
        seq,
        group.reason.kind,
        group.reason.detail,
        group.runs,
        group.first.file,
        group.first.row
      )
    Update[(UUID, Hour, Int, ReasonKind, String, Long, Int, Long)](
      """INSERT INTO hour_group (replay_id, hour, seq, reason_kind, reason_detail, runs, first_file, first_row)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?)"""
    ).updateMany(rows)

  private def nonMatchRuns(attempt: AttemptId, result: HourResult): ConnectionIO[Int] =
    val rows = result.nonMatchRuns.map: run =>
      (
        attempt.replay,
        attempt.hour,
        run.position.file,
        run.position.row,
        run.runId,
        run.reason.kind,
        run.reason.detail,
        run.differences.asJson.noSpaces
      )
    Update[(UUID, Hour, Int, Long, String, ReasonKind, String, String)](
      """INSERT INTO non_match_run
           (replay_id, hour, position_file, position_row, run_id, reason_kind, reason_detail, differences)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?::jsonb)"""
    ).updateMany(rows)

  private def finish(attempt: AttemptId, result: HourResult): Update0 =
    val counts = result.counts
    val (coverage, coverageFailure) = result.coverage match
      case HourCoverage.Recorded(data) => (Some(data), None)
      case HourCoverage.Off => (None, None)
      case HourCoverage.NotRecorded(warning) => (None, Some(warning))
    sql"""UPDATE replay_hour
          SET status = ${HourStatus.Finished},
              finished_at = now(),
              holder = NULL,
              heartbeat_at = NULL,
              runs_done = ${counts.runs},
              runs_total = ${counts.runs},
              matched = ${counts.matched},
              expected_mismatch = ${counts.expectedMismatch},
              mismatch = ${counts.mismatch},
              could_not_replay = ${counts.couldNotReplay},
              replay_errors = ${counts.replayErrors},
              rule_hits = ${result.ruleHits.asJson.noSpaces}::jsonb,
              coverage = $coverage,
              coverage_failure = $coverageFailure
          WHERE replay_id = ${attempt.replay} AND hour = ${attempt.hour} AND status = ${HourStatus.Running}""".update
