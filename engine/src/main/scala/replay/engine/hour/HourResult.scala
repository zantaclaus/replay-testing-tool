package replay.engine.hour

import replay.domain.{NonMatchRun, Position, Reason, RuleHits, VerdictCounts}
import replay.engine.verdict.RunResult
import replay.protocol.HourGroup
import replay.recording.PositionedRun

import scala.collection.mutable

/** What an hour's runs add up to. Everything here is a sum or a "first by position", so the order in which the lanes
  * finish runs does not show. Not thread-safe: the hour in flight guards it.
  */
private[engine] final class HourResult(maxNonMatchRuns: Int):

  private var verdicts = VerdictCounts.none
  private var hits = RuleHits.none
  private val byReason = mutable.HashMap.empty[Reason, HourGroup]
  // The run kept latest in the hour is on top, ready to make room for an earlier one.
  private val kept = mutable.PriorityQueue.empty[NonMatchRun](using Ordering.by(_.position))

  def add(run: PositionedRun, result: RunResult): Unit =
    if result.applied.nonEmpty then hits += RuleHits.oneRun(result.applied)
    result.reason match
      case None => verdicts += VerdictCounts.oneMatch
      case Some(reason) =>
        verdicts += VerdictCounts.oneRun(reason)
        val _ = byReason.updateWith(reason):
          case None => Some(HourGroup(reason, runs = 1, first = run.position))
          case Some(group) =>
            Some(group.copy(runs = group.runs + 1, first = Ordering[Position].min(group.first, run.position)))
        kept.enqueue(NonMatchRun(run.position, run.run.runId, reason, result.differences))
        if kept.size > maxNonMatchRuns then
          val _ = kept.dequeue()

  def counts: VerdictCounts = verdicts

  def ruleHits: RuleHits = hits

  /** The groups in the order of their first run. Past the cap the smallest count into one group per reason kind; of
    * groups of one size the later ones are the smaller, which does not depend on the lanes either.
    */
  def groups: List[HourGroup] =
    val (shown, rest) =
      byReason.values.toList.sortBy(group => (-group.runs, group.first)).splitAt(HourResult.MaxGroups)
    val others = rest
      .groupBy(_.reason.kind)
      .map((kind, groups) => HourGroup(Reason.other(kind), groups.map(_.runs).sum, groups.map(_.first).min))
    shown.sortBy(_.first) ++ others.toList.sortBy(_.first)

  /** The first non-Match runs of the hour, in position order. */
  def nonMatchRuns: List[NonMatchRun] = kept.toList.sortBy(_.position)

private[engine] object HourResult:
  val MaxGroups = 500
