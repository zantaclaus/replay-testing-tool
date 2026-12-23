package replay.tool.report

import io.circe.syntax.*
import io.circe.{Codec, Encoder}

/** The report's judgement of whether the replay is good enough to trust the new code: ready only when every check
  * passed.
  */
final case class SignOff(checks: List[SignOffCheck]):
  def ready: Boolean = checks.forall(_.passed)

object SignOff:

  private val fields: Codec.AsObject[SignOff] = Codec.AsObject.derived

  given Codec.AsObject[SignOff] = Codec.AsObject.from(
    fields,
    Encoder.AsObject.instance(signOff => fields.encodeObject(signOff).add("ready", signOff.ready.asJson))
  )
