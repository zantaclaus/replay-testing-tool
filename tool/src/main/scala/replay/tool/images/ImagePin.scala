package replay.tool.images

import io.circe.Codec
import replay.domain.{Commit, Digest}

/** One exact image: the full commit it was built from and the digest of its manifest. Moving a tag does not change what
  * a pin names.
  */
final case class ImagePin(commit: Commit, digest: Digest) derives Codec.AsObject:

  /** `<commit>@<digest>`, the form a pin has as an image reference. */
  def text: String = s"${commit.text}@${digest.text}"

object ImagePin:

  def parse(text: String): Option[ImagePin] = text match
    case s"$commit@$digest" =>
      for
        commit <- Commit.parse(commit)
        digest <- Digest.parse(digest)
      yield ImagePin(commit, digest)
    case _ => None
