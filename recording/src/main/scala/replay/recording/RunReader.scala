package replay.recording

import org.apache.parquet.ParquetReadOptions
import org.apache.parquet.conf.PlainParquetConfiguration
import org.apache.parquet.hadoop.ParquetFileReader
import org.apache.parquet.io.ColumnIOFactory
import replay.domain.Position

import scala.jdk.CollectionConverters.*

/** Reads the runs of one data file, one row group at a time. Of each row group only the columns of
  * `ExportSchema.readColumns` are fetched, and only one row group is held at a time. For one thread at a time.
  */
final class RunReader private (parquet: ParquetFileReader, file: Int) extends AutoCloseable:

  private val columns = new ColumnIOFactory().getColumnIO(ExportSchema.read, parquet.getFileMetaData.getSchema)

  /** The row count of each row group, in file order. */
  val rowGroups: Vector[Long] = parquet.getRowGroups.asScala.map(_.getRowCount).toVector

  def rows: Long = rowGroups.sum

  /** The `count` runs that start at row `from`, one batch per row group they touch, each fetched when the iterator
    * reaches it. A row group they do not touch is not fetched. The iterator ends after the first failure.
    */
  def read(from: Long, count: Long): Iterator[Either[ExportFailure, Vector[PositionedRun]]] =
    var failed = false
    RowSlice.cut(rowGroups, from, count).iterator.takeWhile(_ => !failed).map { slice =>
      val batch = ExportFailure.catching(runs(slice))
      failed = batch.isLeft
      batch
    }

  def readAll: Iterator[Either[ExportFailure, Vector[PositionedRun]]] = read(0, rows)

  def close(): Unit = parquet.close()

  private def runs(slice: RowSlice): Vector[PositionedRun] =
    val records = columns.getRecordReader(parquet.readRowGroup(slice.rowGroup), new RunMaterializer)
    Iterator.range(0L, slice.skip).foreach(_ => records.read())
    Iterator
      .range(0L, slice.rows)
      .map(row => PositionedRun(Position(file, slice.firstRow + row), records.read()))
      .toVector

object RunReader:

  /** A reader over a whole data file held in memory, decoded the same way as one read from the bucket. */
  def inMemory(file: DataFile, bytes: Array[Byte]): Either[ExportFailure, RunReader] =
    open(ByteRanges.of(bytes), file.index)

  /** Reads the footer. A file whose columns are not those of the export schema is unreadable. */
  private[recording] def open(ranges: ByteRanges, file: Int): Either[ExportFailure, RunReader] =
    ExportFailure.catching:
      val parquet = ParquetFileReader.open(RangedStream.inputFile(ranges), options)
      try
        parquet.getFileMetaData.getSchema.checkContains(ExportSchema.read)
        parquet.setRequestedSchema(ExportSchema.read)
        new RunReader(parquet, file)
      catch
        case thrown: Throwable =>
          parquet.close()
          throw thrown

  private def options =
    ParquetReadOptions.builder(new PlainParquetConfiguration).withCodecFactory(ZstdCodec).build()
