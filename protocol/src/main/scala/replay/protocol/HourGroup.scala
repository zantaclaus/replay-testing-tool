package replay.protocol

import io.circe.Codec
import replay.domain.{GroupKey, Position}

/** The runs of one hour that share a reason: how many, and where the first one is. */
final case class HourGroup(reason: GroupKey, runs: Long, first: Position) derives Codec.AsObject
