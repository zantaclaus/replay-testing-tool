package replay.mockdata

import io.circe.syntax.*
import io.circe.{Encoder, Json}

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

  /** `state` is a value of a handler's state enum, which its codec writes as a JSON string. */
  def of[S: Encoder](taskType: String, state: S, input: Json, calls: Vector[RecordedCall], output: Json): Recording =
    Recording(
      taskType,
      state.asJson.asString.get,
      Some(input.noSpaces),
      Some(calls.asJson.noSpaces),
      Some(output.noSpaces)
    )
