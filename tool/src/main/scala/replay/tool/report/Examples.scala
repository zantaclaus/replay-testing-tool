package replay.tool.report

import replay.domain.{Hour, Reason}

/** The example runs of each group, filled from the stored non-Match runs as they are read in hour and position order.
  *
  * A group is full when it has `perGroup` examples, or all its runs when it has fewer. A group can stay short for good:
  * an hour stores only its first non-Match runs and counts the rest.
  */
private[report] final case class Examples private (perGroup: Int, groups: Map[Reason, Examples.OfGroup]):

  /** Whether reading the stored runs of this hour can still add an example. */
  def wants(hour: Hour): Boolean = groups.valuesIterator.exists(of => !isFull(of) && of.group.spans(hour))

  def add(hour: Hour, run: StoredRun): Examples =
    val reason = if groups.contains(run.reason) then run.reason else Reason.other(run.reason.kind)
    groups.get(reason).filterNot(isFull) match
      case Some(of) => copy(groups = groups.updated(reason, of.add(hour, run)))
      case None => this

  def of(group: GroupRuns): List[ExampleRun] = groups(group.reason).runs.toList

  /** The first example of a group, the run whose differences the report shows; none for a group without examples. */
  def firstOf(group: GroupRuns): Option[RunPlace] = groups(group.reason).first

  private def isFull(of: Examples.OfGroup): Boolean = of.runs.size >= math.min(perGroup.toLong, of.group.runs)

private[report] object Examples:

  private[Examples] final case class OfGroup(group: GroupRuns, runs: Vector[ExampleRun], first: Option[RunPlace]):
    def add(hour: Hour, run: StoredRun): OfGroup =
      copy(runs = runs :+ ExampleRun(hour, run.runId), first = first.orElse(Some(RunPlace(hour, run.position))))

  def noneYet(groups: List[GroupRuns], perGroup: Int): Examples =
    Examples(perGroup, groups.map(group => group.reason -> OfGroup(group, Vector.empty, None)).toMap)
