package replay.tool.queue

/** The hours one pass of the reaper took from holders that stopped renewing.
  *
  * @param failed
  *   hours that had no attempt left
  */
final case class Reaped(requeued: Int, failed: Int)
