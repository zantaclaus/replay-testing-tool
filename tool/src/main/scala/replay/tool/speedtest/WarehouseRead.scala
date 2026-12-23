package replay.tool.speedtest

import cats.data.EitherT
import cats.effect.{IO, Resource}
import cats.syntax.all.*
import replay.domain.Hour
import replay.recording.{ExportSchema, RecordedRun}
import replay.tool.settings.WarehouseSettings
import replay.tool.speedtest.SpeedTestStep.{Connect, Fetch, Query}

import java.sql.{Connection, DriverManager, PreparedStatement, ResultSet, SQLException, SQLTimeoutException}
import java.util.Properties
import scala.concurrent.duration.{DurationInt, FiniteDuration}

/** The speed test's read of one hour from the warehouse, on a connection of its own. */
private[speedtest] object WarehouseRead:

  /** The columns the export is read with, and no other: the personal and free-text columns are never asked for. */
  val query: String = s"SELECT ${ExportSchema.readColumns.mkString(", ")} FROM task_runs WHERE hour = ?"

  private val ConnectTimeout = 10.seconds

  // The warehouse ends a query that is over its time and says so. The socket's own timeout is for a warehouse that
  // says nothing at all any more, so it comes later.
  private val SilenceAfterQueryTimeout = 10.seconds

  def measure(settings: WarehouseSettings)(hour: Hour): IO[Measurement] =
    StepClock.measure: clock =>
      Resource
        .make(clock.time(Connect)(connect(settings)))(_.traverse_(abort))
        .use(_.flatTraverse(count(_, hour, settings.queryTimeout, clock)))

  /** A statement whose rows arrive one at a time, so memory does not grow with the hour. */
  def statement(connection: Connection, hour: Hour, queryTimeout: FiniteDuration): PreparedStatement =
    val statement = connection.prepareStatement(query, ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY)
    // The MySQL driver streams only at this fetch size; at any other it reads the whole result into memory first.
    statement.setFetchSize(Integer.MIN_VALUE)
    // Whole seconds, and 0 would mean no limit.
    statement.setQueryTimeout(queryTimeout.toSeconds.toInt.max(1))
    statement.setString(1, hour.text)
    statement

  private def connect(settings: WarehouseSettings): IO[Either[SpeedTestFailure, Connection]] =
    answered:
      IO.blocking:
        val properties = new Properties
        properties.setProperty("user", settings.user)
        properties.setProperty("password", settings.password.value)
        properties.setProperty("connectTimeout", ConnectTimeout.toMillis.toString)
        properties.setProperty("socketTimeout", (settings.queryTimeout + SilenceAfterQueryTimeout).toMillis.toString)
        DriverManager.getConnection(settings.url, properties)

  private def count(
      connection: Connection,
      hour: Hour,
      queryTimeout: FiniteDuration,
      clock: StepClock
  ): IO[Either[SpeedTestFailure, RunCount]] =
    def step[A](step: SpeedTestStep)(work: => A): EitherT[IO, SpeedTestFailure, A] =
      EitherT(clock.time(step)(answered(IO.blocking(work).cancelable(abort(connection)))))
    val counted =
      for
        rows <- step(Query)(statement(connection, hour, queryTimeout).executeQuery())
        counted <- step(Fetch)(countAndDrop(rows))
      yield counted
    counted.value

  private def countAndDrop(rows: ResultSet): RunCount =
    var counted = RunCount.none
    while rows.next() do counted += RunCount.of(run(rows))
    counted

  private def run(row: ResultSet): RecordedRun =
    RecordedRun(
      runId = row.getString(ExportSchema.RunId),
      taskType = row.getString(ExportSchema.TaskType),
      state = row.getString(ExportSchema.State),
      recordedAt = row.getTimestamp(ExportSchema.RecordedAt).toInstant,
      input = Option(row.getBytes(ExportSchema.Input)),
      calls = Option(row.getBytes(ExportSchema.Calls)),
      output = Option(row.getBytes(ExportSchema.Output))
    )

  // Not close(): with rows still unread, closing first fetches every one of them. Aborting drops the socket, which
  // also ends a read that is waiting on it.
  private def abort(connection: Connection): IO[Unit] = IO.blocking(connection.abort(_.run()))

  private def answered[A](work: IO[A]): IO[Either[SpeedTestFailure, A]] =
    work
      .attemptNarrow[SQLException]
      .map(_.leftMap:
        case _: SQLTimeoutException => SpeedTestFailure.QueryTimeout
        case _ => SpeedTestFailure.WarehouseUnreachable)
