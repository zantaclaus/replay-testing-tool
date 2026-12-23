package replay.tool.report

import replay.domain.{Hour, Reason}

/** The runs of a replay that share a reason, summed over its hours. */
private[report] final case class GroupRuns(reason: Reason, runs: Long, firstHour: Hour, lastHour: Hour):

  def +(other: GroupRuns): GroupRuns = copy(
    runs = runs + other.runs,
    firstHour = Ordering[Hour].min(firstHour, other.firstHour),
    lastHour = Ordering[Hour].max(lastHour, other.lastHour)
  )

  def spans(hour: Hour): Boolean = Ordering[Hour].lteq(firstHour, hour) && Ordering[Hour].lteq(hour, lastHour)

private[report] object GroupRuns:

  /** The order of a report: by run count, largest first, then by reason. The query that sums the groups sorts the same
    * way.
    */
  val largestFirst: Ordering[GroupRuns] =
    Ordering.by(group => (-group.runs, group.reason.kind.word, group.reason.detail))
