package replay.tool.supervisor

/** How far an attempt is, as its latest `Progress` said. */
final case class AttemptProgress(runsDone: Long, runsTotal: Long)
