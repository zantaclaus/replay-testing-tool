package replay.tool.queue

import cats.effect.IO
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import replay.protocol.{AttemptId, HourFailure, StartFailure}
import replay.tool.database.PassingFault
import replay.tool.settings.QueueSettings
import replay.tool.supervisor.JvmLoss

import java.sql.SQLException
import java.util.UUID

/** The queue of hours as one instance works it: claiming hours, and ending its attempts at them.
  *
  * Every method that ends an attempt answers with a [[WriteResult]]: it writes only while the attempt still holds its
  * hour, so an hour is counted once whatever happened to its leases.
  *
  * That also makes it safe to write an ending again. While the database fails in a way that passes, an ending is tried
  * [[HourQueue.Tries]] times, because losing it would cost the replayed hour. Only a [[release]] is not: an instance
  * that is shutting down has no time for it, and the lease gives the hour back too.
  */
final class HourQueue(transactor: Transactor[IO], instance: UUID, settings: QueueSettings):

  /** Claims one more hour, if this instance may have one.
    *
    * An instance that holds nothing binds to the oldest replay with hours to claim. One that holds hours claims only
    * from their replay, and nothing while an older replay has hours to claim, so that it runs out of hours and binds
    * again. A solo hour is held alone. An hour that waits out its pause after a failed try is not there to claim.
    *
    * @param held
    *   the hours this instance has in flight, all of one replay
    */
  def claim(held: List[ClaimedHour]): IO[Option[ClaimedHour]] =
    val nothing = none[ClaimedHour].pure[ConnectionIO]
    def from(replay: UUID, mayBeSolo: Boolean) = Claim.from(replay, instance, settings.lease, mayBeSolo)
    val claimed = held match
      case Nil =>
        Claim.oldestReplayWithClaimableHours.option.flatMap(_.fold(nothing)(from(_, mayBeSolo = true)))
      case hours if hours.exists(_.solo) => nothing
      case bound :: _ =>
        Claim.oldestReplayWithClaimableHours.option.flatMap:
          case Some(replay) if replay == bound.attempt.replay => from(replay, mayBeSolo = false)
          case _ => nothing
    claimed.transact(transactor)

  /** Stores what the hour gave and finishes it, in one transaction. When the database refuses it, the attempt ends as
    * `not saved`, the hour is tried again, and this fails with [[HourNotSaved]].
    */
  def save(attempt: AttemptId, result: HourResult, steps: AttemptSteps): IO[WriteResult] =
    written(HourSave(attempt, instance, result, steps))
      .recoverWith:
        case refused: SQLException =>
          val notSaved = backToQueue(attempt, AttemptCause.NotSaved, None, steps, ClaimAgain.AfterAPause)
          // A database that does not take this either leaves the hour to its lease.
          notSaved.transact(transactor).attempt *> IO.raiseError(HourNotSaved(refused.getSQLState))

  /** The replay JVM could not replay the hour. A failure that may be retried gives the hour back to the queue. Lanes
    * that ran out end the JVM and every hour it holds, so each of those is tried again alone, as after a lost JVM.
    */
  def fail(attempt: AttemptId, failure: HourFailure, steps: AttemptSteps): IO[WriteResult] =
    val cause = HourFailureCause.Engine(failure)
    failure match
      case HourFailure.BucketUnreachable => notReplayed(attempt, cause, steps)
      case HourFailure.LanesExhausted =>
        written(backToQueue(attempt, AttemptCause.HourFailed, Some(cause), steps, ClaimAgain.Alone))
      case HourFailure.NoExport | HourFailure.UnreadableExport =>
        written(end(attempt, AttemptEnd.failed(cause), AttemptCause.HourFailed, Some(cause), steps))

  /** The replay JVM of the image speaks another protocol version: the hour fails and is not tried again. */
  def protocolMismatch(attempt: AttemptId, steps: AttemptSteps): IO[WriteResult] =
    val cause = HourFailureCause.ProtocolMismatch
    written(end(attempt, AttemptEnd.failed(cause), AttemptCause.HourFailed, Some(cause), steps))

  /** The registry will never have the image of the replay, or it cannot be unpacked: every hour of the replay that has
    * not ended fails.
    */
  def imageUnavailable(replay: UUID): IO[Unit] =
    written(AttemptEnd.failReplay(replay, HourFailureCause.ImageUnavailable))

  /** Nothing of the hour was replayed, for a reason that is not the hour's: the registry or the bucket did not answer,
    * or this instance got no replay JVM up. The hour goes back without spending an attempt, for any instance to claim
    * at once; it is this instance that has to wait. When that has gone on for the replay longer than
    * `QUEUE_OUTAGE_LIMIT`, every hour of it that has not ended fails.
    */
  def notReplayed(attempt: AttemptId, why: HourFailureCause, steps: AttemptSteps): IO[WriteResult] =
    val ofTheReplay = why match
      case HourFailureCause.Jvm(_) => HourFailureCause.JvmNotStarted
      case other => other
    val giveUp = Outage
      .outlasted(attempt.replay, settings.outageLimit)
      .unique
      .flatMap(AttemptEnd.failReplay(attempt.replay, ofTheReplay).whenA)
    written:
      // The replay before its hour, as everybody who may change more than one hour of it: see [[Claim.lockReplay]].
      Claim.lockReplay(attempt.replay) *>
        backToQueue(attempt, AttemptCause.NotReplayed, Some(why), steps, ClaimAgain.AtOnce)
          .flatTap(result => giveUp.whenA(result == WriteResult.Written))

  /** The replay JVM died, hung or could not be read after it had been asked for the hour. The hour is tried again,
    * alone: it may be what the JVM was lost to.
    */
  def jvmLost(attempt: AttemptId, loss: JvmLoss, steps: AttemptSteps): IO[WriteResult] =
    val how = HourFailureCause.Jvm(loss)
    written(backToQueue(attempt, AttemptCause.JvmLost, Some(how), steps, ClaimAgain.Alone))

  /** This instance is shutting down and gives the hour back, for another instance to claim at once. */
  def release(attempt: AttemptId, steps: AttemptSteps): IO[WriteResult] =
    backToQueue(attempt, AttemptCause.Released, None, steps, ClaimAgain.AtOnce).transact(transactor)

  /** The replay JVM cannot replay any hour of the replay: every hour of it that has not ended fails, whoever holds it,
    * and none is tried again.
    */
  def startFailed(replay: UUID, failure: StartFailure): IO[Unit] =
    written(AttemptEnd.failReplay(replay, HourFailureCause.Start(failure)))

  private def written[A](ending: ConnectionIO[A]): IO[A] =
    def attempt(number: Int): IO[A] =
      ending
        .transact(transactor)
        .recoverWith:
          case error if number < HourQueue.Tries && PassingFault.is(error) =>
            IO.sleep(settings.poll * number) *> attempt(number + 1)
    attempt(1)

  private def backToQueue(
      attempt: AttemptId,
      cause: AttemptCause,
      failure: Option[HourFailureCause],
      steps: AttemptSteps,
      again: ClaimAgain
  ): ConnectionIO[WriteResult] =
    end(attempt, AttemptEnd.backToQueue(cause, again, settings), cause, failure, steps)

  /** @param hour the new values of the hour, which are written only while the attempt still holds it */
  private def end(
      attempt: AttemptId,
      hour: Fragment,
      cause: AttemptCause,
      failure: Option[HourFailureCause],
      steps: AttemptSteps
  ): ConnectionIO[WriteResult] =
    AttemptEnd
      .changeHour(attempt, instance, hour)
      .run
      .flatMap:
        case 0 => WriteResult.NoLongerHeld.pure[ConnectionIO]
        case _ => AttemptEnd.close(attempt, cause, failure, steps).update.run.as(WriteResult.Written)

object HourQueue:

  /** How often an ending is written before the hour is left to its lease. The pauses between are one poll, two, three
    * and so on.
    */
  private[queue] val Tries = 5
