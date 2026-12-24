package replay.recording

import munit.FunSuite
import org.apache.parquet.hadoop.metadata.CompressionCodecName
import org.apache.parquet.schema.MessageType
import replay.domain.Position
import replay.recording.ExportFailure.Unreadable
import replay.recording.Fixtures.*

import scala.jdk.CollectionConverters.*

class RunReaderSpec extends FunSuite:

  private val onlyFile = DataFile(index = 0, key = "part-0.parquet", size = 0)

  private def reader(bytes: Array[Byte], file: DataFile = onlyFile): RunReader =
    RunReader.inMemory(file, bytes).orFail

  test("a run comes back as it was written"):
    val written = run(7)

    val read = reader(exportFile(Seq(written), rowsPerRowGroup = 10)).readAll.flatMap(_.orFail).map(_.run).toList

    assertEquals(read.map(shown), List(shown(written)))

  test("a null input, calls or output comes back absent"):
    val written = Seq(run(0), run(1).copy(input = None), run(2).copy(calls = None), run(3).copy(output = None), run(4))

    val read = reader(exportFile(written, rowsPerRowGroup = 10)).readAll.flatMap(_.orFail).map(_.run).toList

    assertEquals(read.map(shown), written.map(shown).toList)

  test("a reader knows its row groups and its rows before it reads any"):
    val file = reader(exportFile(runs(25), rowsPerRowGroup = 10))

    assertEquals(file.rowGroups, Vector(10L, 10L, 5L))
    assertEquals(file.rows, 25L)

  test("reading gives batches of up to 128 runs, and no batch spans two row groups"):
    val batches = reader(exportFile(runs(700), rowsPerRowGroup = 300)).readAll.map(_.orFail.size).toList

    assertEquals(batches, List(128, 128, 44, 128, 128, 44, 100))

  test("a row group is fetched when its first batch is asked for, and its other batches fetch nothing more"):
    val log = new FetchLog(ByteRanges.of(exportFile(runs(300), rowsPerRowGroup = 300)))
    val batches = RunReader.open(log, file = 0).orFail.readAll
    val forTheFooter = log.fetches.size

    val first = batches.next().orFail
    val forTheFirstBatch = log.fetches.size
    val rest = batches.map(_.orFail.size).toList

    assert(forTheFirstBatch > forTheFooter)
    assertEquals(first.map(_.position.row), Vector.range(0L, 128L))
    assertEquals(rest, List(128, 44))
    assertEquals(log.fetches.size, forTheFirstBatch)

  test("a run's position is the index of its file and its row in that file"):
    val third = DataFile(index = 2, key = "part-2.parquet", size = 0)

    val positions =
      reader(exportFile(runs(25), rowsPerRowGroup = 10), third).readAll.flatMap(_.orFail).map(_.position)

    assertEquals(positions.toList, List.tabulate(25)(row => Position(file = 2, row = row.toLong)))

  test("reading can start inside one row group and stop inside another"):
    val written = runs(25)

    val read = shownRuns(reader(exportFile(written, rowsPerRowGroup = 10)).read(from = 7, count = 6))

    assertEquals(read, (7 until 13).map(row => (Position(0, row.toLong), shown(written(row)))).toList)

  test("reading past the last row stops at the last row"):
    val read = shownRuns(reader(exportFile(runs(25), rowsPerRowGroup = 10)).read(from = 23, count = 100))

    assertEquals(read.map((position, _) => position.row), List(23L, 24L))

  test("a file with no runs reads as no batches"):
    assertEquals(reader(exportFile(Nil, rowsPerRowGroup = 10)).readAll.toList, Nil)

  test("bytes that are not Parquet are unreadable, and the failure keeps only the exception's class"):
    val notParquet = s"$Canary is not a Parquet file".getBytes

    val failure = RunReader.inMemory(onlyFile, notParquet).left.toOption.get

    assertEquals(failure, Unreadable("java.lang.RuntimeException"))
    assert(!failure.retryable)

  test("an empty file is unreadable"):
    assert(RunReader.inMemory(onlyFile, Array.empty).left.exists(_.isInstanceOf[Unreadable]))

  test("a file without one of the columns the tool reads is unreadable"):
    val withoutCalls =
      new MessageType("run", ExportSchema.file.getFields.asScala.filterNot(_.getName == ExportSchema.Calls).asJava)
    val bytes = parquetFile(withoutCalls, rowsPerRowGroup = 10)(_ => Nil)

    val failure = RunReader.inMemory(onlyFile, bytes).left.toOption.get

    assertEquals(failure, Unreadable("org.apache.parquet.io.InvalidRecordException"))

  test("a file compressed with another codec than ZSTD is unreadable"):
    val snappy = exportFile(runs(5), rowsPerRowGroup = 10, codec = CompressionCodecName.SNAPPY)

    val batches = reader(snappy).readAll.toList

    assertEquals(batches, List(Left(Unreadable("java.lang.UnsupportedOperationException"))))

  test("a row group that does not decode fails the read, and nothing is read after it"):
    val bytes = exportFile(runs(25), rowsPerRowGroup = 10)
    val firstPageHeader = 4 until 36
    firstPageHeader.foreach(bytes(_) = 0xff.toByte)

    val batches = reader(bytes).readAll.toList

    assertEquals(batches.size, 1)
    assert(batches.head.left.exists(failure => failure.isInstanceOf[Unreadable] && !failure.retryable))

  test("the row groups before one that does not decode are still read"):
    val bytes = exportFile(runs(25), rowsPerRowGroup = 10)
    val firstPageHeader = 4 until 36
    firstPageHeader.foreach(bytes(_) = 0xff.toByte)

    val batches = reader(bytes).read(from = 10, count = 15).map(_.map(_.size)).toList

    assertEquals(batches, List(Right(10), Right(5)))
