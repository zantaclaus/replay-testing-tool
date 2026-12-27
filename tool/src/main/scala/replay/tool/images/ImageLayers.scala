package replay.tool.images

import io.circe.Decoder
import io.circe.parser.decode
import replay.domain.Digest

import java.nio.charset.StandardCharsets.UTF_8

/** What the registry holds for one image: the digest of its manifest and its three layers.
  *
  * @param manifest
  *   the layer that holds `manifest.json` and nothing else
  */
final case class ImageLayers(digest: Digest, manifest: Layer, sources: Layer, jars: Layer):
  def all: List[Layer] = List(manifest, sources, jars)

object ImageLayers:

  private final case class Listed(layers: List[Layer]) derives Decoder

  /** Reads the registry's manifest of an image. None when it does not list exactly the three layers of a replay image,
    * which is also what an image index or an image of anything else looks like.
    */
  def read(registryManifest: Array[Byte]): Option[ImageLayers] =
    decode[Listed](new String(registryManifest, UTF_8)).toOption
      .map(_.layers)
      .collect:
        case List(manifest, sources, jars) => ImageLayers(Digest.of(registryManifest), manifest, sources, jars)
