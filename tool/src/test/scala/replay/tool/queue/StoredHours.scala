package replay.tool.queue

import cats.effect.IO
import doobie.implicits.*
import doobie.postgres.implicits.*
import io.circe.parser.decode
import replay.domain.*
import replay.protocol.AttemptId
import replay.tool.database.StoredWords.given

/** What the database holds of a saved hour, read by the tests' own statements. */
trait StoredHours:
  suite: QueueSuite =>

  /** Each stored group of the hour, in the order the engine sent them: its reason and its number of runs. */
  def storedGroups(attempt: AttemptId): IO[List[(Reason, Long)]] =
    sql"""SELECT reason_kind, reason_detail, runs
          FROM hour_group WHERE replay_id = ${attempt.replay} AND hour = ${attempt.hour} ORDER BY seq"""
      .query[(String, String, Long)]
      .to[List]
      .transact(transactor)
      .map(_.map((kind, detail, runs) => reasonOf(kind, detail) -> runs))

  def storedNonMatchRuns(attempt: AttemptId): IO[List[NonMatchRun]] =
    sql"""SELECT position_file, position_row, run_id, reason_kind, reason_detail, differences::text
          FROM non_match_run WHERE replay_id = ${attempt.replay} AND hour = ${attempt.hour}
          ORDER BY position_file, position_row"""
      .query[(Int, Long, String, String, String, String)]
      .to[List]
      .transact(transactor)
      .map(_.map: (file, row, runId, kind, detail, differences) =>
        NonMatchRun(Position(file, row), runId, reasonOf(kind, detail), decode[Differences](differences).toTry.get))

  private def reasonOf(kind: String, detail: String): Reason =
    Reason(ReasonKind.values.find(_.word == kind).get, detail)

  def storedCounts(attempt: AttemptId): IO[VerdictCounts] =
    sql"""SELECT matched, expected_mismatch, mismatch, could_not_replay, replay_errors
          FROM replay_hour WHERE replay_id = ${attempt.replay} AND hour = ${attempt.hour}"""
      .query[VerdictCounts]
      .unique
      .transact(transactor)

  def storedCoverage(attempt: AttemptId): IO[(Option[List[Byte]], Option[String])] =
    sql"""SELECT coverage, coverage_failure
          FROM replay_hour WHERE replay_id = ${attempt.replay} AND hour = ${attempt.hour}"""
      .query[(Option[Array[Byte]], Option[String])]
      .unique
      .transact(transactor)
      .map((data, failure) => (data.map(_.toList), failure))

  def storedRuleHits(attempt: AttemptId): IO[RuleHits] =
    sql"SELECT rule_hits::text FROM replay_hour WHERE replay_id = ${attempt.replay} AND hour = ${attempt.hour}"
      .query[String]
      .unique
      .transact(transactor)
      .map(decode[RuleHits](_).toTry.get)
