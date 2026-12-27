package replay.tool.settings

import cats.syntax.all.*
import replay.tool.settings.Environment.*

import scala.concurrent.duration.{DurationInt, FiniteDuration}

/** The queue of hours in Postgres.
  *
  * @param hourAttempts
  *   tries at an hour that may fail before the hour is `failed`
  * @param lease
  *   a holder that has not renewed for this long has lost its hour or its finalize
  * @param heartbeat
  *   how often a holder renews. Also how soon a Stop reaches a running hour
  * @param poll
  *   how often an instance looks for work and for expired leases
  * @param retryPause
  *   how long an hour that failed in a way that may pass stays out of the queue, once for each of its failed tries.
  *   Also how long an instance that could not replay an hour, for no fault of the hour, claims nothing: once for each
  *   such attempt in a row, up to [[QueueSettings.MostPauses]]
  * @param outageLimit
  *   how long a replay of which nothing can be replayed (the registry or the bucket does not answer, no replay JVM
  *   comes up) is tried before its hours fail
  */
final case class QueueSettings(
    hourAttempts: Int,
    lease: FiniteDuration,
    heartbeat: FiniteDuration,
    poll: FiniteDuration,
    retryPause: FiniteDuration,
    outageLimit: FiniteDuration
)

object QueueSettings:

  /** The longest an instance pauses, in retry pauses: once the outage is over it is back within this time. */
  val MostPauses = 4

  /** A holder must be able to miss two heartbeats and still keep its lease. */
  val HeartbeatsPerLease = 3

  private[settings] def read(env: Environment): Read[QueueSettings] =
    val lease = env.optional("QUEUE_LEASE", 30.seconds)(duration)
    val heartbeat = env.optional("QUEUE_HEARTBEAT", 10.seconds)(duration)
    // Checked only when both are valid on their own: a value that is already reported is not reported twice.
    val leaseOutlastsHeartbeats = (lease.toOption, heartbeat.toOption).tupled match
      case Some((lease, heartbeat)) if lease < heartbeat * HeartbeatsPerLease =>
        SettingsError("QUEUE_LEASE", s"must be at least $HeartbeatsPerLease times QUEUE_HEARTBEAT").invalidNec
      case _ => ().validNec
    (
      env.optional("REPLAY_HOUR_ATTEMPTS", 3)(wholeNumber(from = 1, to = 10)),
      lease,
      heartbeat,
      env.optional("QUEUE_POLL", 2.seconds)(duration),
      env.optional("QUEUE_RETRY_PAUSE", 30.seconds)(duration),
      env.optional("QUEUE_OUTAGE_LIMIT", 1.hour)(duration)
    ).mapN(QueueSettings.apply) <* leaseOutlastsHeartbeats
