package replay.domain

import io.circe.Codec

/** Why a run is not a Match. The detail names a field, a call, a setting or a class, never a recorded value. */
final case class Reason(kind: ReasonKind, detail: String) derives Codec.AsObject:
  def verdict: Verdict = kind.verdict

/** A group is the runs that share a reason. The verdict needs no place in the key: the reason's kind decides it. */
type GroupKey = Reason

object Reason:

  val taskTypeOutOfScope: Reason = Reason(ReasonKind.OutOfScope, "task type")
  val stateOutOfScope: Reason = Reason(ReasonKind.OutOfScope, "state")

  val inputMissing: Reason = Reason(ReasonKind.MissingData, "input")
  val callsMissing: Reason = Reason(ReasonKind.MissingData, "calls")
  val outputMissing: Reason = Reason(ReasonKind.MissingData, "output")

  val badInput: Reason = Reason(ReasonKind.BadInput, "input")

  /** Named after the setting that holds the limit. */
  val timeout: Reason = Reason(ReasonKind.Timeout, "REPLAY_RUN_TIME_LIMIT")

  val outputNotJson: Reason = Reason(ReasonKind.UnitFailed, "output")
  val malformedCallName: Reason = Reason(ReasonKind.UnitFailed, "call name")
  val adapterNotMade: Reason = Reason(ReasonKind.UnitFailed, "adapter")

  def unrecordedCall(call: CallName): Reason = Reason(ReasonKind.UnrecordedCall, call.text)

  /** Keeps the class of what the handler threw and nothing else: its message may hold recorded values. */
  def newPathError(thrown: Throwable): Reason = Reason(ReasonKind.NewPathError, thrown.getClass.getName)

  val PathsNamed = 3

  /** Names the first paths and counts the differences at any other path. */
  def difference(differences: Differences): Reason =
    val named = differences.kept.map(_.path).distinct.take(PathsNamed)
    val more = differences.total - differences.kept.count(difference => named.contains(difference.path))
    Reason(ReasonKind.Difference, named.map(_.text).mkString(", ") + (if more > 0 then s" +$more more" else ""))

  def approvedRules(patterns: Iterable[RulePattern]): Reason =
    Reason(ReasonKind.ApprovedRules, patterns.toList.distinct.sorted.map(_.text).mkString(", "))

  /** The group that counts what is left of a kind once an hour has its full number of groups. */
  def other(kind: ReasonKind): Reason = Reason(kind, "other")
