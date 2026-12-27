package replay.engine.calls

import io.circe.{Decoder, Json}
import replay.domain.CallName

/** One call production made in a run. It prints without its request and response, which are recorded values. */
private[engine] final case class RecordedCall(name: CallName, request: Json, response: Json):
  override def toString: String = s"RecordedCall(${name.text})"

private[engine] object RecordedCall:

  /** A call as the export's `calls` column holds it, before anything is known of its names. It prints as nothing but
    * its class: a name that is not one may be a recorded value too.
    */
  final case class Written(service: String, operation: String, request: Json, response: Json) derives Decoder:

    /** None when the service or the operation is not shaped like a name: the call could never be asked for, and its
      * name could not be shown.
      */
    def named: Option[RecordedCall] = CallName.parse(service, operation).map(RecordedCall(_, request, response))

    override def toString: String = "Written(not shown)"
