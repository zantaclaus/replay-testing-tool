package replay.tool.supervisor

import replay.protocol.FromEngine

/** How far an attempt is, as its latest `Progress` said.
  *
  * @param runsTotal
  *   none until the replay JVM has counted the hour's runs
  */
final case class AttemptProgress(runsDone: Long, runsTotal: Option[Long]):

  /** The runs the replay JVM has not replayed yet. */
  def unread: Option[Long] = runsTotal.map(_ - runsDone)

object AttemptProgress:

  /** The frame writes a total that is not counted yet as zero. */
  def of(frame: FromEngine.Progress): AttemptProgress =
    AttemptProgress(frame.runsDone, Option.when(frame.runsTotal > 0)(frame.runsTotal))
