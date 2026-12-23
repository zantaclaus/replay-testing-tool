package replay.tool.report

import replay.domain.{Reason, ReasonKind}

/** The groups a report shows, taken one at a time from the largest down so that a replay with any number of distinct
  * reasons is held in bounded memory. The first `limit` are kept as they are. The rest are counted into one `other`
  * group per reason kind, so the groups of a report always sum to its runs that are not a Match.
  */
private[report] final case class ReportGroups private (
    limit: Int,
    kept: Vector[GroupRuns],
    rest: Map[ReasonKind, GroupRuns]
):

  /** @param next the largest group not yet added */
  def add(next: GroupRuns): ReportGroups =
    if kept.sizeIs < limit then copy(kept = kept :+ next)
    else
      val kind = next.reason.kind
      val other = next.copy(reason = Reason.other(kind))
      copy(rest = rest.updatedWith(kind)(counted => Some(counted.fold(other)(_ + other))))

  /** In report order. An hour that had too many groups already counted some runs as `other`; those are the same group.
    */
  def largestFirst: List[GroupRuns] =
    (kept ++ rest.values).groupMapReduce(_.reason)(identity)(_ + _).values.toList.sorted(GroupRuns.largestFirst)

private[report] object ReportGroups:

  /** A report holds at most this many groups, and one `other` per reason kind for what is left. */
  val MaxGroups = 200

  def upTo(limit: Int): ReportGroups = ReportGroups(limit, Vector.empty, Map.empty)
