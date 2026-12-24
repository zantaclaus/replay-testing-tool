package replay.tool.queue

import cats.effect.IO
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import replay.protocol.{AttemptId, HourFailure, StartFailure}
import replay.tool.settings.QueueSettings

import java.sql.SQLException
import java.util.UUID

/** The queue of hours as one instance works it: claiming hours, and ending its attempts at them.
  *
  * Every method that ends an attempt answers whether the attempt still held its hour. When it did not (the lease was
  * lost, or the replay was stopped) nothing is written, so an hour is counted once whatever happened to its leases.
  */
final class HourQueue(transactor: Transactor[IO], instance: UUID, settings: QueueSettings):

  /** Claims one more hour, if this instance may have one.
    *
    * An instance that holds nothing binds to the oldest replay with queued hours. One that holds hours claims only from
    * their replay, and nothing while an older replay has queued hours, so that it runs out of hours and binds again. A
    * solo hour is held alone.
    *
    * @param held
    *   the hours this instance has in flight, all of one replay
    */
  def claim(held: List[ClaimedHour]): IO[Option[ClaimedHour]] =
    val nothing = none[ClaimedHour].pure[ConnectionIO]
    val claimed = held match
      case Nil =>
        Claim.oldestReplayWithQueuedHours.option.flatMap(_.fold(nothing)(Claim.from(_, instance, mayBeSolo = true)))
      case hours if hours.exists(_.solo) => nothing
      case bound :: _ =>
        Claim.oldestReplayWithQueuedHours.option.flatMap:
          case Some(replay) if replay == bound.attempt.replay => Claim.from(replay, instance, mayBeSolo = false)
          case _ => nothing
    claimed.transact(transactor)

  /** Stores what the hour gave and finishes it, in one transaction. Fails with [[HourNotSaved]] when the database
    * refuses it.
    */
  def save(attempt: AttemptId, result: HourResult, steps: AttemptSteps): IO[Boolean] =
    HourSave(attempt, instance, result, steps)
      .transact(transactor)
      .adaptError { case refused: SQLException => HourNotSaved(refused.getSQLState) }

  /** The replay JVM could not replay the hour. A failure that may be retried gives the hour back to the queue. */
  def fail(attempt: AttemptId, failure: HourFailure, steps: AttemptSteps): IO[Boolean] =
    val cause = HourFailureCause.Engine(failure)
    val hour =
      if failure.retryable then AttemptEnd.backToQueue(AttemptCause.HourFailed, settings) else AttemptEnd.failed(cause)
    end(attempt, hour, AttemptCause.HourFailed, Some(cause), steps)

  /** The replay JVM of the image speaks another protocol version: the hour fails and is not tried again. */
  def protocolMismatch(attempt: AttemptId, steps: AttemptSteps): IO[Boolean] =
    val cause = HourFailureCause.ProtocolMismatch
    end(attempt, AttemptEnd.failed(cause), AttemptCause.HourFailed, Some(cause), steps)

  /** The image of the attempt's replay could not be had. When the registry may answer later, the hour goes back to the
    * queue. When it never will (no such image, or one that cannot be unpacked) every hour of the replay that has not
    * ended fails.
    */
  def imageUnavailable(attempt: AttemptId, retryable: Boolean, steps: AttemptSteps): IO[Unit] =
    val cause = HourFailureCause.ImageUnavailable
    if retryable then
      end(
        attempt,
        AttemptEnd.backToQueue(AttemptCause.HourFailed, settings),
        AttemptCause.HourFailed,
        Some(cause),
        steps
      ).void
    else AttemptEnd.failReplay(attempt.replay, cause).transact(transactor)

  /** The replay JVM died, hung or could not be read. The hour is tried again, alone. */
  def jvmLost(attempt: AttemptId, steps: AttemptSteps): IO[Boolean] =
    end(attempt, AttemptEnd.backToQueue(AttemptCause.JvmLost, settings), AttemptCause.JvmLost, None, steps)

  /** This instance is shutting down and gives the hour back. */
  def release(attempt: AttemptId, steps: AttemptSteps): IO[Boolean] =
    end(attempt, AttemptEnd.backToQueue(AttemptCause.Released, settings), AttemptCause.Released, None, steps)

  /** For an attempt the heartbeat no longer renews: ends it as `stopped` when its hour was stopped. False when the
    * lease was lost instead; the reaper has ended that attempt already.
    */
  def stopped(attempt: AttemptId, steps: AttemptSteps): IO[Boolean] =
    AttemptEnd.closeStopped(attempt, steps).run.map(_ == 1).transact(transactor)

  /** The replay JVM cannot replay any hour of the replay: every hour of it that has not ended fails, whoever holds it,
    * and none is tried again.
    */
  def startFailed(replay: UUID, failure: StartFailure): IO[Unit] =
    AttemptEnd.failReplay(replay, HourFailureCause.Start(failure)).transact(transactor)

  private def end(
      attempt: AttemptId,
      hour: Fragment,
      cause: AttemptCause,
      failure: Option[HourFailureCause],
      steps: AttemptSteps
  ): IO[Boolean] =
    AttemptEnd
      .changeHour(attempt, instance, hour)
      .run
      .map(_ == 1)
      .flatTap(AttemptEnd.close(attempt, cause, failure, steps).update.run.whenA)
      .transact(transactor)
