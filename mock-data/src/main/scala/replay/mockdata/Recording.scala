package replay.mockdata

import io.circe.syntax.*
import io.circe.Json

/** What production recorded of one run. A payload is absent when the export has a null there. */
private[mockdata] final case class Recording(
    taskType: String,
    state: String,
    input: Option[String],
    calls: Option[String],
    output: Option[String]
):

  def without(column: PayloadColumn): Recording = column match
    case PayloadColumn.Input => copy(input = None)
    case PayloadColumn.Calls => copy(calls = None)
    case PayloadColumn.Output => copy(output = None)

private[mockdata] object Recording:

  /** A whole run. The recorded state is the one its output names. */
  def of(taskType: String, input: Json, calls: Vector[RecordedCall], output: Json): Recording =
    Recording(
      taskType,
      output.hcursor.get[String]("state").toTry.get,
      Some(input.noSpaces),
      Some(calls.asJson.noSpaces),
      Some(output.noSpaces)
    )
