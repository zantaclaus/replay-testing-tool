package replay.recording

import org.apache.parquet.schema.LogicalTypeAnnotation.{
  stringType,
  timestampType,
  TimeUnit,
  TimestampLogicalTypeAnnotation
}
import org.apache.parquet.schema.PrimitiveType.PrimitiveTypeName.{BINARY, INT64}
import org.apache.parquet.schema.Type.Repetition
import org.apache.parquet.schema.{MessageType, Type, Types}

import scala.jdk.CollectionConverters.*

/** The Parquet schema of the export: one row is one run. A column that `file` requires holds a value in every row; a
  * writer that declares it optional all the same, as many do with every column, is read too.
  */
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

  /** The read columns as `file` declares them. */
  private val declared: List[Type] = readColumns.flatMap(column(file, _))

  /** What is asked of a data file. Every column is asked for as optional, which fits a file whichever way it declares
    * it.
    */
  private[recording] val read: MessageType = new MessageType(
    file.getName,
    declared.map(column => Types.optional(column.asPrimitiveType.getPrimitiveTypeName).named(column.getName))*
  )

  /** Whether a data file holds every column the tool reads, as values the tool reads right. */
  private[recording] def isHeldBy(written: MessageType): Boolean =
    declared.forall(wanted => column(written, wanted.getName).exists(readsAs(_, wanted)))

  /** Of what a type says beyond the primitive type only the unit of a timestamp matters: binaries are read as the bytes
    * they are.
    */
  private def readsAs(written: Type, wanted: Type): Boolean =
    written.isPrimitive && !written.isRepetition(Repetition.REPEATED) &&
      written.asPrimitiveType.getPrimitiveTypeName == wanted.asPrimitiveType.getPrimitiveTypeName &&
      timeUnit(written) == timeUnit(wanted)

  private def column(schema: MessageType, name: String): Option[Type] =
    schema.getFields.asScala.find(_.getName == name)

  private def timeUnit(column: Type): Option[TimeUnit] =
    column.getLogicalTypeAnnotation match
      case timestamp: TimestampLogicalTypeAnnotation => Some(timestamp.getUnit)
      case _ => None
