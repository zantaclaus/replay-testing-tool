package replay.recording

import org.apache.parquet.io.api.{Binary, Converter, GroupConverter, PrimitiveConverter, RecordMaterializer}

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant

/** Makes a `RecordedRun` of each row the Parquet reader assembles from the columns of `ExportSchema.read`. */
private[recording] final class RunMaterializer extends RecordMaterializer[RecordedRun]:
  import RunMaterializer.*

  private val runId, taskType, state = new Text
  private val recordedAt = new Millis
  private val input, calls, output = new Bytes

  private val row = new GroupConverter:
    private val inColumnOrder = Vector(runId, taskType, state, recordedAt, input, calls, output)
    def getConverter(column: Int): Converter = inColumnOrder(column)
    // A null calls no converter, so a value of the row before would stay.
    def start(): Unit = List(input, calls, output).foreach(_.value = None)
    def end(): Unit = ()

  def getRootConverter: GroupConverter = row

  def getCurrentRecord: RecordedRun =
    RecordedRun(
      runId.value,
      taskType.value,
      state.value,
      Instant.ofEpochMilli(recordedAt.value),
      input.value,
      calls.value,
      output.value
    )

private object RunMaterializer:

  final class Text extends PrimitiveConverter:
    var value = ""
    override def addBinary(text: Binary): Unit = value = new String(text.getBytes, UTF_8)

  final class Millis extends PrimitiveConverter:
    var value = 0L
    override def addLong(millis: Long): Unit = value = millis

  final class Bytes extends PrimitiveConverter:
    var value = Option.empty[Array[Byte]]
    override def addBinary(bytes: Binary): Unit = value = Some(bytes.getBytes)
