package replay.tool.speedtest

import io.circe.Codec

import java.util.UUID

final case class SpeedTestStarted(id: UUID) derives Codec.AsObject
