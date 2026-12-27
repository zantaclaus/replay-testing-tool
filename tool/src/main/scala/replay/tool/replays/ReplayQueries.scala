package replay.tool.replays

import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.domain.Hour
import replay.tool.database.StoredWords.given
import replay.tool.queue.HourStatus
import replay.tool.vocabulary.ReplayStatus

import java.util.UUID

/** What is read of replays. No statement but `report` selects the report, which can be many megabytes. */
private[replays] object ReplayQueries:

  /** How many replays the list shows. */
  val ListLimit = 100

  /** The replays of the list, and one more when there are more. */
  def list(filter: ReplayFilter): Query0[ReplaySummary] =
    val matching = Fragments.whereAndOpt(
      filter.status.map(status => fr"status = $status"),
      filter.handler.map(handler => fr"handler = $handler"),
      filter.q.map: q =>
        fr"""(starts_with(id::text, lower($q)) OR starts_with(lower(image_commit), lower($q))
              OR strpos(lower(handler), lower($q)) > 0)"""
    )
    summaries(matching ++ fr"ORDER BY requested_at DESC, id LIMIT ${ListLimit + 1}")

  def summary(id: UUID): Query0[ReplaySummary] = summaries(fr"WHERE id = $id")

  /** The queue position counts the older replays that still have an hour to claim, because hours are claimed oldest
    * replay first. A replay whose last hours are running is in nobody's way. Counts and totals are sums over the chosen
    * replays' hours only.
    *
    * @param chosen
    *   the `WHERE`, `ORDER BY` and `LIMIT` that pick rows of `replay`
    */
  private def summaries(chosen: Fragment): Query0[ReplaySummary] =
    (fr"""SELECT r.id, r.handler, r.image_commit, r.image_digest, r.from_hour, r.to_hour, r.lanes, r.coverage,
                 r.status, r.failure, r.requested_at, r.started_at, r.finished_at,
                 CASE WHEN r.status = ${ReplayStatus.Queued} THEN 1 + (
                   SELECT count(*)::int FROM replay older
                   WHERE older.finished_at IS NULL
                     AND (older.requested_at, older.id) < (r.requested_at, r.id)
                     AND EXISTS (SELECT 1 FROM replay_hour
                                 WHERE replay_id = older.id AND status = ${HourStatus.Queued}))
                 END,
                 h.total, h.queued, h.running, h.finished, h.failed, h.stopped,
                 h.matched, h.expected_mismatch, h.mismatch, h.could_not_replay, h.replay_errors
          FROM (SELECT id, handler, image_commit, image_digest, from_hour, to_hour, lanes, coverage, status, failure,
                       requested_at, started_at, finished_at
                FROM replay""" ++ chosen ++ fr""") r
          CROSS JOIN LATERAL (
            SELECT count(*)::int AS total,
                   (count(*) FILTER (WHERE status = ${HourStatus.Queued}))::int AS queued,
                   (count(*) FILTER (WHERE status = ${HourStatus.Running}))::int AS running,
                   (count(*) FILTER (WHERE status = ${HourStatus.Finished}))::int AS finished,
                   (count(*) FILTER (WHERE status = ${HourStatus.Failed}))::int AS failed,
                   (count(*) FILTER (WHERE status = ${HourStatus.Stopped}))::int AS stopped,
                   coalesce(sum(matched), 0)::bigint AS matched,
                   coalesce(sum(expected_mismatch), 0)::bigint AS expected_mismatch,
                   coalesce(sum(mismatch), 0)::bigint AS mismatch,
                   coalesce(sum(could_not_replay), 0)::bigint AS could_not_replay,
                   coalesce(sum(replay_errors), 0)::bigint AS replay_errors
            FROM replay_hour WHERE replay_id = r.id) h
          ORDER BY r.requested_at DESC, r.id""").query[ReplaySummary]

  def subject(id: UUID): Query0[ReplaySubject] =
    sql"SELECT handler, image_commit, image_digest, lanes, coverage FROM replay WHERE id = $id".query[ReplaySubject]

  def hours(id: UUID): Query0[HourProgress] =
    sql"""SELECT hour, status, failure, attempt, runs_done, runs_total,
                 matched, expected_mismatch, mismatch, could_not_replay, replay_errors, claimed_at, finished_at
          FROM replay_hour WHERE replay_id = $id ORDER BY hour""".query[HourProgress]

  /** The stored report as JSON text; none until the replay has one. */
  def report(id: UUID): Query0[Option[String]] =
    sql"SELECT report::text FROM replay WHERE id = $id".query[Option[String]]

  def exists(id: UUID): Query0[Boolean] =
    sql"SELECT EXISTS (SELECT 1 FROM replay WHERE id = $id)".query[Boolean]

  def attempts(id: UUID): Query0[(Hour, AttemptTimings)] =
    sql"""SELECT hour, number, instance, claimed_at, ended_at, cause, failure,
                 claim_millis, image_millis, jvm_start_millis, wait_millis, replay_millis, save_millis
          FROM hour_attempt WHERE replay_id = $id ORDER BY hour, number""".query[(Hour, AttemptTimings)]
