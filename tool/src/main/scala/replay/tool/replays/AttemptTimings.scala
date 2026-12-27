package replay.tool.replays

import io.circe.Codec
import replay.tool.queue.{AttemptCause, HourFailureCause}

import java.time.Instant
import java.util.UUID

/** One attempt at an hour and where its time went. A step the attempt never reached has no time.
  *
  * @param cause
  *   how the attempt ended; none while it is in flight
  * @param failure
  *   why, for an attempt that ended `hour failed` or `not replayed`, and how the replay JVM was lost for `jvm lost`
  * @param claimMillis
  *   from the hour being queued to this claim
  * @param imageMillis
  *   pulling the image, or finding it in the cache
  * @param jvmStartMillis
  *   from starting the replay JVM to its `Ready`; 0 when it was already running
  * @param waitMillis
  *   from `StartHour` to the hour's first run
  * @param replayMillis
  *   from the first run to the last
  * @param saveMillis
  *   the transaction that saved the hour
  */
final case class AttemptTimings(
    number: Int,
    instance: UUID,
    claimedAt: Instant,
    endedAt: Option[Instant],
    cause: Option[AttemptCause],
    failure: Option[HourFailureCause],
    claimMillis: Option[Long],
    imageMillis: Option[Long],
    jvmStartMillis: Option[Long],
    waitMillis: Option[Long],
    replayMillis: Option[Long],
    saveMillis: Option[Long]
) derives Codec.AsObject
