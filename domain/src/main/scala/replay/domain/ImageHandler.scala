package replay.domain

import io.circe.Codec

/** A handler an image holds, and the class of its adapter. */
final case class ImageHandler(name: String, adapter: String) derives Codec.AsObject
