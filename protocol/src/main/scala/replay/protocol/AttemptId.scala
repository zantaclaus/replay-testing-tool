package replay.protocol

import io.circe.Codec
import replay.domain.Hour

import java.util.UUID

/** One try at replaying an hour by one instance. */
final case class AttemptId(replay: UUID, hour: Hour, number: Int) derives Codec.AsObject
