package replay.recording

import com.dimafeng.testcontainers.MinIOContainer
import com.dimafeng.testcontainers.munit.TestContainerForAll
import munit.FunSuite
import org.apache.parquet.hadoop.ParquetFileReader
import replay.domain.Fixtures.hour
import replay.domain.{Position, Secret}
import replay.recording.ExportFailure.{NoExport, Transport, Unreadable}
import replay.recording.Fixtures.*
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.{CreateBucketRequest, PutObjectRequest}

import java.net.URI
import scala.concurrent.duration.DurationInt
import scala.jdk.CollectionConverters.*
import scala.util.Using

class ExportSpec extends FunSuite with TestContainerForAll:

  override val containerDef: MinIOContainer.Def = MinIOContainer.Def(MinioImage.name)

  private val bucket = "recorded-runs"
  private val prefix = "task-runs"
  private val timeouts =
    BucketTimeouts(connect = 5.seconds, read = 10.seconds, total = 30.seconds)

  private def client(minio: MinIOContainer): S3Client =
    val credentials = BucketCredentials(Secret(minio.userName), Secret(minio.password))
    BucketClient(BucketAccess(URI.create(minio.s3URL), "us-east-1", credentials, pathStyle = true, timeouts))

  override def afterContainersStart(minio: MinIOContainer): Unit =
    Using.resource(client(minio)): open =>
      val _ = open.createBucket(CreateBucketRequest.builder().bucket(bucket).build())

  /** One hour's folder in the bucket. Each test takes an hour of its own. */
  private final class HourFolder(client: S3Client, hourText: String):
    private val name = hour(hourText).folder(prefix)

    val exported = new Export(client, bucket, prefix)

    def put(file: String, bytes: Array[Byte]): Unit =
      val request = PutObjectRequest.builder().bucket(bucket).key(s"$name/$file").build()
      val _ = client.putObject(request, RequestBody.fromBytes(bytes))

    def dataFiles: List[DataFile] = exported.dataFiles(hour(hourText)).orFail

    def onlyDataFile: DataFile = dataFiles match
      case List(only) => only
      case other => fail(s"expected one data file, found ${other.size}")

    def fetchLog(file: DataFile): FetchLog = new FetchLog(new ObjectRanges(client, bucket, file))

  private def withHour[A](hourText: String)(test: HourFolder => A): A =
    withContainers(minio => Using.resource(client(minio))(open => test(new HourFolder(open, hourText))))

  private final case class ColumnChunk(rowGroup: Int, column: String, offset: Long, size: Long)

  private def columnChunks(file: Array[Byte]): List[ColumnChunk] =
    Using.resource(ParquetFileReader.open(RangedStream.inputFile(ByteRanges.of(file)))): parquet =>
      for
        (rowGroup, index) <- parquet.getRowGroups.asScala.toList.zipWithIndex
        chunk <- rowGroup.getColumns.asScala
      yield ColumnChunk(index, chunk.getPath.toDotString, chunk.getStartingPos, chunk.getTotalSize)

  private def fetched(log: FetchLog, chunk: ColumnChunk): Boolean =
    log.fetches.exists(_.overlaps(chunk.offset, chunk.size))

  test("the data files of an hour are listed in name order with their sizes, without the names that are not data"):
    withHour("2026120100"): folder =>
      folder.put("part-00001.parquet", new Array[Byte](20))
      folder.put("_SUCCESS", Array.empty)
      folder.put("part-00000.parquet", new Array[Byte](10))
      folder.put(".part-00000.parquet.crc", new Array[Byte](4))
      folder.put("_temporary/part-00002.parquet", new Array[Byte](30))
      folder.put("archive/part-00003.parquet", new Array[Byte](40))

      assertEquals(
        folder.dataFiles.map(file => (file.index, file.key, file.size)),
        List(
          (0, "task-runs-20261201-00/part-00000.parquet", 10L),
          (1, "task-runs-20261201-00/part-00001.parquet", 20L)
        )
      )

  test("more data files than one listing page holds are all listed"):
    withHour("2026120101"): folder =>
      val names = List.tabulate(1100)(number => f"part-$number%05d.parquet")
      names.foreach(folder.put(_, Array.empty))

      assertEquals(folder.dataFiles.map(_.key.stripPrefix("task-runs-20261201-01/")), names)

  test("an hour with no folder has no export"):
    withHour("2026120102"): folder =>
      assertEquals(folder.exported.dataFiles(hour("2026120102")), Left(NoExport))

  test("an hour whose folder holds no data file has no export"):
    withHour("2026120103"): folder =>
      folder.put("_SUCCESS", Array.empty)

      assertEquals(folder.exported.dataFiles(hour("2026120103")), Left(NoExport))

  test("every run of every file comes back in row order with its position"):
    withHour("2026120104"): folder =>
      val written = runs(50)
      folder.put("part-0.parquet", exportFile(written.take(25), rowsPerRowGroup = 10))
      folder.put("part-1.parquet", exportFile(written.drop(25), rowsPerRowGroup = 10))

      val read = folder.dataFiles.flatMap: file =>
        Using.resource(folder.exported.open(file).orFail)(reader => shownRuns(reader.readAll))

      val positions = List(0, 1).flatMap(file => List.tabulate(25)(row => Position(file, row.toLong)))
      assertEquals(read, positions.zip(written.map(shown)))

  test("reading from the bucket can start inside one row group and stop inside another"):
    withHour("2026120105"): folder =>
      val written = runs(25)
      folder.put("part-0.parquet", exportFile(written, rowsPerRowGroup = 10))

      val read = Using.resource(folder.exported.open(folder.onlyDataFile).orFail): reader =>
        shownRuns(reader.read(from = 7, count = 6))

      assertEquals(read, (7 until 13).map(row => (Position(0, row.toLong), shown(written(row)))).toList)

  test("opening a file fetches its footer and none of its runs"):
    withHour("2026120106"): folder =>
      val bytes = exportFile(runs(30), rowsPerRowGroup = 10)
      folder.put("part-0.parquet", bytes)
      val log = folder.fetchLog(folder.onlyDataFile)

      Using.resource(RunReader.open(log, file = 0).orFail)(_ => ())

      assertEquals(columnChunks(bytes).filter(fetched(log, _)), Nil)
      assert(log.bytesFetched < bytes.length)

  test("reading rows of one row group fetches the read columns of that row group and no other part of the file"):
    withHour("2026120107"): folder =>
      val bytes = exportFile(runs(30), rowsPerRowGroup = 10)
      folder.put("part-0.parquet", bytes)
      val log = folder.fetchLog(folder.onlyDataFile)

      Using.resource(RunReader.open(log, file = 0).orFail)(_.read(from = 12, count = 3).foreach(_.orFail))

      val expected =
        columnChunks(bytes).filter(chunk => chunk.rowGroup == 1 && ExportSchema.readColumns.contains(chunk.column))
      assertEquals(columnChunks(bytes).filter(fetched(log, _)), expected)
      assert(log.bytesFetched < bytes.length / 2)

  test("the personal and free-text columns are never fetched, even when every run is read"):
    withHour("2026120108"): folder =>
      val bytes = exportFile(runs(30), rowsPerRowGroup = 10)
      folder.put("part-0.parquet", bytes)
      val log = folder.fetchLog(folder.onlyDataFile)

      Using.resource(RunReader.open(log, file = 0).orFail)(_.readAll.foreach(_.orFail))

      val fetchedColumns = columnChunks(bytes).filter(fetched(log, _)).map(_.column).distinct
      assertEquals(fetchedColumns, ExportSchema.readColumns)
      assert(log.bytesFetched < bytes.length)

  test("the footer of a file written without statistics for the personal columns holds none of their values"):
    withHour("2026120115"): folder =>
      folder.put("part-0.parquet", exportFile(runs(30), rowsPerRowGroup = 10))
      val log = folder.fetchLog(folder.onlyDataFile)

      Using.resource(RunReader.open(log, file = 0).orFail)(_ => ())

      assert(log.holds("run-0"), "the footer is fetched and holds the statistics of the other columns")
      assert(!log.holds(Canary))

  test("reading a whole file never fetches more than one row group at a time"):
    withHour("2026120109"): folder =>
      val bytes = exportFile(runs(30), rowsPerRowGroup = 10)
      folder.put("part-0.parquet", bytes)
      val log = folder.fetchLog(folder.onlyDataFile)

      Using.resource(RunReader.open(log, file = 0).orFail)(_.readAll.foreach(_.orFail))

      val chunks = columnChunks(bytes)
      val largestRowGroup = chunks.groupMapReduce(_.rowGroup)(_.size)(_ + _).values.max
      val ofColumnData = log.fetches.filter(fetch => chunks.exists(chunk => fetch.overlaps(chunk.offset, chunk.size)))
      assert(ofColumnData.map(_.length).max <= largestRowGroup)

  test("a file downloaded whole decodes to the same runs as the file read in ranges"):
    withHour("2026120110"): folder =>
      folder.put("part-0.parquet", exportFile(runs(25), rowsPerRowGroup = 10))
      val file = folder.onlyDataFile

      val whole = folder.exported.download(file).flatMap(RunReader.inMemory(file, _)).orFail
      val ranged = folder.exported.open(file).orFail

      assertEquals(shownRuns(whole.readAll), shownRuns(ranged.readAll))

  test("a file that is not Parquet is an unreadable export"):
    withHour("2026120111"): folder =>
      folder.put("part-0.parquet", s"$Canary is not a Parquet file".getBytes)

      val failure = folder.exported.open(folder.onlyDataFile).left.toOption.get

      assertEquals(failure, Unreadable("java.lang.RuntimeException"))

  private val replacements: List[(String, String, Array[Byte] => Array[Byte])] = List(
    ("a little shorter", "2026120112", _.dropRight(4)),
    ("much shorter", "2026120114", _.dropRight(100)),
    ("of the same size", "2026120116", _.reverse),
    ("larger", "2026120117", bytes => bytes ++ bytes)
  )

  for (replacement, hourText, replaced) <- replacements do
    test(
      s"a file replaced by one $replacement since it was listed is a transport failure and not an unreadable export"
    ):
      withHour(hourText): folder =>
        val bytes = exportFile(runs(25), rowsPerRowGroup = 10)
        folder.put("part-0.parquet", bytes)
        val listed = folder.onlyDataFile
        folder.put("part-0.parquet", replaced(bytes))

        val failures = List(folder.exported.open(listed), folder.exported.download(listed)).flatMap(_.left.toOption)

        assertEquals(failures, List.fill(2)(Transport("software.amazon.awssdk.services.s3.model.S3Exception")))

  test("a file replaced while it is read fails the read, and no run of the new version is given out"):
    withHour("2026120118"): folder =>
      folder.put("part-0.parquet", exportFile(runs(20), rowsPerRowGroup = 10))
      val batches = folder.exported.open(folder.onlyDataFile).orFail.readAll
      val first = batches.next()
      folder.put("part-0.parquet", exportFile(runs(20).reverse, rowsPerRowGroup = 10))

      assertEquals(first.map(_.size), Right(10))
      assertEquals(
        batches.map(_.map(_.size)).toList,
        List(Left(Transport("software.amazon.awssdk.services.s3.model.S3Exception")))
      )

  test("a file that is gone after it was listed is a transport failure and not an unreadable export"):
    withHour("2026120113"): folder =>
      val gone = DataFile(0, "task-runs-20261201-13/part-0.parquet", 1000, eTag = "gone")

      val failure = folder.exported.open(gone).left.toOption.get

      assertEquals(failure, Transport("software.amazon.awssdk.services.s3.model.NoSuchKeyException"))
