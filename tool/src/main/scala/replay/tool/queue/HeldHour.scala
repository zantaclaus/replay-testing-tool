package replay.tool.queue

import replay.protocol.AttemptId

/** An attempt this instance has in flight, and how far its replay JVM has got with it.
  *
  * @param runsTotal
  *   none until the replay JVM has counted the hour's runs
  */
final case class HeldHour(attempt: AttemptId, runsDone: Long, runsTotal: Option[Long])
