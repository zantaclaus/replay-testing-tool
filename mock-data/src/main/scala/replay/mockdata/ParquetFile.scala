package replay.mockdata

import org.apache.parquet.example.data.Group
import org.apache.parquet.example.data.simple.SimpleGroupFactory
import org.apache.parquet.hadoop.example.ExampleParquetWriter
import org.apache.parquet.hadoop.metadata.CompressionCodecName
import org.apache.parquet.io.api.Binary
import org.apache.parquet.io.{OutputFile, PositionOutputStream}
import replay.recording.ExportSchema
import replay.recording.ExportSchema.*

import java.io.ByteArrayOutputStream
import scala.util.Using

/** Writes rows as one Parquet file of the export, held in memory: a file is small, an hour may not be. */
private[mockdata] object ParquetFile:

  /** A footer holds the smallest and largest value of a column, and every reader fetches the footer. None of these
    * columns may show a value there: the personal ones, and the payloads, which hold personal fields too.
    */
  private val withoutStatistics = ExportSchema.personalColumns ++ PayloadColumn.values.map(_.name)

  private val groups = new SimpleGroupFactory(ExportSchema.file)

  def bytes(rows: Seq[ExportRow], rowsPerRowGroup: Int): Array[Byte] =
    val file = new InMemory
    val writer = ExampleParquetWriter
      .builder(file)
      .withType(ExportSchema.file)
      .withCompressionCodec(CompressionCodecName.ZSTD)
      .withRowGroupRowCountLimit(rowsPerRowGroup)
    withoutStatistics.foreach(writer.withStatisticsEnabled(_, false))
    Using.resource(writer.build())(open => rows.foreach(row => open.write(group(row))))
    file.content.toByteArray

  private def group(row: ExportRow): Group =
    val run = row.run
    val written = groups
      .newGroup()
      .append(RunId, run.runId)
      .append(TaskType, run.taskType)
      .append(State, run.state)
      .append(RecordedAt, run.recordedAt.toEpochMilli)
      .append(MemberId, row.person.memberId)
      .append(MemberName, row.person.name)
      .append(MemberEmail, row.person.email)
      .append(Note, row.note)
    for
      (column, recorded) <- List(Input -> run.input, Calls -> run.calls, Output -> run.output)
      bytes <- recorded
    do written.append(column, Binary.fromConstantByteArray(bytes))
    written

  private final class InMemory extends OutputFile:
    val content = new ByteArrayOutputStream

    def create(blockSizeHint: Long): PositionOutputStream = new PositionOutputStream:
      def getPos: Long = content.size.toLong
      def write(byte: Int): Unit = content.write(byte)
      override def write(bytes: Array[Byte], offset: Int, length: Int): Unit = content.write(bytes, offset, length)

    def createOrOverwrite(blockSizeHint: Long): PositionOutputStream = create(blockSizeHint)
    def supportsBlockSize: Boolean = false
    def defaultBlockSize: Long = 0
