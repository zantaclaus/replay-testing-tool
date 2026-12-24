package replay.tool.queue

import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.tool.database.StoredWords.given

import java.util.UUID

private[queue] object Claim:

  /** The replay an instance may claim from. A queued hour needs no look at its replay's status: Stop ends a replay's
    * hours in the transaction that stops the replay.
    */
  val oldestReplayWithQueuedHours: Query0[UUID] =
    sql"""SELECT r.id
          FROM replay r
          WHERE r.finished_at IS NULL
            AND EXISTS (SELECT 1 FROM replay_hour h WHERE h.replay_id = r.id AND h.status = 'queued')
          ORDER BY r.requested_at, r.id
          LIMIT 1""".query[UUID]

  /** Claims the replay's first queued hour that no other claim is taking right now, as a new attempt.
    *
    * @param mayBeSolo
    *   false for an instance that holds other hours: a solo hour would not be alone in its replay JVM
    */
  def nextHour(replay: UUID, instance: UUID, mayBeSolo: Boolean): Query0[ClaimedHour] =
    val alone = if mayBeSolo then Fragment.empty else fr"AND NOT solo"
    (fr"""WITH picked AS (
            SELECT replay_id, hour
            FROM replay_hour
            WHERE replay_id = $replay AND status = 'queued'""" ++ alone ++ fr"""
            ORDER BY hour
            LIMIT 1
            FOR UPDATE SKIP LOCKED
          ), claimed AS (
            UPDATE replay_hour
            SET status = 'running', holder = $instance, heartbeat_at = now(), claimed_at = now(),
                attempt = attempt + 1, runs_done = 0, runs_total = NULL
            WHERE (replay_id, hour) IN (SELECT replay_id, hour FROM picked) AND status = 'queued'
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
    sql"UPDATE replay SET status = 'running', started_at = now() WHERE id = $replay AND status = 'queued'".update

  def from(replay: UUID, instance: UUID, mayBeSolo: Boolean): ConnectionIO[Option[ClaimedHour]] =
    nextHour(replay, instance, mayBeSolo).option.flatTap(_.traverse_(_ => startReplay(replay).run))
