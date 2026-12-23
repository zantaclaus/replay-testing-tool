package replay.engine.calls

import io.circe.{Decoder, Json}
import replay.domain.CallName

/** One call production made in a run, as the export's `calls` column holds it. */
private[engine] final case class RecordedCall(name: CallName, request: Json, response: Json)

private[engine] object RecordedCall:

  // A call whose service or operation is not shaped like a name does not decode: it could never be asked for, and its
  // name could not be shown.
  given Decoder[RecordedCall] =
    Decoder
      .forProduct4("service", "operation", "request", "response")(
        (service: String, operation: String, request: Json, response: Json) =>
          CallName.parse(service, operation).map(RecordedCall(_, request, response))
      )
      .emap(_.toRight("not a call name"))
