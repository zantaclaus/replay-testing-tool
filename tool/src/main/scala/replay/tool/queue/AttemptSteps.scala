package replay.tool.queue

import replay.protocol.HourTimings

import scala.concurrent.duration.FiniteDuration

/** The steps of an attempt that the instance timed. A step the attempt never reached has no time.
  *
  * @param image
  *   pulling the image, or finding it in the cache
  * @param jvmStart
  *   from starting the replay JVM to its `Ready`; zero when it was already running
  * @param engine
  *   the replay JVM's own times, once it has replayed the hour
  */
final case class AttemptSteps(
    image: Option[FiniteDuration],
    jvmStart: Option[FiniteDuration],
    engine: Option[HourTimings]
)

object AttemptSteps:
  val none: AttemptSteps = AttemptSteps(None, None, None)
