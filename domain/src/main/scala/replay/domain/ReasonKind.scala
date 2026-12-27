package replay.domain

import io.circe.Codec

/** Why a run is not a Match. The kind alone decides the verdict. */
enum ReasonKind(val word: String, val verdict: Verdict):
  case OutOfScope extends ReasonKind("out of scope", Verdict.CouldNotReplay)
  case MissingData extends ReasonKind("missing data", Verdict.CouldNotReplay)
  case BadInput extends ReasonKind("bad input", Verdict.CouldNotReplay)
  case Timeout extends ReasonKind("timeout", Verdict.CouldNotReplay)
  case UnitFailed extends ReasonKind("unit failed", Verdict.CouldNotReplay)
  case UnrecordedCall extends ReasonKind("unrecorded call", Verdict.Mismatch)
  case NewPathError extends ReasonKind("new-path error", Verdict.Mismatch)
  case Difference extends ReasonKind("difference", Verdict.Mismatch)
  case ApprovedRules extends ReasonKind("approved rules", Verdict.ExpectedMismatch)

  /** Replay errors are counted apart, as the error share of all runs. */
  def isReplayError: Boolean = this match
    case BadInput | Timeout | UnitFailed => true
    case _ => false

object ReasonKind:
  given Codec[ReasonKind] = FixedWord.codec(values)(_.word)
