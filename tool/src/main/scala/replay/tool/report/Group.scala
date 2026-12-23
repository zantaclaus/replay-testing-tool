package replay.tool.report

import io.circe.syntax.*
import io.circe.{Codec, Encoder}
import replay.domain.{Differences, Hour, Reason, Verdict}

/** The runs of a replay that share a reason, and with it a verdict.
  *
  * @param share
  *   of all runs of the replay
  * @param examples
  *   the first runs of the group, in hour and position order
  * @param differences
  *   of the first example; none when its reason is not about differences
  */
final case class Group(
    reason: Reason,
    runs: Long,
    share: Double,
    firstHour: Hour,
    lastHour: Hour,
    examples: List[ExampleRun],
    differences: Option[Differences]
):
  def verdict: Verdict = reason.verdict

object Group:

  private val fields: Codec.AsObject[Group] = Codec.AsObject.derived

  /** The verdict is written out for readers, and on reading it is taken from the reason, which decides it. */
  given Codec.AsObject[Group] = Codec.AsObject.from(
    fields,
    Encoder.AsObject.instance(group => fields.encodeObject(group).add("verdict", group.verdict.asJson))
  )
