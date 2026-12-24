package replay.tool.database

import cats.effect.IO
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import doobie.postgres.sqlstate
import replay.domain.ReasonKind
import replay.tool.queue.{AttemptCause, HourStatus}
import replay.tool.replays.ReplayStatus
import replay.tool.speedtest.{SpeedTestSource, SpeedTestStatus}

import java.util.UUID
import scala.concurrent.duration.DurationInt

class DatabaseSpec extends PostgresSuite:

  private val hour = "2026120800"

  private def insertReplay(id: UUID, status: String = "queued"): ConnectionIO[Int] =
    sql"""INSERT INTO replay (id, handler, image_commit, image_digest, from_hour, to_hour, lanes, coverage, status)
          VALUES ($id, 'allocate-order', 'commit', ${ReplayRows.imageDigest}, $hour, $hour, 4, true, $status)""".update.run

  private def insertHour(replay: UUID, status: String = "queued"): ConnectionIO[Int] =
    sql"INSERT INTO replay_hour (replay_id, hour, status) VALUES ($replay, $hour, $status)".update.run

  private def insertAttempt(replay: UUID, cause: String): ConnectionIO[Int] =
    sql"""INSERT INTO hour_attempt (replay_id, hour, number, instance, cause)
          VALUES ($replay, $hour, 1, ${UUID.randomUUID}, $cause)""".update.run

  private def insertGroup(replay: UUID, reasonKind: String): ConnectionIO[Int] =
    sql"""INSERT INTO hour_group (replay_id, hour, seq, reason_kind, reason_detail, runs, first_file, first_row)
          VALUES ($replay, $hour, 0, $reasonKind, 'input', 1, 0, 0)""".update.run

  private def insertSpeedTest(source: String, status: String): ConnectionIO[Int] =
    sql"""INSERT INTO speed_test (id, source, hour, status, holder)
          VALUES (${UUID.randomUUID}, $source, $hour, $status, ${UUID.randomUUID})""".update.run

  private def insertWithHour(insert: UUID => ConnectionIO[Int]): ConnectionIO[Int] =
    val replay = UUID.randomUUID
    insertReplay(replay) *> insertHour(replay) *> insert(replay)

  /** Every fixed word is stored, and a word outside them is refused by the table's own check. */
  private def storesOnlyFixedWords(words: List[String])(insert: String => ConnectionIO[Int]): IO[Unit] =
    for
      stored <- words.traverse(insert).transact(transactor)
      refused <- insert("another word").transact(transactor).attemptSqlState
    yield
      assertEquals(stored, words.as(1))
      assertEquals(refused, Left(sqlstate.class23.CHECK_VIOLATION))

  test("migrating an empty database creates every table of the tool"):
    val tables = sql"""SELECT table_name::text FROM information_schema.tables
                       WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history'"""
      .query[String]
      .to[Set]
      .transact(transactor)

    assertIO(
      tables,
      Set(
        "replay",
        "replay_hour",
        "hour_attempt",
        "hour_group",
        "non_match_run",
        "image_source",
        "handler_description",
        "speed_test",
        "instance"
      )
    )

  test("migrating a database that is up to date changes nothing"):
    val applied = sql"SELECT count(*) FROM flyway_schema_history".query[Int].unique.transact(transactor)

    for
      before <- applied
      _ <- Database.migrate(database)
      after <- applied
    yield
      assert(before > 0)
      assertEquals(after, before)

  test("every connection of the pool has the statement timeout and the lock timeout"):
    val timeouts = (
      sql"SHOW statement_timeout".query[String].unique,
      sql"SHOW lock_timeout".query[String].unique
    ).tupled.transact(transactor)

    assertIO(timeouts, ("30s", "5s"))

  test("a statement that runs longer than the statement timeout is ended"):
    val impatient = Database.transactor(database.copy(statementTimeout = 200.millis))
    val ended = impatient.use(sql"SELECT pg_sleep(30)".query[Unit].unique.transact(_).attemptSqlState)

    assertIO(ended, Left(sqlstate.class57.QUERY_CANCELED))

  test("a replay is stored in each status and in no other"):
    storesOnlyFixedWords(ReplayStatus.values.toList.map(_.word))(insertReplay(UUID.randomUUID, _))

  test("an hour is stored in each status and in no other"):
    storesOnlyFixedWords(HourStatus.values.toList.map(_.word)): status =>
      val replay = UUID.randomUUID
      insertReplay(replay) *> insertHour(replay, status)

  test("an attempt is stored with each cause and with no other"):
    storesOnlyFixedWords(AttemptCause.values.toList.map(_.word))(cause => insertWithHour(insertAttempt(_, cause)))

  test("a group is stored with each reason kind and with no other"):
    storesOnlyFixedWords(ReasonKind.values.toList.map(_.word))(kind => insertWithHour(insertGroup(_, kind)))

  test("a speed test is stored for each source and for no other"):
    storesOnlyFixedWords(SpeedTestSource.values.toList.map(_.word))(insertSpeedTest(_, "running"))

  test("a speed test is stored in each status and in no other"):
    storesOnlyFixedWords(SpeedTestStatus.values.toList.map(_.word))(insertSpeedTest("s3", _))

  test("saving the same non-Match run twice is refused, not merged"):
    def insertRun(replay: UUID) =
      sql"""INSERT INTO non_match_run
              (replay_id, hour, position_file, position_row, run_id, reason_kind, reason_detail, differences)
            VALUES ($replay, $hour, 0, 17, 'run-000017', 'bad input', 'input', '{"kept": [], "total": 0}'::jsonb)""".update.run
    val twice = insertWithHour(replay => insertRun(replay) *> insertRun(replay)).transact(transactor).attemptSqlState

    assertIO(twice, Left(sqlstate.class23.UNIQUE_VIOLATION))

  // Last, because it changes the schema the other tests share.
  test("an instance still starts, and still writes, after a newer version has migrated the database"):
    val newerVersionMigrates =
      sql"ALTER TABLE replay ADD COLUMN requested_by text".update.run *>
        sql"""INSERT INTO flyway_schema_history
                (installed_rank, version, description, type, script, checksum, installed_by, execution_time, success)
              VALUES (1000, '1000', 'requested by', 'SQL', 'V1000__requested_by.sql', 0, 'newer', 1, true)""".update.run
    val writtenByThisVersion = insertReplay(UUID.randomUUID).transact(transactor)

    assertIO(newerVersionMigrates.transact(transactor) *> Database.migrate(database) *> writtenByThisVersion, 1)
