package replay.tool.images

import io.circe.Decoder
import replay.domain.Digest

/** One layer of an image as the registry lists it: a gzip tar named by the digest of its compressed bytes. */
final case class Layer(digest: Digest, size: Long) derives Decoder
