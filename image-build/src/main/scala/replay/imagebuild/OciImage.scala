package replay.imagebuild

import io.circe.Json
import io.circe.syntax.*

import java.time.Instant

/** The two JSON documents that make three layers an OCI image a registry accepts. */
private[imagebuild] object OciImage:

  val ManifestType = "application/vnd.oci.image.manifest.v1+json"
  val ConfigType = "application/vnd.oci.image.config.v1+json"
  val LayerType = "application/vnd.oci.image.layer.v1.tar+gzip"

  /** The image holds jars and text, so the platform is only what the format requires a config to name. */
  def config(builtAt: Instant, layers: List[Layer]): Json = Json.obj(
    "created" -> builtAt.toString.asJson,
    "architecture" -> "amd64".asJson,
    "os" -> "linux".asJson,
    "rootfs" -> Json.obj("type" -> "layers".asJson, "diff_ids" -> layers.map(_.diffId).asJson)
  )

  def manifest(config: Blob, layers: List[Layer]): Json = Json.obj(
    "schemaVersion" -> 2.asJson,
    "mediaType" -> ManifestType.asJson,
    "config" -> descriptor(ConfigType, config),
    "layers" -> layers.map(layer => descriptor(LayerType, layer.blob)).asJson
  )

  private def descriptor(mediaType: String, blob: Blob): Json =
    Json.obj("mediaType" -> mediaType.asJson, "digest" -> blob.digest.asJson, "size" -> blob.size.asJson)
