package replay.recording

import org.apache.parquet.example.data.Group
import org.apache.parquet.example.data.simple.SimpleGroupFactory
import org.apache.parquet.hadoop.example.ExampleParquetWriter
import org.apache.parquet.hadoop.metadata.CompressionCodecName
import org.apache.parquet.io.LocalOutputFile
import org.apache.parquet.io.api.Binary
import org.apache.parquet.schema.MessageType
import replay.domain.Position
import replay.recording.ExportSchema.*

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.time.Instant
import scala.util.{Random, Using}

object Fixtures:

  /** What every personal and free-text field of a fixture file carries. */
  val Canary = "CANARY-7f3a"

  def json(text: String): Option[Array[Byte]] = Some(text.getBytes(UTF_8))

  /** A run whose input and output hold enough bytes that compress badly for column data to outweigh a file's footer. */
  def run(number: Int): RecordedRun =
    val payload = new Random(number).alphanumeric.take(300).mkString
    RecordedRun(
      runId = s"run-$number",
      taskType = "allocate-order",
      state = "ALLOCATED",
      recordedAt = Instant.parse("2026-12-01T02:00:00Z").plusMillis(number),
      input = json(s"""{"order":$number,"payload":"$payload"}"""),
      calls = json(s"""[{"service":"inventory","operation":"lookup","request":{"line":$number},"response":{}}]"""),
      output = json(s"""{"state":"ALLOCATED","order":$number,"payload":"$payload"}""")
    )

  def runs(count: Int): Vector[RecordedRun] = Vector.tabulate(count)(run)

  /** A run as text, because a run holds arrays and arrays are equal only to themselves. */
  def shown(run: RecordedRun): String =
    def text(bytes: Option[Array[Byte]]) = bytes.map(new String(_, UTF_8))
    s"${run.runId} ${run.taskType} ${run.state} ${run.recordedAt} ${text(run.input)} ${text(run.calls)} ${text(run.output)}"

  def shownRuns(batches: Iterator[Either[ExportFailure, Vector[PositionedRun]]]): List[(Position, String)] =
    batches.flatMap(_.orFail).map(found => (found.position, shown(found.run))).toList

  extension [A](result: Either[ExportFailure, A])
    def orFail: A =
      result.fold(failure => throw new AssertionError(s"the export could not be read: $failure"), identity)

  /** An export file of `runs`, cut into row groups of `rowsPerRowGroup`. */
  def exportFile(
      runs: Seq[RecordedRun],
      rowsPerRowGroup: Int,
      codec: CompressionCodecName = CompressionCodecName.ZSTD
  ): Array[Byte] =
    parquetFile(ExportSchema.file, rowsPerRowGroup, codec)(rowsOf(runs))

  /** The runs as rows of a file, each made by `row`.
    *
    * @param leftOut
    *   a column that is null in every one of them
    */
  def rowsOf(runs: Seq[RecordedRun], leftOut: Option[String] = None)(row: () => Group): Seq[Group] =
    runs.map: run =>
      val strings = List(
        RunId -> run.runId,
        TaskType -> run.taskType,
        State -> run.state,
        MemberId -> s"$Canary-id-${run.runId}",
        MemberName -> s"$Canary name of ${run.runId}",
        MemberEmail -> s"${run.runId}@$Canary.example",
        Note -> s"$Canary a note about ${run.runId} that is as long as free text tends to be"
      )
      val binaries =
        for
          (column, recorded) <- List(Input -> run.input, Calls -> run.calls, Output -> run.output)
          bytes <- recorded
        yield column -> Binary.fromConstantByteArray(bytes)
      val written = row()
      for (column, text) <- strings if !leftOut.contains(column) do written.append(column, text)
      if !leftOut.contains(RecordedAt) then
        val _ = written.append(RecordedAt, run.recordedAt.toEpochMilli)
      for (column, bytes) <- binaries if !leftOut.contains(column) do written.append(column, bytes)
      written

  def parquetFile(schema: MessageType, rowsPerRowGroup: Int, codec: CompressionCodecName = CompressionCodecName.ZSTD)(
      rows: (() => Group) => Seq[Group]
  ): Array[Byte] =
    val path = Files.createTempFile("export", ".parquet")
    try
      Files.delete(path)
      val writer = ExampleParquetWriter
        .builder(new LocalOutputFile(path))
        .withType(schema)
        .withCompressionCodec(codec)
        .withRowGroupRowCountLimit(rowsPerRowGroup)
      personalColumns.foreach(writer.withStatisticsEnabled(_, false))
      val groups = new SimpleGroupFactory(schema)
      Using.resource(writer.build())(open => rows(() => groups.newGroup()).foreach(open.write))
      Files.readAllBytes(path)
    finally
      val _ = Files.deleteIfExists(path)
