package replay.tool.queue

import java.util.UUID

/** An attempt as stored. An attempt in flight has no cause. */
final case class AttemptRow(number: Int, instance: UUID, cause: Option[String], failure: Option[String])
