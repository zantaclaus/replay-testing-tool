package replay.tool.database

import doobie.ConnectionIO
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.domain.Fixtures.commit
import replay.domain.{Commit, Digest}
import replay.tool.vocabulary.ReplayStatus

import java.nio.charset.StandardCharsets.UTF_8
import java.util.UUID

/** The one row every test of the queue, the report and the health of the tool starts from. */
object ReplayRows:

  /** The image of every replay made here. No test of these rows reads it. */
  val imageCommit: Commit = commit("7d3c0e5a")
  val imageDigest: Digest = Digest.of("an image".getBytes(UTF_8))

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
            (gen_random_uuid(), 'allocate-order', $imageCommit, $imageDigest, $from, $to, 4, $coverage, $status,
             clock_timestamp())
          RETURNING id""".query[UUID].unique
