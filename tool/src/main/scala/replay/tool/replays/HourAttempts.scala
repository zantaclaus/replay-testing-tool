package replay.tool.replays

import io.circe.Codec
import replay.domain.Hour

/** The attempts at one hour, first to latest. */
final case class HourAttempts(hour: Hour, attempts: List[AttemptTimings]) derives Codec.AsObject
