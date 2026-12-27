package replay.tool.database

import cats.effect.IO
import cats.syntax.all.*
import doobie.implicits.*
import munit.CatsEffectSuite

import scala.concurrent.duration.{Duration, DurationInt}

/** An instance on a database that a newer version has migrated. The test has a database of its own, because it changes
  * the schema and its history.
  */
class NewerVersionSpec extends CatsEffectSuite:

  override def munitIOTimeout: Duration = 2.minutes

  test("an instance still starts, and still writes, after a newer version has migrated the database"):
    val newerVersionMigrates =
      sql"ALTER TABLE replay ADD COLUMN requested_by text".update.run *>
        sql"""INSERT INTO flyway_schema_history
                (installed_rank, version, description, type, script, checksum, installed_by, execution_time, success)
              VALUES (1000, '1000', 'requested by', 'SQL', 'V1000__requested_by.sql', 0, 'newer', 1, true)""".update.run
    Postgres.migrated.use: (database, transactor) =>
      for
        _ <- newerVersionMigrates.transact(transactor)
        _ <- Database.migrate(database)
        written <- ReplayRows.insertReplay(from = "2026120800", to = "2026120800").transact(transactor).attempt
      yield assert(written.isRight, written)
