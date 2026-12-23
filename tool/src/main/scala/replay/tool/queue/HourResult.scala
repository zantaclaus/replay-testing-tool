package replay.tool.queue

import replay.domain.{NonMatchRun, RuleHits, VerdictCounts}
import replay.protocol.HourGroup

/** What replaying an hour gave, as the replay JVM sent it.
  *
  * @param groups
  *   in the order sent, which is the order they are stored in
  * @param nonMatchRuns
  *   the kept ones; `counts` has all of them
  */
final case class HourResult(
    counts: VerdictCounts,
    groups: List[HourGroup],
    nonMatchRuns: List[NonMatchRun],
    ruleHits: RuleHits,
    coverage: HourCoverage
)
