package replay.protocol

import io.circe.{Codec, Decoder, Encoder}

import scala.concurrent.duration.{DurationLong, FiniteDuration}
import scala.util.Try

private[protocol] object Millis:

  /** A count of milliseconds that is negative, or more than a duration can hold, is not a duration. */
  val codec: Codec[FiniteDuration] = Codec.from(
    Decoder.decodeLong.ensure(_ >= 0, "a negative duration").emapTry(millis => Try(millis.millis)),
    Encoder.encodeLong.contramap(_.toMillis)
  )
