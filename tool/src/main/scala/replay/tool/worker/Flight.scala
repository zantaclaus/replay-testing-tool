package replay.tool.worker

import cats.effect.IO
import replay.protocol.AttemptId
import replay.tool.queue.{AttemptSteps, ClaimedHour}
import replay.tool.supervisor.{AttemptProgress, HourAttempt}

/** An hour this instance holds, from its claim until its attempt has ended in the queue. */
private[worker] sealed trait Flight:

  def claimed: ClaimedHour

  final def attempt: AttemptId = claimed.attempt

  final def progress: IO[Option[AttemptProgress]] = this match
    case held: Flight.InJvm => held.inJvm.progress
    case _: Flight.Starting | _: Flight.Answered => IO.none

private[worker] object Flight:

  /** The replay JVM has not been asked for the hour. */
  final case class Starting(claimed: ClaimedHour) extends Flight

  /** @param cancel
    *   takes the hour out of the replay JVM
    * @param begun
    *   the replay JVM has counted the runs of the hour
    */
  final case class InJvm(
      claimed: ClaimedHour,
      steps: AttemptSteps,
      inJvm: HourAttempt,
      cancel: IO[Unit],
      begun: Boolean = false
  ) extends Flight

  /** The replay JVM has said how the attempt ended, and the queue is being told. */
  final case class Answered(claimed: ClaimedHour) extends Flight
