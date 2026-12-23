package replay.tool.supervisor

import cats.effect.{Deferred, IO}
import replay.domain.NonMatchRun
import replay.protocol.{CoverageChunk, FromEngine}

import scala.concurrent.duration.FiniteDuration

/** An attempt the replay JVM is replaying, with what it has sent so far.
  *
  * @param advancedAt
  *   when its progress last moved, or when it was started
  * @param stallAfter
  *   how long its progress may stand still
  */
private[supervisor] final case class InFlight(
    progress: Option[AttemptProgress],
    advancedAt: FiniteDuration,
    stallAfter: FiniteDuration,
    nonMatchRuns: Vector[NonMatchRun],
    coverage: Vector[CoverageChunk],
    outcome: Deferred[IO, HourOutcome]
):

  /** A `Progress` that says nothing new is not a sign of life. */
  def at(latest: AttemptProgress, now: FiniteDuration): InFlight =
    if progress.contains(latest) then this else copy(progress = Some(latest), advancedAt = now)

  def stalled(now: FiniteDuration): Boolean = now - advancedAt > stallAfter

  /** Coverage data with a piece missing is no data. */
  def done(frame: FromEngine.HourDone): HourOutcome.Done =
    HourOutcome.Done(
      frame.counts,
      frame.groups,
      frame.ruleHits,
      nonMatchRuns.toList,
      Option.when(frame.coverageChunks > 0 && frame.coverageChunks == coverage.size)(coverage.toArray.flatMap(_.bytes)),
      frame.timings
    )

private[supervisor] object InFlight:

  def started(now: FiniteDuration, stallAfter: FiniteDuration, outcome: Deferred[IO, HourOutcome]): InFlight =
    InFlight(None, now, stallAfter, Vector.empty, Vector.empty, outcome)
