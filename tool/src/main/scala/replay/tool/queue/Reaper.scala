package replay.tool.queue

import cats.effect.IO
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import replay.tool.settings.QueueSettings

/** Takes back what holders that stopped renewing still hold. Every instance runs it at each poll, so no hour depends on
  * its holder staying alive.
  */
final class Reaper(transactor: Transactor[IO], settings: QueueSettings):

  def reap: IO[Reaped] =
    (Reaper.expireLeases(settings).unique <* Reaper.forgetInstances(settings).run).transact(transactor)

object Reaper:

  private def leaseAgo(settings: QueueSettings): Fragment =
    fr"now() - make_interval(secs => ${settings.lease.toMillis / 1000.0})"

  /** An hour whose lease expired returns to the queue or fails, and its attempt ends as `lease lost`. It may be claimed
    * at once: the lease it waited out was its pause. An hour locked right now is being saved by its holder and is left
    * to it.
    */
  private[queue] def expireLeases(settings: QueueSettings): Query0[Reaped] =
    (fr"""WITH expired AS (
            UPDATE replay_hour SET""" ++ AttemptEnd.backToQueue(AttemptCause.LeaseLost, ClaimAgain.AtOnce, settings) ++
      fr"""WHERE (replay_id, hour) IN (
              SELECT replay_id, hour
              FROM replay_hour
              WHERE status = ${HourStatus.Running.inStatement} AND heartbeat_at <""" ++ leaseAgo(settings) ++
      fr"""FOR UPDATE SKIP LOCKED)
              AND status = ${HourStatus.Running}
            RETURNING replay_id, hour, attempt, status
          ), ended AS (
            UPDATE hour_attempt a
            SET ended_at = now(), cause = ${AttemptCause.LeaseLost}
            FROM expired e
            WHERE a.replay_id = e.replay_id AND a.hour = e.hour AND a.number = e.attempt AND a.ended_at IS NULL
          )
          SELECT count(*) FILTER (WHERE status = ${HourStatus.Queued})::int,
                 count(*) FILTER (WHERE status = ${HourStatus.Failed})::int
          FROM expired""").query[Reaped]

  /** An instance that died without removing itself. One that was only slow registers again at its next heartbeat. */
  private[queue] def forgetInstances(settings: QueueSettings): Update0 =
    (fr"DELETE FROM instance WHERE heartbeat_at <" ++ leaseAgo(settings)).update
