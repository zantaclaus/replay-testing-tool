package replay.tool.report

import cats.effect.IO
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.domain.Reason
import replay.tool.database.PostgresSuite
import replay.tool.replays.ReplayStatus
import replay.tool.report.Fixtures.*

import java.util.UUID
import scala.concurrent.duration.{Duration, DurationInt}

/** The finalize of a 7-day replay in which every run is not a Match: 168 hours that each counted 50,000 runs and stored
  * the first 10,000, which is 1.68 million stored rows. Two of the five groups have no stored run at all, so every hour
  * is read to its end.
  *
  * Run on demand, with the heap the test asserts:
  * {{{
  * sbt 'set tool / Test / javaOptions ++= Seq("-Xmx512m", "-Dreplay.volume=true")' \
  *     'tool/testOnly replay.tool.report.FinalizeVolumeSpec'
  * }}}
  */
class FinalizeVolumeSpec extends PostgresSuite:

  override def munitIgnore: Boolean = !sys.props.contains("replay.volume")

  override def munitIOTimeout: Duration = 15.minutes

  private val days = 7
  private val hoursPerDay = 24
  private val storedPerHour = 10_000
  private val runsPerHour = 50_000L

  private val groupsOfAnHour = List(statusChanged -> 30_000L, totalChanged -> 15_000L, renamed -> 4_000L)
  private val neverStored = List(Reason.badInput -> 990L, fraudScreen -> 10L)

  private def hourOf(day: Int): Fragment =
    fr"to_char(timestamp '2026-12-01 00:00' + ($day * 24 + hour_of_day) * interval '1 hour', 'YYYYMMDDHH24')"

  private def insertHours(replay: UUID, day: Int): ConnectionIO[Unit] =
    val hourCounts = counts(matched = 0, (groupsOfAnHour ++ neverStored)*)
    (fr"""INSERT INTO replay_hour
            (replay_id, hour, status, attempt, finished_at, runs_done, runs_total,
             matched, expected_mismatch, mismatch, could_not_replay, replay_errors)
          SELECT $replay,""" ++ hourOf(day) ++ fr""", 'finished', 1, now(), $runsPerHour, $runsPerHour,
                 ${hourCounts.matched}, ${hourCounts.expectedMismatch}, ${hourCounts.mismatch},
                 ${hourCounts.couldNotReplay}, ${hourCounts.replayErrors}
          FROM generate_series(0, ${hoursPerDay - 1}) AS hour_of_day""").update.run.void

  private def insertGroups(replay: UUID, day: Int): ConnectionIO[Unit] =
    (groupsOfAnHour ++ neverStored).zipWithIndex.traverse_ { case ((reason, runs), seq) =>
      (fr"""INSERT INTO hour_group (replay_id, hour, seq, reason_kind, reason_detail, runs, first_file, first_row)
            SELECT $replay,""" ++ hourOf(day) ++ fr""", $seq, ${reason.kind.word}, ${reason.detail}, $runs, 0, $seq
            FROM generate_series(0, ${hoursPerDay - 1}) AS hour_of_day""").update.run
    }

  /** Of every 10 stored runs of an hour, 6 are of the first group, 3 of the second and 1 of the third. */
  private def insertStoredRuns(replay: UUID, day: Int): ConnectionIO[Unit] =
    val List(most, some, few) = groupsOfAnHour.map(_._1): @unchecked
    (fr"""INSERT INTO non_match_run
            (replay_id, hour, position_file, position_row, run_id, reason_kind, reason_detail, differences)
          SELECT $replay,""" ++ hourOf(day) ++ fr""", row / 5000, row % 5000,
                 'run-' || hour_of_day || '-' || row,
                 CASE WHEN row % 10 < 9 THEN ${most.kind.word} ELSE ${few.kind.word} END,
                 CASE WHEN row % 10 < 6 THEN ${most.detail} WHEN row % 10 < 9 THEN ${some.detail} ELSE ${few.detail} END,
                 '{"kept": [{"path": "state:/lines/*/status", "kind": "changed"},
                            {"path": "state:/lines/*/total", "kind": "changed"},
                            {"path": "state:/lines/*/warehouse", "kind": "missing"},
                            {"path": "state:/lines/*/warehouseId", "kind": "added"},
                            {"path": "call:quota.reserve:request/amount", "kind": "type"}],
                   "total": 5}'::jsonb
          FROM generate_series(0, ${hoursPerDay - 1}) AS hour_of_day,
               generate_series(0, ${storedPerHour - 1}) AS row""").update.run.void

  test(
    "a 7-day replay with 1.68 million stored non-Match runs is finalized within the statement timeout and a 512 MB heap"
  ):
    val megabyte = 1024L * 1024L
    val finalize =
      Finalize(transactor, UUID.randomUUID, queue, thresholds, examplesPerGroup = 100, (_, _) => IO.none, _ => IO.never)
    val storedRows = (replay: UUID) =>
      sql"SELECT count(*) FROM non_match_run WHERE replay_id = $replay".query[Long].unique.transact(transactor)

    for
      replay <- insertReplay(ReplayStatus.Running).transact(transactor)
      _ <- (0 until days).toList.traverse_ : day =>
        (insertHours(replay, day) *> insertGroups(replay, day) *> insertStoredRuns(replay, day)).transact(transactor)
      stored <- storedRows(replay)
      timed <- finalize.finalizeOne.timed
      ended <- ended(replay).transact(transactor)
      _ <- IO.println(s"finalized $stored stored non-Match runs in ${timed._1.toMillis} ms")
    yield
      val groups = ended.report.toList.flatMap(_.groups)
      assert(Runtime.getRuntime.maxMemory <= 512 * megabyte, "run with -Xmx512m")
      assertEquals(database.statementTimeout, 30.seconds)
      assertEquals(stored, 1_680_000L)
      assert(timed._2)
      // A statement that was cancelled would have failed the attempt and left the replay to a second one.
      assertEquals((ended.status, ended.attempts), ("done", 1))
      assertEquals(groups.map(_.runs).sum, days * hoursPerDay * runsPerHour)
      assertEquals(groups.map(_.examples.size), List(100, 100, 100, 0, 0))
      assertEquals(groups.map(_.differences.map(_.total)), List(Some(5), Some(5), Some(5), None, None))
