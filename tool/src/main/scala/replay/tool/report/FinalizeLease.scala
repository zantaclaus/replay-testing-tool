package replay.tool.report

import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import io.circe.syntax.*
import replay.tool.database.JsonStyle
import replay.tool.queue.HourStatus
import replay.tool.replays.{ReplayFailure, ReplayStatus}

import java.util.UUID
import scala.concurrent.duration.FiniteDuration

/** The lease on building the report of a replay, kept on the database's clock. A replay can be finalized when it has
  * not ended and none of its hours is queued or running. Every write after the claim names the holder and the attempt,
  * so a finalizer that lost its lease changes nothing.
  */
private[report] object FinalizeLease:

  private def free(lease: FiniteDuration): Fragment =
    fr"(finalize_holder IS NULL OR finalize_heartbeat_at < now() - ${lease.toMillis} * interval '1 millisecond')"

  private def heldBy(claim: FinalizeClaim, instance: UUID): Fragment =
    fr"""id = ${claim.replay} AND finalize_holder = $instance AND finalize_attempts = ${claim.attempt}
         AND finished_at IS NULL"""

  /** Takes the oldest replay that can be finalized and that no live instance holds, if there is one. */
  def claim(instance: UUID, lease: FiniteDuration, maxAttempts: Int): ConnectionIO[Option[FinalizeClaim]] =
    val claimed =
      (fr"""UPDATE replay
            SET finalize_holder = $instance, finalize_heartbeat_at = now(), finalize_attempts = finalize_attempts + 1
            WHERE id = (
              SELECT id FROM replay candidate
              WHERE finished_at IS NULL
                AND status IN (${ReplayStatus.Running}, ${ReplayStatus.Finalizing}, ${ReplayStatus.Stopped})
                AND finalize_attempts < $maxAttempts
                AND""" ++ free(lease) ++
        fr"""AND NOT EXISTS (
                  SELECT FROM replay_hour
                  WHERE replay_hour.replay_id = candidate.id
                    AND replay_hour.status IN (${HourStatus.Queued}, ${HourStatus.Running}))
              ORDER BY requested_at, id
              LIMIT 1
              FOR UPDATE SKIP LOCKED)
            RETURNING id, finalize_attempts, handler, image_digest, coverage, status = ${ReplayStatus.Stopped}""")
        .query[FinalizeClaim]
        .option
    claimed.flatTap(_.traverse_(claim => move(claim.replay, ReplayStatus.Running, ReplayStatus.Finalizing)))

  private def move(replay: UUID, from: ReplayStatus, to: ReplayStatus): ConnectionIO[Int] =
    sql"UPDATE replay SET status = $to WHERE id = $replay AND status = $from".update.run

  /** @return whether the claim still holds the lease */
  def renew(claim: FinalizeClaim, instance: UUID): ConnectionIO[Boolean] =
    (fr"UPDATE replay SET finalize_heartbeat_at = now() WHERE" ++ heldBy(claim, instance)).update.run.map(_ == 1)

  /** Gives the replay back with its attempt unspent, for an instance that is shutting down. */
  def release(claim: FinalizeClaim, instance: UUID): ConnectionIO[Int] =
    (fr"""UPDATE replay
          SET finalize_holder = NULL, finalize_heartbeat_at = NULL, finalize_attempts = finalize_attempts - 1
          WHERE""" ++ heldBy(claim, instance)).update.run

  /** Ends the replay with its report.
    *
    * @return
    *   whether it was written; not when the lease was lost
    */
  def store(claim: FinalizeClaim, instance: UUID, report: Report, end: ReplayEnd): ConnectionIO[Boolean] =
    val document = JsonStyle.printer.print(report.asJson)
    (fr"""UPDATE replay
          SET report = $document::jsonb, sign_off_ready = ${report.signOff.ready},
              status = ${end.to}, failure = ${end.failure}, finished_at = now()
          WHERE status = ${end.from} AND""" ++ heldBy(claim, instance)).update.run.map(_ == 1)

  /** Ends, without a report, every replay whose attempts at one are used up and whose last holder is gone. The counts
    * of its hours stay as they are. A stopped replay stays `stopped`.
    *
    * @return
    *   how many replays were ended
    */
  def giveUp(lease: FiniteDuration, maxAttempts: Int): ConnectionIO[Int] =
    def end(from: ReplayStatus, to: ReplayStatus): ConnectionIO[Int] =
      (fr"""UPDATE replay
            SET status = $to, failure = ${ReplayFailure.FinalizeFailed}, finished_at = now()
            WHERE finished_at IS NULL AND status = $from AND finalize_attempts >= $maxAttempts
              AND""" ++ free(lease)).update.run
    (end(ReplayStatus.Finalizing, ReplayStatus.Failed), end(ReplayStatus.Stopped, ReplayStatus.Stopped)).mapN(_ + _)
