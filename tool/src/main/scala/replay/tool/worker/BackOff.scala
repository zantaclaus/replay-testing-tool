package replay.tool.worker

import replay.protocol.HourFailure
import replay.tool.settings.QueueSettings.MostPauses
import replay.tool.supervisor.HourOutcome
import replay.tool.supervisor.HourOutcome.{Cancelled, Failed, JvmLost, NotStarted}

import scala.concurrent.duration.FiniteDuration

/** How long an instance claims nothing because it could not replay. What kept it from replaying one hour (a registry or
  * a bucket that does not answer, no memory for a replay JVM) keeps it from replaying the next, so the instance waits
  * and does not take the trouble from hour to hour.
  *
  * @param inARow
  *   the attempts that got nothing replayed since the last one that did
  */
private[worker] final case class BackOff(inARow: Int, until: Option[FiniteDuration]):

  def isOn(now: FiniteDuration): Boolean = until.exists(now < _)

  /** After an attempt that got nothing replayed. One that ends while the instance already waits was in flight beside
    * the one it waits for, and met the same trouble.
    */
  def longer(now: FiniteDuration, pause: FiniteDuration): BackOff =
    if isOn(now) then this
    else BackOff(inARow + 1, Some(now + pause * (inARow + 1).min(MostPauses)))

  /** @param begun whether the replay JVM had counted the runs of the hour */
  def after(outcome: HourOutcome, begun: Boolean, now: FiniteDuration, pause: FiniteDuration): BackOff =
    outcome match
      case Failed(HourFailure.BucketUnreachable, _) | _: NotStarted => longer(now, pause)
      case _: JvmLost if !begun => longer(now, pause)
      case Cancelled => this
      case _ => BackOff.none

private[worker] object BackOff:
  val none: BackOff = BackOff(inARow = 0, until = None)
