package replay.tool.speedtest

import cats.effect.IO
import cats.syntax.all.*
import munit.CatsEffectSuite
import replay.domain.Fixtures.hour
import replay.domain.Hour
import replay.domain.Secret
import replay.recording.Fixtures.{exportFile, runs}
import replay.recording.{BucketTimeouts, Export, ExportSchema, RecordedRun}
import replay.testing.ClosedPort
import replay.tool.CapturedLogs
import replay.tool.health.{Bucket, Minio}
import replay.tool.settings.{BucketSettings, ByteSize, SpeedTestSettings, WarehouseSettings}
import replay.tool.speedtest.SpeedTestFailure.*
import replay.tool.speedtest.SpeedTestStep.*
import software.amazon.awssdk.services.s3.S3Client

import java.sql.ResultSet
import scala.concurrent.duration.{Duration, DurationInt}

/** Each test takes an hour of its own, because the tests share the warehouse and the bucket. */
class SpeedTestSourcesSpec extends CatsEffectSuite:

  override def munitIOTimeout: Duration = 3.minutes

  private val sources = ResourceSuiteLocalFixture(
    "warehouse and bucket",
    (Warehouse.empty, Minio.emptyBucket.mproduct(Bucket.client)).tupled
  )

  override def munitFixtures = List(sources)

  private def warehouse: WarehouseSettings = sources()._1
  private def bucket: BucketSettings = sources()._2._1
  private def client: S3Client = sources()._2._2

  private val roomy = SpeedTestSettings(memoryBudget = ByteSize.megabytes(64), filesAtOnce = 2)

  private def fromWarehouse(hour: Hour, settings: WarehouseSettings = warehouse): IO[Measurement] =
    WarehouseRead.measure(settings)(hour)

  private def fromS3(
      hour: Hour,
      settings: SpeedTestSettings = roomy,
      bucket: BucketSettings = bucket,
      client: S3Client = client
  ): IO[Measurement] =
    S3Read.measure(new Export(client, bucket.name, bucket.prefix), settings)(hour)

  private def put(hour: Hour, file: String, bytes: Array[Byte]): IO[Unit] = Minio.put(client, bucket, hour, file, bytes)

  /** Runs as production records them: most whole, some with a column that is null, one with text that is not ASCII. */
  private val recorded: Vector[RecordedRun] =
    runs(40)
      .updated(3, runs(40)(3).copy(calls = None))
      .updated(17, runs(40)(17).copy(input = None, output = None))
      .updated(29, runs(40)(29).copy(state = "จัดสรรแล้ว"))

  private def countOf(runs: Seq[RecordedRun]): RunCount = RunCount(runs.size.toLong, runs.map(_.bytes).sum)

  /** The same runs in both sources: three files of several row groups in the bucket, rows in the warehouse. */
  private def loadIntoBoth(hour: Hour): IO[Unit] =
    val files = recorded
      .grouped(15)
      .toList
      .zipWithIndex
      .traverse_ : (runs, index) =>
        put(hour, s"part-$index.parquet", exportFile(runs, rowsPerRowGroup = 6))
    files *> Warehouse.insert(warehouse, hour, recorded)

  private def whileTableIsLocked[A](test: IO[A]): IO[A] =
    Warehouse
      .connection(warehouse)
      .use: other =>
        IO.blocking(other.createStatement().execute("LOCK TABLES task_runs WRITE")) *> test

  test("the same hour read from the warehouse and from S3 gives the same rows and the same bytes"):
    val both = hour("2026120100")

    for
      _ <- loadIntoBoth(both)
      warehouse <- fromWarehouse(both)
      s3 <- fromS3(both)
    yield
      assertEquals(warehouse.counted, Right(countOf(recorded)))
      assertEquals(s3.counted, warehouse.counted)

  test("the two sources count only the hour that was asked for"):
    val asked = hour("2026120101")
    val next = hour("2026120102")

    for
      _ <- put(asked, "part-0.parquet", exportFile(runs(7), rowsPerRowGroup = 5))
      _ <- put(next, "part-0.parquet", exportFile(runs(9), rowsPerRowGroup = 5))
      _ <- Warehouse.insert(warehouse, asked, runs(7))
      _ <- Warehouse.insert(warehouse, next, runs(9))
      warehouse <- fromWarehouse(asked)
      s3 <- fromS3(asked)
    yield
      assertEquals(warehouse.counted.map(_.rows), Right(7L))
      assertEquals(s3.counted.map(_.rows), Right(7L))

  test("a warehouse read is timed as connect, query and fetch"):
    assertIO(fromWarehouse(hour("2026120103")).map(_.steps.map(_.step)), List(Connect, Query, Fetch))

  test("an S3 read is timed as list, download and decode, however many files the hour has"):
    val several = hour("2026120104")
    val files = List("part-0.parquet", "part-1.parquet", "part-2.parquet")

    for
      _ <- files.traverse_(put(several, _, exportFile(runs(5), rowsPerRowGroup = 5)))
      measured <- fromS3(several)
    yield assertEquals(measured.steps.map(_.step), List(ListFiles, Download, Decode))

  test("the warehouse query names the columns the export is read with and no personal or free-text column"):
    assertEquals(
      WarehouseRead.query,
      "SELECT run_id, task_type, state, recorded_at, input, calls, output FROM task_runs WHERE hour = ?"
    )
    assertEquals(ExportSchema.personalColumns.filter(WarehouseRead.query.contains), Nil)

  test("the warehouse statement streams its rows forward only, under the query timeout"):
    Warehouse
      .connection(warehouse)
      .use: connection =>
        IO.blocking:
          val statement = WarehouseRead.statement(connection, hour("2026120105"), queryTimeout = 90.seconds)

          assertEquals(statement.getFetchSize, Integer.MIN_VALUE)
          assertEquals(statement.getResultSetType, ResultSet.TYPE_FORWARD_ONLY)
          assertEquals(statement.getResultSetConcurrency, ResultSet.CONCUR_READ_ONLY)
          assertEquals(statement.getQueryTimeout, 90)

  test("an hour the warehouse has no rows for is counted as nothing"):
    assertIO(fromWarehouse(hour("2026120106")).map(_.counted), Right(RunCount.none))

  test("a warehouse that does not answer fails the test as warehouse unreachable, with no step timed"):
    val nowhere = warehouse.copy(url = s"jdbc:mysql://127.0.0.1:${ClosedPort.number()}/tasks")

    assertIO(fromWarehouse(hour("2026120107"), nowhere), Measurement(Nil, Left(WarehouseUnreachable)))

  test("a warehouse that refuses the password fails the test as warehouse unreachable"):
    val refused = warehouse.copy(password = Secret("not-the-password"))

    assertIO(fromWarehouse(hour("2026120108"), refused).map(_.counted), Left(WarehouseUnreachable))

  test("a query that runs longer than the query timeout fails the test as query timeout, after the connect step"):
    val impatient = warehouse.copy(queryTimeout = 1.second)

    for measured <- whileTableIsLocked(fromWarehouse(hour("2026120109"), impatient))
    yield
      assertEquals(measured.counted, Left(QueryTimeout))
      assertEquals(measured.steps.map(_.step), List(Connect))

  test("an hour with no folder in the bucket fails the test as no export"):
    assertIO(fromS3(hour("2026120110")).map(_.counted), Left(NoExport))

  test("a file that is not Parquet fails the test as unreadable export, and the log has the class of what was thrown"):
    val broken = hour("2026120111")

    for
      _ <- put(broken, "part-0.parquet", "not a Parquet file".getBytes)
      captured <- CapturedLogs.during(fromS3(broken))
    yield
      assertEquals(captured.result.counted, Left(UnreadableExport))
      assert(captured.logs.exists(_.contains("unreadable export: java.lang.RuntimeException")), captured.logs)

  test("a bucket that does not answer fails the test as bucket unreachable"):
    val access = bucket.access.copy(
      endpoint = ClosedPort.address(),
      timeouts = BucketTimeouts(connect = 1.second, read = 1.second, total = 5.seconds)
    )
    val nowhere = bucket.copy(access = access)

    assertIO(
      Bucket.client(nowhere).use(fromS3(hour("2026120112"), bucket = nowhere, _)),
      Measurement(Nil, Left(BucketUnreachable))
    )

  test(
    "a file larger than the memory budget fails the test, after the list step, with the words that name the setting"
  ):
    val large = hour("2026120113")
    val megabyte = SpeedTestSettings(memoryBudget = ByteSize.megabytes(1), filesAtOnce = 2)
    val overOneMegabyte = exportFile(runs(2500), rowsPerRowGroup = 1000)

    for
      _ <- put(large, "part-0.parquet", exportFile(runs(5), rowsPerRowGroup = 5))
      _ <- put(large, "part-1.parquet", overOneMegabyte)
      measured <- fromS3(large, megabyte)
    yield
      assert(overOneMegabyte.length > 1024 * 1024)
      assertEquals(
        measured.counted.left.map(_.word),
        Left("file larger than memory budget (SPEED_TEST_MEMORY_BUDGET)")
      )
      assertEquals(measured.steps.map(_.step), List(ListFiles))

  test("an hour of more files than are read at once, under a budget that fits one at a time, is counted whole"):
    val tight = hour("2026120114")
    val file = exportFile(runs(20), rowsPerRowGroup = 8)
    val fitsOne = SpeedTestSettings(memoryBudget = ByteSize.parse(s"${file.length + 1}").get, filesAtOnce = 4)

    for
      _ <- List.tabulate(6)(index => put(tight, s"part-$index.parquet", file)).sequence_
      measured <- fromS3(tight, fitsOne)
    yield assertEquals(measured.counted, Right(RunCount(rows = 120, bytes = 6 * countOf(runs(20)).bytes)))
