package replay.engine.verdict

import replay.domain.{Differences, Reason, Rule}

/** The result of one replayed run. No reason means a Match.
  *
  * @param applied
  *   the rules that applied in this run
  */
private[engine] final case class RunResult(reason: Option[Reason], differences: Differences, applied: List[Rule])

private[engine] object RunResult:

  /** A run whose output was never compared. */
  def without(reason: Reason): RunResult = RunResult(Some(reason), Differences.none, Nil)
