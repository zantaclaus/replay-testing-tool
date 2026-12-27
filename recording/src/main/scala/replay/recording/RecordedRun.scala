package replay.recording

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant

/** One run as the export holds it, undecoded. `input`, `calls` and `output` are the recorded bytes, absent when the
  * export has a null there. The arrays make equality one of identity; compare the fields. It prints as its size alone,
  * because a run is recorded values from end to end.
  */
final case class RecordedRun(
    runId: String,
    taskType: String,
    state: String,
    recordedAt: Instant,
    input: Option[Array[Byte]],
    calls: Option[Array[Byte]],
    output: Option[Array[Byte]]
):

  /** The size the speed test reports for this run, the same whichever source it was read from: UTF-8 length of the
    * strings, length of the binaries, 8 for the timestamp, 0 for a null.
    */
  def bytes: Long =
    val strings = List(runId, taskType, state).map(_.getBytes(UTF_8).length.toLong).sum
    val binaries = List(input, calls, output).flatten.map(_.length.toLong).sum
    strings + RecordedRun.TimestampBytes + binaries

  override def toString: String = s"RecordedRun($bytes bytes)"

object RecordedRun:
  private val TimestampBytes = 8L
