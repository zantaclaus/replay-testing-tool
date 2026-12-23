package replay.tool.images

import io.circe.Codec

/** The pull request images, newest first. */
final case class ImageList(images: List[Image]) derives Codec.AsObject
