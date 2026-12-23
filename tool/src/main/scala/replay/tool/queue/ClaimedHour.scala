package replay.tool.queue

import replay.protocol.AttemptId

/** An hour this instance has just claimed.
  *
  * @param solo
  *   an earlier attempt lost its replay JVM, so the hour must be the only one in the replay JVM
  */
final case class ClaimedHour(attempt: AttemptId, solo: Boolean)
