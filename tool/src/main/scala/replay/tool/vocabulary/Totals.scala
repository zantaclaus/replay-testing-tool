package replay.tool.vocabulary

import io.circe.syntax.*
import io.circe.{Codec, Decoder, Encoder}
import replay.domain.VerdictCounts

/** Runs per verdict as the API shows them: the counts, with their sum `runs` and the `errorShare` written out so that
  * no reader has to work them out.
  */
final case class Totals(counts: VerdictCounts)

object Totals:

  given Codec.AsObject[Totals] = Codec.AsObject.from(
    Decoder[VerdictCounts].map(Totals(_)),
    Encoder.AsObject.instance: totals =>
      totals.counts.asJsonObject
        .add("runs", totals.counts.runs.asJson)
        .add("errorShare", totals.counts.errorShare.asJson)
  )
