package replay.tool.queue

import java.util.UUID

/** An hour's place in the queue, as stored. */
final case class HourRow(
    status: String,
    failure: Option[String],
    holder: Option[UUID],
    attempt: Int,
    failedAttempts: Int,
    solo: Boolean
)
