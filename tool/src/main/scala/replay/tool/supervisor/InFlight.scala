package replay.tool.supervisor

import cats.effect.{Deferred, IO}
import replay.domain.NonMatchRun
import replay.protocol.{CoverageChunk, FromEngine}

import scala.concurrent.duration.FiniteDuration

/** An attempt the replay JVM is replaying, with what it has sent so far.
  *
  * @param stallAfter
  *   how long the JVM may go without any of its attempts moving while this one is in flight
  * @param counted
  *   completed when a `Progress` first carries the hour's total
  */
private[supervisor] final case class InFlight(
    progress: Option[AttemptProgress],
    stallAfter: FiniteDuration,
    nonMatchRuns: Vector[NonMatchRun],
    coverage: Vector[CoverageChunk],
    counted: Deferred[IO, Unit],
    outcome: Deferred[IO, HourOutcome]
):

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

  def started(stallAfter: FiniteDuration, counted: Deferred[IO, Unit], outcome: Deferred[IO, HourOutcome]): InFlight =
    InFlight(None, stallAfter, Vector.empty, Vector.empty, counted, outcome)
