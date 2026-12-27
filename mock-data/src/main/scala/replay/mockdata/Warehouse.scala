package replay.mockdata

import replay.domain.{Hour, Secret}

import java.sql.{Connection, DriverManager, PreparedStatement, Types}
import java.time.{LocalDateTime, ZoneOffset}
import java.util.Properties
import scala.util.Using

/** The warehouse table `task_runs`: the rows of the export, an hour at a time. Nothing is kept until `commit`. */
private[mockdata] final class Warehouse(connection: Connection):
  import Warehouse.*

  def createTable(): Unit = Using.resource(connection.createStatement())(statement => statement.execute(table): Unit)

  def clear(hour: Hour): Unit =
    Using.resource(connection.prepareStatement("DELETE FROM task_runs WHERE hour = ?")): statement =>
      statement.setString(1, hour.text)
      val _ = statement.executeUpdate()

  def insert(hour: Hour, rows: Seq[ExportRow]): Unit =
    Using.resource(connection.prepareStatement(insertRow)): statement =>
      rows
        .grouped(RowsPerBatch)
        .foreach: batch =>
          batch.foreach: row =>
            bind(statement, hour, row)
            statement.addBatch()
          val _ = statement.executeBatch()

  def commit(): Unit = connection.commit()

  private def bind(statement: PreparedStatement, hour: Hour, row: ExportRow): Unit =
    val run = row.run
    statement.setString(1, run.runId)
    statement.setString(2, run.taskType)
    statement.setString(3, run.state)
    statement.setObject(4, LocalDateTime.ofInstant(run.recordedAt, ZoneOffset.UTC))
    statement.setString(5, row.person.memberId)
    statement.setString(6, row.person.name)
    statement.setString(7, row.person.email)
    statement.setString(8, row.note)
    List(run.input, run.calls, run.output)
      .zip(9 to 11)
      .foreach: (payload, parameter) =>
        payload.fold(statement.setNull(parameter, Types.LONGVARBINARY))(statement.setBytes(parameter, _))
    statement.setString(12, hour.text)

private[mockdata] object Warehouse:

  private val RowsPerBatch = 1_000

  // The payloads are LONGBLOB, not JSON: MySQL rewrites a JSON document, and both sources of the speed test must
  // count the same bytes. recorded_at holds UTC.
  private val table =
    """CREATE TABLE IF NOT EXISTS task_runs (
      |  run_id VARCHAR(64) NOT NULL,
      |  task_type VARCHAR(64) NOT NULL,
      |  state VARCHAR(64) NOT NULL,
      |  recorded_at DATETIME(3) NOT NULL,
      |  member_id VARCHAR(64),
      |  member_name VARCHAR(255),
      |  member_email VARCHAR(255),
      |  note TEXT,
      |  input LONGBLOB,
      |  calls LONGBLOB,
      |  output LONGBLOB,
      |  hour CHAR(10) NOT NULL,
      |  PRIMARY KEY (hour, run_id)
      |) DEFAULT CHARACTER SET utf8mb4""".stripMargin

  private val insertRow =
    """INSERT INTO task_runs
      |  (run_id, task_type, state, recorded_at, member_id, member_name, member_email, note, input, calls, output, hour)
      |VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""".stripMargin

  /** A connection that sends a batch as one multi-row INSERT and commits only when told to. The caller closes it. */
  def connect(url: String, user: String, password: Secret): Connection =
    val settings = new Properties
    settings.setProperty("user", user)
    settings.setProperty("password", password.value)
    settings.setProperty("rewriteBatchedStatements", "true")
    settings.setProperty("connectTimeout", "10000")
    settings.setProperty("socketTimeout", "300000")
    val connection = DriverManager.getConnection(url, settings)
    connection.setAutoCommit(false)
    connection
