package replay.tool.database

import doobie.ConnectionIO
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.domain.Hour
import replay.tool.replays.ReplayStatus

import java.util.UUID

/** The one row every test of the queue, the report and the health of the tool starts from. */
object ReplayRows:

  def hour(text: String): Hour = Hour.parse(text).get

  /** A replay with no hour yet, requested after every replay made before it.
    *
    * @return
    *   its id
    */
  def insertReplay(
      status: ReplayStatus = ReplayStatus.Queued,
      coverage: Boolean = true,
      from: String = "2026120800",
      to: String = "2026120823"
  ): ConnectionIO[UUID] =
    sql"""INSERT INTO replay
            (id, handler, image_commit, image_digest, from_hour, to_hour, lanes, coverage, status, requested_at)
          VALUES
            (gen_random_uuid(), 'allocate-order', 'commit', 'sha256:digest', $from, $to, 4, $coverage, $status,
             clock_timestamp())
          RETURNING id""".query[UUID].unique
