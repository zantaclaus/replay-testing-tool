package replay.tool.images

import io.circe.Codec

/** One exact image: the full commit it was built from and the digest of its manifest. Moving a tag does not change what
  * a pin names.
  */
final case class ImagePin(commit: String, digest: Digest) derives Codec.AsObject:

  /** `<commit>@<digest>`, the form a pin has as an image reference. */
  def written: String = s"$commit@${digest.written}"

object ImagePin:

  private val shape = "([0-9a-f]{40})@(.+)".r

  def parse(text: String): Option[ImagePin] = text match
    case shape(commit, digest) => Digest.parse(digest).map(ImagePin(commit, _))
    case _ => None
