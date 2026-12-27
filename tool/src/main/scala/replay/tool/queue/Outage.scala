package replay.tool.queue

import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.tool.database.Interval

import java.util.UUID
import scala.concurrent.duration.FiniteDuration

/** How long a replay has got nowhere because of what is not its hours' fault. */
private[queue] object Outage:

  /** Whether attempts at the replay's hours have ended `not replayed` for longer than `limit`, with none in between
    * that ended otherwise and none that is replaying now. An attempt given back at a shutdown says nothing either way.
    */
  def outlasted(replay: UUID, limit: FiniteDuration): Query0[Boolean] =
    sql"""SELECT coalesce(min(ended_at) < now() - ${Interval.of(limit)}, false)
            AND NOT EXISTS (
              SELECT FROM replay_hour
              WHERE replay_id = $replay AND status = ${HourStatus.Running.inStatement} AND runs_total IS NOT NULL)
          FROM hour_attempt
          WHERE replay_id = $replay AND cause = ${AttemptCause.NotReplayed}
            AND ended_at > coalesce(
              (SELECT max(ended_at) FROM hour_attempt
               WHERE replay_id = $replay AND cause NOT IN (${AttemptCause.NotReplayed}, ${AttemptCause.Released})),
              '-infinity')""".query[Boolean]
