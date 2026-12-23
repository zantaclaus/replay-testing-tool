package replay.tool.report

import replay.domain.{Position, Reason}

/** A stored non-Match run without its differences: what the search for examples reads of each row. */
private[report] final case class StoredRun(position: Position, runId: String, reason: Reason)
