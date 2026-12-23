package replay.engine.calls

import replay.domain.Difference

/** What a run's calls came to.
  *
  * @param differences
  *   where the requests asked differ from the recorded ones that answered them, and a `missing` for each recorded call
  *   never asked for
  */
private[engine] final case class CallsOutcome(failure: Option[CallFailure], differences: List[Difference])
