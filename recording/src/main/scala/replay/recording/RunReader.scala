package replay.recording

import org.apache.parquet.ParquetReadOptions
import org.apache.parquet.conf.PlainParquetConfiguration
import org.apache.parquet.hadoop.ParquetFileReader
import org.apache.parquet.io.ColumnIOFactory
import replay.domain.Position

import scala.jdk.CollectionConverters.*

/** Reads the runs of one data file in small batches, one row group after another. Of each row group only the columns of
  * `ExportSchema.readColumns` are fetched, and only one row group is held at a time. For one thread at a time.
  */
final class RunReader private (parquet: ParquetFileReader, file: Int) extends AutoCloseable:

  private val columns = new ColumnIOFactory().getColumnIO(ExportSchema.read, parquet.getFileMetaData.getSchema)

  /** The row count of each row group, in file order. */
  val rowGroups: Vector[Long] = parquet.getRowGroups.asScala.map(_.getRowCount).toVector

  def rows: Long = rowGroups.sum

  /** The `count` runs that start at row `from`, in batches of up to `BatchRuns`, each decoded when the iterator reaches
    * it, so whoever takes the batches works while the rest of the row group is still to decode. A row group is fetched
    * when its first batch is reached, and not at all when the runs do not touch it. The iterator ends after the first
    * failure.
    */
  def read(from: Long, count: Long): Iterator[Either[ExportFailure, Vector[PositionedRun]]] =
    var failed = false
    RowSlice.cut(rowGroups, from, count).iterator.flatMap(batches).takeWhile(_ => !failed).map { decode =>
      val batch = ExportFailure.catching(decode())
      failed = batch.isLeft
      batch
    }

  def readAll: Iterator[Either[ExportFailure, Vector[PositionedRun]]] = read(0, rows)

  def close(): Unit = parquet.close()

  /** What decodes each batch of a slice, in row order. Nothing is fetched before the first one is called. */
  private def batches(slice: RowSlice): Iterator[() => Vector[PositionedRun]] =
    lazy val records =
      val fromRowGroupStart = columns.getRecordReader(parquet.readRowGroup(slice.rowGroup), new RunMaterializer)
      Iterator.range(0L, slice.skip).foreach(_ => fromRowGroupStart.read())
      fromRowGroupStart
    Iterator
      .range(0L, slice.rows, RunReader.BatchRuns.toLong)
      .map: first =>
        () =>
          Vector.tabulate((slice.rows - first).min(RunReader.BatchRuns).toInt): row =>
            PositionedRun(Position(file, slice.firstRow + first + row), records.read())

object RunReader:

  /** Small enough that the first runs of a row group are replayed while the rest are decoded. */
  val BatchRuns = 128

  /** A reader over a whole data file held in memory, decoded the same way as one read from the bucket. */
  def inMemory(file: DataFile, bytes: Array[Byte]): Either[ExportFailure, RunReader] =
    open(ByteRanges.of(bytes), file.index)

  /** Reads the footer. A file whose columns are not those of the export schema is unreadable. */
  private[recording] def open(ranges: ByteRanges, file: Int): Either[ExportFailure, RunReader] =
    ExportFailure.catching:
      val parquet = ParquetFileReader.open(RangedStream.inputFile(ranges), options)
      try
        if !ExportSchema.isHeldBy(parquet.getFileMetaData.getSchema) then
          throw new BrokenContract.ColumnMissingOrOfAnotherType
        parquet.setRequestedSchema(ExportSchema.read)
        new RunReader(parquet, file)
      catch
        case thrown: Throwable =>
          parquet.close()
          throw thrown

  private def options =
    ParquetReadOptions.builder(new PlainParquetConfiguration).withCodecFactory(ZstdCodec).build()
