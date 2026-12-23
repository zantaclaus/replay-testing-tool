package replay.recording

import org.apache.parquet.schema.LogicalTypeAnnotation.{stringType, timestampType, TimeUnit}
import org.apache.parquet.schema.PrimitiveType.PrimitiveTypeName.{BINARY, INT64}
import org.apache.parquet.schema.{MessageType, Types}

/** The Parquet schema of the export: one row is one run. Whoever writes the export writes with `file`. */
object ExportSchema:

  val RunId = "run_id"
  val TaskType = "task_type"
  val State = "state"
  val RecordedAt = "recorded_at"
  val MemberId = "member_id"
  val MemberName = "member_name"
  val MemberEmail = "member_email"
  val Note = "note"
  val Input = "input"
  val Calls = "calls"
  val Output = "output"

  val file: MessageType = new MessageType(
    "run",
    Types.required(BINARY).as(stringType()).named(RunId),
    Types.required(BINARY).as(stringType()).named(TaskType),
    Types.required(BINARY).as(stringType()).named(State),
    Types.required(INT64).as(timestampType(true, TimeUnit.MILLIS)).named(RecordedAt),
    Types.optional(BINARY).as(stringType()).named(MemberId),
    Types.optional(BINARY).as(stringType()).named(MemberName),
    Types.optional(BINARY).as(stringType()).named(MemberEmail),
    Types.optional(BINARY).as(stringType()).named(Note),
    Types.optional(BINARY).named(Input),
    Types.optional(BINARY).named(Calls),
    Types.optional(BINARY).named(Output)
  )

  /** The columns the tool reads, in this order. The personal and free-text columns are not among them, so their column
    * data is never fetched.
    */
  val readColumns: List[String] = List(RunId, TaskType, State, RecordedAt, Input, Calls, Output)

  /** The personal and free-text columns. Whoever writes the export turns statistics off for these: a column's smallest
    * and largest value would otherwise sit in the file's footer, which every reader fetches.
    */
  val personalColumns: List[String] = List(MemberId, MemberName, MemberEmail, Note)

  private[recording] val read: MessageType = new MessageType(file.getName, readColumns.map(file.getType)*)
