package replay.protocol

import io.circe.Codec

import scala.concurrent.duration.FiniteDuration

/** Where the engine's time for one hour went.
  *
  * @param waiting
  *   from `StartHour` to the hour's first run
  * @param replaying
  *   from the first run to the last
  */
final case class HourTimings(waiting: FiniteDuration, replaying: FiniteDuration)

object HourTimings:
  private given Codec[FiniteDuration] = Millis.codec

  given Codec[HourTimings] =
    Codec.forProduct2("waitingMillis", "replayingMillis")(HourTimings.apply)(timings =>
      (timings.waiting, timings.replaying)
    )
