package replay.mockdata

import io.circe.Json
import io.circe.parser.parse
import io.circe.syntax.*
import replay.adapter.RecordedCalls
import replay.domain.CallName

/** Stands between a handler and the services it calls, and keeps every call with its answer in the order they were
  * made, as production's recorder does. One per run.
  *
  * @param answers
  *   what the service of a call answers a request
  */
private[mockdata] final class CallRecorder(answers: (CallName, Json) => Json, traceId: () => String)
    extends RecordedCalls:

  private val recorded = Vector.newBuilder[RecordedCall]

  def calls: Vector[RecordedCall] = recorded.result()

  def answer(service: String, operation: String, request: String): String =
    val call = CallName.parse(service, operation).get
    val asked = parse(request).toTry.get
    val response = answers(call, asked)
    recorded += RecordedCall(call, withSeededTraceId(asked), response)
    response.noSpaces

  // The handler draws a random trace id for each request. The recording has to be a function of the seed, so the
  // recorded request carries a seeded one in its place.
  private def withSeededTraceId(request: Json): Json = request.mapObject(_.add("traceId", traceId().asJson))
