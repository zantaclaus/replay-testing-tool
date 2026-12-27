package replay.imagebuild

import replay.domain.{Digest, ImageManifest}

/** An image on disk, ready to push.
  *
  * @param manifest
  *   what the first layer says
  * @param layers
  *   the manifest, the sources and the jars, in that order
  * @param ociManifest
  *   the bytes pushed under each tag
  */
final case class BuiltImage private[imagebuild] (
    manifest: ImageManifest,
    layers: List[Layer],
    config: Blob,
    ociManifest: Array[Byte]
):

  /** What a pin names the image by. */
  def digest: Digest = Digest.of(ociManifest)
