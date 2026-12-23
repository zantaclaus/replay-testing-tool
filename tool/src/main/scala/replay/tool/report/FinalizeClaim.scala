package replay.tool.report

import java.util.UUID

/** One attempt of one instance at building the report of a replay. The attempt number is what fences its writes.
  *
  * @param stopped
  *   the replay was stopped; it gets its report and stays `stopped`
  */
private[report] final case class FinalizeClaim(
    replay: UUID,
    attempt: Int,
    handler: String,
    imageDigest: String,
    coverage: Boolean,
    stopped: Boolean
)
