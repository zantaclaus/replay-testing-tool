package replay.tool.report

import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import fs2.Stream
import io.circe.Decoder
import io.circe.parser.decode
import replay.domain.{Differences, Hour, Position, Reason, ReasonKind, RuleHits, VerdictCounts}
import replay.tool.queue.{HourFailureCause, HourStatus}
import replay.tool.replays.Totals

import java.time.Instant
import java.util.UUID

/** What a report is read from. No query here reads the stored non-Match runs of more than one hour, and none reads more
  * of them than it was asked for.
  */
private[report] object ReportRows:

  private def fixedWord[A](values: Iterable[A])(word: A => String): Get[A] =
    val byWord = values.map(value => word(value) -> value).toMap
    Get[String].temap(byWord.get(_).toRight("not one of the fixed words"))

  private def json[A: Decoder]: Get[A] = Get[String].temap(decode[A](_).leftMap(_ => "not the JSON this column holds"))

  private given Get[Hour] = Get[String].temap(Hour.parse(_).toRight("not an hour"))
  private given Get[HourStatus] = fixedWord(HourStatus.values)(_.word)
  private given Get[HourFailureCause] = fixedWord(HourFailureCause.all)(_.word)
  private given Get[ReasonKind] = fixedWord(ReasonKind.values)(_.word)
  private given Get[RuleHits] = json
  private given Get[Differences] = json

  private type HourColumns =
    (Hour, HourStatus, Option[HourFailureCause], Int, VerdictCounts, Option[Long], Option[Instant], Option[Instant])

  /** Every hour of the replay, in hour order. */
  def hours(replay: UUID): ConnectionIO[List[HourRow]] =
    sql"""SELECT h.hour, h.status, h.failure, h.attempt,
                 h.matched, h.expected_mismatch, h.mismatch, h.could_not_replay, h.replay_errors,
                 (SELECT a.replay_millis FROM hour_attempt a
                  WHERE a.replay_id = h.replay_id AND a.hour = h.hour AND a.cause = 'saved'),
                 (SELECT min(a.claimed_at) FROM hour_attempt a WHERE a.replay_id = h.replay_id AND a.hour = h.hour),
                 h.finished_at,
                 h.rule_hits::text
          FROM replay_hour h
          WHERE h.replay_id = $replay
          ORDER BY h.hour"""
      .query[(HourColumns, Option[RuleHits])]
      .map { case ((hour, status, failure, attempts, counts, replayMillis, startedAt, finishedAt), ruleHits) =>
        HourRow(
          ReportHour(hour, status, failure, attempts, Totals(counts), replayMillis, startedAt, finishedAt),
          ruleHits
        )
      }
      .to[List]

  /** The groups of the replay summed over its hours, in the order of [[GroupRuns.largestFirst]]: the "C" collation is
    * the order of the characters, whatever the database's own collation is.
    */
  def groups(replay: UUID): Stream[ConnectionIO, GroupRuns] =
    sql"""SELECT reason_kind, reason_detail, sum(runs)::bigint AS runs, min(hour), max(hour)
          FROM hour_group
          WHERE replay_id = $replay
          GROUP BY reason_kind, reason_detail
          ORDER BY runs DESC, reason_kind COLLATE "C", reason_detail COLLATE "C""""
      .query[(ReasonKind, String, Long, Hour, Hour)]
      .map((kind, detail, runs, firstHour, lastHour) => GroupRuns(Reason(kind, detail), runs, firstHour, lastHour))
      .stream

  /** The next stored non-Match runs of one hour in position order. The primary key gives the order and the place to go
    * on from, so every page costs the same.
    *
    * @param after
    *   the position of the last run already read; none to start the hour
    */
  def storedRuns(replay: UUID, hour: Hour, after: Option[Position], limit: Int): ConnectionIO[List[StoredRun]] =
    val later = after.foldMap(position => fr"AND (position_file, position_row) > (${position.file}, ${position.row})")
    (fr"""SELECT position_file, position_row, run_id, reason_kind, reason_detail
          FROM non_match_run
          WHERE replay_id = $replay AND hour = ${hour.text}""" ++ later ++
      fr"ORDER BY position_file, position_row LIMIT $limit")
      .query[(Int, Long, String, ReasonKind, String)]
      .map((file, row, runId, kind, detail) => StoredRun(Position(file, row), runId, Reason(kind, detail)))
      .to[List]

  /** The differences of the stored runs at these places, each found by its key. */
  def differences(replay: UUID, places: List[RunPlace]): ConnectionIO[Map[RunPlace, Differences]] =
    val hours = places.map(_.hour.text)
    val files = places.map(_.position.file)
    val rows = places.map(_.position.row)
    sql"""SELECT run.hour, run.position_file, run.position_row, run.differences::text
          FROM non_match_run run
          JOIN unnest($hours::text[], $files::integer[], $rows::bigint[]) AS place (hour, position_file, position_row)
            ON run.hour = place.hour
           AND run.position_file = place.position_file
           AND run.position_row = place.position_row
          WHERE run.replay_id = $replay"""
      .query[(Hour, Int, Long, Differences)]
      .map((hour, file, row, differences) => RunPlace(hour, Position(file, row)) -> differences)
      .to[List]
      .map(_.toMap)
