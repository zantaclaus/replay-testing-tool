package replay.tool.images

import io.circe.Json
import io.circe.syntax.*
import replay.domain.ImageManifest
import replay.tool.images.Fixtures.gzipTarOf

import java.nio.charset.StandardCharsets.UTF_8

/** A small replay image as `image-build` lays one out: a layer with `manifest.json`, one with the sources, one with the
  * jars.
  *
  * @param manifestText
  *   what `manifest.json` holds when it is not to be the manifest
  */
final case class FixtureImage(
    manifest: ImageManifest,
    sources: Map[String, String],
    jars: Map[String, String],
    manifestText: Option[String] = None
):

  private val sourceFiles = sources.map((path, text) => s"${ImageManifest.sourcesFolder}/$path" -> text)
  private val jarFiles = jars.map((path, text) => s"${ImageManifest.jarsFolder}/$path" -> text)

  private val manifestFile = ImageManifest.fileName -> manifestText.getOrElse(manifest.asJson.noSpaces)

  val manifestLayer: Array[Byte] = gzipTarOf(manifestFile)
  val sourcesLayer: Array[Byte] = gzipTarOf(sourceFiles.toList*)
  val jarsLayer: Array[Byte] = gzipTarOf(jarFiles.toList*)

  val layers: List[Array[Byte]] = List(manifestLayer, sourcesLayer, jarsLayer)

  /** What an image needs beside its layers to be accepted by a registry. */
  val config: Array[Byte] = "{}".getBytes(UTF_8)

  /** The registry's manifest of the image, listing `layers` in place of its own. */
  def registryManifest(layers: List[Array[Byte]] = layers): Array[Byte] =
    def described(mediaType: String, blob: Array[Byte]) =
      Json.obj("mediaType" := mediaType, "digest" := Digest.of(blob).written, "size" := blob.length)
    Json
      .obj(
        "schemaVersion" := 2,
        "mediaType" := FixtureImage.manifestType,
        "config" := described("application/vnd.oci.image.config.v1+json", config),
        "layers" := layers.map(described("application/vnd.oci.image.layer.v1.tar+gzip", _))
      )
      .noSpaces
      .getBytes(UTF_8)

  val digest: Digest = Digest.of(registryManifest())

  val pin: ImagePin = ImagePin(manifest.commit, digest.written)

  /** The files of the pulled image, by their path in its folder. */
  val files: Map[String, String] =
    sourceFiles ++ jarFiles + manifestFile

object FixtureImage:
  val manifestType = "application/vnd.oci.image.manifest.v1+json"
