package replay.tool.replays

import io.circe.Codec

import java.util.UUID

final case class ReplayStarted(id: UUID) derives Codec.AsObject
