package replay.protocol

import io.circe.derivation.Configuration

private[protocol] object Frames:

  /** A frame is a JSON object whose `type` is the frame's name. */
  val configuration: Configuration = Configuration.default.withDiscriminator("type")
