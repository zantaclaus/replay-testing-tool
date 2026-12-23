package replay.mockdata

import io.circe.{Encoder, Json}
import replay.domain.CallName

/** One call a handler made in a run, with the answer it got. */
private[mockdata] final case class RecordedCall(call: CallName, request: Json, response: Json)

private[mockdata] object RecordedCall:

  given Encoder[RecordedCall] = Encoder.forProduct4("service", "operation", "request", "response"): recorded =>
    (recorded.call.service, recorded.call.operation, recorded.request, recorded.response)
