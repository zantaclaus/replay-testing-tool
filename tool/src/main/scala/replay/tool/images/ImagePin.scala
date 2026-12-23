package replay.tool.images

import io.circe.Codec

/** One exact image: the full commit it was built from and the digest of its manifest. Moving a tag does not change what
  * a pin names.
  */
final case class ImagePin(commit: String, digest: String) derives Codec.AsObject
