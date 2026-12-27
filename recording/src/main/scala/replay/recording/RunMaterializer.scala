package replay.recording

import org.apache.parquet.io.api.{Binary, Converter, GroupConverter, PrimitiveConverter, RecordMaterializer}

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant

/** Makes a `RecordedRun` of each row the Parquet reader assembles from the columns of `ExportSchema.read`. A row with a
  * null where every run has a value is refused: a run without its id could not be found again.
  */
private[recording] final class RunMaterializer extends RecordMaterializer[RecordedRun]:
  import RunMaterializer.*

  private val runId, taskType, state = new Text
  private val recordedAt = new Millis
  private val input, calls, output = new Bytes

  private val row = new GroupConverter:
    private val inColumnOrder = Vector(runId, taskType, state, recordedAt, input, calls, output)
    def getConverter(column: Int): Converter = inColumnOrder(column)
    // A null calls no converter, so a value of the row before would stay.
    def start(): Unit = inColumnOrder.foreach(_.value = None)
    def end(): Unit = ()

  def getRootConverter: GroupConverter = row

  def getCurrentRecord: RecordedRun =
    RecordedRun(
      runId.required,
      taskType.required,
      state.required,
      Instant.ofEpochMilli(recordedAt.required),
      input.value,
      calls.value,
      output.value
    )

private object RunMaterializer:

  sealed abstract class Column[A] extends PrimitiveConverter:
    var value = Option.empty[A]
    def required: A = value.getOrElse(throw new BrokenContract.NullInRequiredColumn)

  final class Text extends Column[String]:
    override def addBinary(text: Binary): Unit = value = Some(new String(text.getBytes, UTF_8))

  final class Millis extends Column[Long]:
    override def addLong(millis: Long): Unit = value = Some(millis)

  final class Bytes extends Column[Array[Byte]]:
    override def addBinary(bytes: Binary): Unit = value = Some(bytes.getBytes)
