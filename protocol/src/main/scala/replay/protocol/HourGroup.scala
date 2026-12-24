package replay.protocol

import io.circe.Codec
import replay.domain.{Position, Reason}

/** The runs of one hour that share a reason: how many, and where the first one is. The verdict needs no place beside
  * the reason: the reason's kind decides it.
  */
final case class HourGroup(reason: Reason, runs: Long, first: Position) derives Codec.AsObject
