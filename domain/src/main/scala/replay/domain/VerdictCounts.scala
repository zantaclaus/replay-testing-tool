package replay.domain

import io.circe.Codec

/** Runs per verdict. Replay errors are the part of `couldNotReplay` that counts towards the error share. */
final case class VerdictCounts(
    matched: Long,
    expectedMismatch: Long,
    mismatch: Long,
    couldNotReplay: Long,
    replayErrors: Long
) derives Codec.AsObject:

  def runs: Long = matched + expectedMismatch + mismatch + couldNotReplay

  def of(verdict: Verdict): Long = verdict match
    case Verdict.Match => matched
    case Verdict.ExpectedMismatch => expectedMismatch
    case Verdict.Mismatch => mismatch
    case Verdict.CouldNotReplay => couldNotReplay

  def errorShare: Double = if runs == 0 then 0.0 else replayErrors.toDouble / runs

  def +(other: VerdictCounts): VerdictCounts = VerdictCounts(
    matched + other.matched,
    expectedMismatch + other.expectedMismatch,
    mismatch + other.mismatch,
    couldNotReplay + other.couldNotReplay,
    replayErrors + other.replayErrors
  )

object VerdictCounts:

  val none: VerdictCounts = VerdictCounts(0, 0, 0, 0, 0)

  val oneMatch: VerdictCounts = one(Verdict.Match)

  /** The counts of one run that is not a Match. */
  def oneRun(reason: Reason): VerdictCounts =
    one(reason.verdict).copy(replayErrors = if reason.kind.isReplayError then 1 else 0)

  private def one(verdict: Verdict): VerdictCounts = verdict match
    case Verdict.Match => none.copy(matched = 1)
    case Verdict.ExpectedMismatch => none.copy(expectedMismatch = 1)
    case Verdict.Mismatch => none.copy(mismatch = 1)
    case Verdict.CouldNotReplay => none.copy(couldNotReplay = 1)
