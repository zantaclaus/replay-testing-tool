package replay.tool.speedtest

import cats.effect.{IO, Resource}
import org.testcontainers.mysql.MySQLContainer
import replay.domain.Hour
import replay.domain.Secret
import replay.recording.RecordedRun
import replay.tool.settings.WarehouseSettings

import java.sql.{Connection, DriverManager, Timestamp}
import scala.concurrent.duration.DurationInt

/** A MySQL 8 in a container that stands in for the warehouse, for tests. */
object Warehouse:

  /** The warehouse with an empty `task_runs`. The table has no personal and no free-text column at all, so a read that
    * asked for one would fail.
    */
  val empty: Resource[IO, WarehouseSettings] =
    Resource
      .make(IO.blocking { val container = MySQLContainer("mysql:8.4"); container.start(); container })(container =>
        IO.blocking(container.stop())
      )
      .map: container =>
        WarehouseSettings(
          url = container.getJdbcUrl,
          user = container.getUsername,
          password = Secret(container.getPassword),
          queryTimeout = 30.seconds
        )
      .evalTap: settings =>
        connected(settings): connection =>
          val _ = connection
            .createStatement()
            .execute:
              """CREATE TABLE task_runs (
                 run_id      VARCHAR(64) NOT NULL,
                 task_type   VARCHAR(64) NOT NULL,
                 state       VARCHAR(64) NOT NULL,
                 recorded_at DATETIME(3) NOT NULL,
                 input       LONGBLOB,
                 calls       LONGBLOB,
                 output      LONGBLOB,
                 hour        CHAR(10)    NOT NULL,
                 INDEX task_runs_hour (hour)
               ) DEFAULT CHARSET = utf8mb4"""

  def insert(settings: WarehouseSettings, hour: Hour, runs: Seq[RecordedRun]): IO[Unit] =
    connected(settings): connection =>
      val insert = connection.prepareStatement:
        """INSERT INTO task_runs (run_id, task_type, state, recorded_at, input, calls, output, hour)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?)"""
      runs.foreach: run =>
        insert.setString(1, run.runId)
        insert.setString(2, run.taskType)
        insert.setString(3, run.state)
        insert.setTimestamp(4, Timestamp.from(run.recordedAt))
        insert.setBytes(5, run.input.orNull)
        insert.setBytes(6, run.calls.orNull)
        insert.setBytes(7, run.output.orNull)
        insert.setString(8, hour.text)
        insert.addBatch()
      val _ = insert.executeBatch()

  /** A connection of the test's own, with timeouts like every client a test makes. */
  def connection(settings: WarehouseSettings): Resource[IO, Connection] =
    Resource.fromAutoCloseable:
      IO.blocking:
        DriverManager.getConnection(
          s"${settings.url}?connectTimeout=5000&socketTimeout=30000",
          settings.user,
          settings.password.value
        )

  private def connected[A](settings: WarehouseSettings)(work: Connection => A): IO[A] =
    connection(settings).use(open => IO.blocking(work(open)))
