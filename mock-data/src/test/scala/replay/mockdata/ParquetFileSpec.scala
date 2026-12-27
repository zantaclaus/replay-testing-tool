package replay.mockdata

import munit.FunSuite
import org.apache.parquet.hadoop.ParquetFileReader
import org.apache.parquet.hadoop.metadata.{ColumnChunkMetaData, CompressionCodecName}
import org.apache.parquet.io.LocalInputFile
import replay.mockdata.Fixtures.*
import replay.recording.{DataFile, ExportSchema, RunReader}

import java.nio.charset.StandardCharsets.ISO_8859_1
import java.nio.file.Files
import scala.jdk.CollectionConverters.*
import scala.util.Using

class ParquetFileSpec extends FunSuite:

  private val rows = runsOf(afternoon).map(_.row).take(250)
  private val file = ParquetFile.bytes(rows, rowsPerRowGroup = 100)

  private def reader(bytes: Array[Byte]): RunReader =
    RunReader
      .inMemory(new DataFile(index = 0, key = "part-00000.parquet", size = bytes.length.toLong, eTag = "any"), bytes)
      .toOption
      .get

  private def columnChunks(bytes: Array[Byte]): List[ColumnChunkMetaData] =
    val path = Files.createTempFile("export", ".parquet")
    try
      Files.write(path, bytes)
      Using.resource(ParquetFileReader.open(new LocalInputFile(path))): parquet =>
        parquet.getRowGroups.asScala.toList.flatMap(_.getColumns.asScala)
    finally Files.delete(path)

  private val hiddenColumns =
    ExportSchema.personalColumns ++ List(ExportSchema.Input, ExportSchema.Calls, ExportSchema.Output)

  test("the tool's reader reads the runs back as they were written, in order"):
    val read = reader(file).readAll.flatMap(_.toOption.get).map(found => shown(found.run)).toList

    assertEquals(read, rows.map(row => shown(row.run)).toList)

  test("a file is cut into row groups of the size asked for"):
    assertEquals(reader(file).rowGroups, Vector(100L, 100L, 50L))

  test("every column is compressed with ZSTD"):
    assertEquals(columnChunks(file).map(_.getCodec).distinct, List(CompressionCodecName.ZSTD))

  test("the personal columns and the payloads have no statistics, and the columns the tool lists by have"):
    val (hidden, shown) = columnChunks(file).partition(chunk => hiddenColumns.contains(chunk.getPath.toDotString))

    assertEquals(hidden.map(_.getPath.toDotString).distinct, hiddenColumns)
    assert(hidden.forall(!_.getStatistics.hasNonNullValue))
    assert(shown.forall(_.getStatistics.hasNonNullValue))

  test("what a reader fetches to open a file, all that follows the column data, holds no personal value"):
    val columnDataEnds = columnChunks(file).map(chunk => chunk.getStartingPos + chunk.getTotalSize).max.toInt
    val footer = new String(file.drop(columnDataEnds), ISO_8859_1)
    val smallestRunId = rows.map(_.run.runId).min

    assert(footer.contains(smallestRunId), "the footer holds the statistics of the other columns as plain text")
    assert(!footer.contains(Canary.Marker))
    assert(!footer.contains("ORD-"))

  test("the same seed and hour give the same file, byte for byte"):
    val again = ParquetFile.bytes(runsOf(afternoon).map(_.row).take(250), rowsPerRowGroup = 100)

    assert(java.util.Arrays.equals(file, again))

  test("another seed gives another file"):
    val other = ParquetFile.bytes(runsOf(afternoon, seed = 43).map(_.row).take(250), rowsPerRowGroup = 100)

    assert(!java.util.Arrays.equals(file, other))
