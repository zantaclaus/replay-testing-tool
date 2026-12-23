package replay.domain

import io.circe.Codec

import java.time.Instant

/** The first layer of an image: everything the tool needs to know about it without running its code.
  *
  * `classPath` and `testJars` are paths under the jars layer, `sourceRoots` paths under the sources layer. `classPath`
  * is in loading order and never lists a test jar.
  */
final case class ImageManifest(
    commit: String,
    builtAt: Instant,
    adapterApi: Int,
    handlers: List[ImageHandler],
    classPath: List[String],
    testJars: List[String],
    sourceRoots: List[String]
) derives Codec.AsObject

object ImageManifest:
  val fileName = "manifest.json"
  val jarsFolder = "jars"
  val sourcesFolder = "sources"
