package replay.tool.queue

import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.tool.database.Lease
import replay.tool.database.StoredWords.given
import replay.tool.vocabulary.ReplayStatus

import java.util.UUID
import scala.concurrent.duration.FiniteDuration

private[queue] object Claim:

  /** A queued hour whose pause after a failed try, if it has one, is over. */
  private val claimable: Fragment =
    fr"status = ${HourStatus.Queued.inStatement} AND (not_before IS NULL OR not_before <= now())"

  /** The replay an instance may claim from. A queued hour needs no look at its replay's status: Stop ends a replay's
    * hours in the transaction that stops the replay.
    */
  val oldestReplayWithClaimableHours: Query0[UUID] =
    (fr"""SELECT r.id
          FROM replay r
          WHERE r.finished_at IS NULL
            AND EXISTS (SELECT 1 FROM replay_hour WHERE replay_id = r.id AND""" ++ claimable ++ fr""")
          ORDER BY r.requested_at, r.id
          LIMIT 1""").query[UUID]

  /** Claims the replay's first claimable hour that no other claim is taking right now, as a new attempt.
    *
    * @param mayBeSolo
    *   false for an instance that holds other hours: a solo hour would not be alone in its replay JVM
    */
  def nextHour(replay: UUID, instance: UUID, lease: FiniteDuration, mayBeSolo: Boolean): Query0[ClaimedHour] =
    val alone = if mayBeSolo then Fragment.empty else fr"AND NOT solo"
    (fr"""WITH picked AS (
            SELECT replay_id, hour
            FROM replay_hour
            WHERE replay_id = $replay AND""" ++ claimable ++ alone ++ fr"""
            ORDER BY hour
            LIMIT 1
            FOR UPDATE SKIP LOCKED
          ), claimed AS (
            UPDATE replay_hour
            SET status = ${HourStatus.Running}, holder = $instance, lease_until = ${Lease.until(
        lease
      )}, claimed_at = now(),
                attempt = attempt + 1, runs_done = 0, runs_total = NULL
            WHERE (replay_id, hour) IN (SELECT replay_id, hour FROM picked) AND status = ${HourStatus.Queued}
            RETURNING replay_id, hour, attempt, solo
          ), recorded AS (
            INSERT INTO hour_attempt (replay_id, hour, number, instance, claim_millis)
            SELECT c.replay_id, c.hour, c.attempt, $instance,
                   (extract(epoch FROM now() - coalesce(earlier.ended_at, r.requested_at)) * 1000)::bigint
            FROM claimed c
            JOIN replay r ON r.id = c.replay_id
            LEFT JOIN hour_attempt earlier
              ON earlier.replay_id = c.replay_id AND earlier.hour = c.hour AND earlier.number = c.attempt - 1
          )
          SELECT replay_id, hour, attempt, solo FROM claimed""").query[ClaimedHour]

  def startReplay(replay: UUID): Update0 =
    sql"""UPDATE replay SET status = ${ReplayStatus.Running}, started_at = now()
          WHERE id = $replay AND status = ${ReplayStatus.Queued}""".update

  /** Whoever changes the hours of a replay as a whole locks the replay's row first: a claim, a Stop, and a failure of
    * the whole replay. Taking their locks in one order they cannot deadlock, and an hour is never claimed halfway
    * through a Stop.
    */
  def lockReplay(replay: UUID): ConnectionIO[Unit] =
    sql"SELECT 1 FROM replay WHERE id = $replay FOR UPDATE".query[Int].option.void

  def from(
      replay: UUID,
      instance: UUID,
      lease: FiniteDuration,
      mayBeSolo: Boolean
  ): ConnectionIO[Option[ClaimedHour]] =
    lockReplay(replay) *> nextHour(replay, instance, lease, mayBeSolo).option.flatTap(
      _.traverse_(_ => startReplay(replay).run)
    )
