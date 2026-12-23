package replay.protocol

import io.circe.Codec
import io.circe.derivation.{Configuration, ConfiguredCodec}

import scala.concurrent.duration.FiniteDuration

/** What the tool tells its replay JVM. */
enum ToEngine:

  /** Replay this hour. Several attempts may be in flight. */
  case StartHour(attempt: AttemptId, runTimeLimit: FiniteDuration, maxNonMatchRuns: Int)

  /** Stop replaying this hour. Its slot is free only after `HourCancelled`. */
  case CancelHour(attempt: AttemptId)

  /** Halt. */
  case Shutdown

object ToEngine:
  private given Configuration = Frames.configuration
  private given Codec[FiniteDuration] = Millis.codec
  given Codec[ToEngine] = ConfiguredCodec.derived
