package replay.domain

import io.circe.{Codec, Decoder}

import java.nio.file.Path
import java.time.Instant
import scala.util.Try

/** The first layer of an image: everything the tool needs to know about it without running its code.
  *
  * `classPath` and `testJars` are paths under the jars layer, `sourceRoots` paths under the sources layer. `classPath`
  * is in loading order and never lists a test jar. A manifest whose jars are not all under the jars layer does not
  * read: what an image runs has to be in the image, or its digest would not name it.
  */
final case class ImageManifest(
    commit: Commit,
    builtAt: Instant,
    adapterApi: Int,
    handlers: List[ImageHandler],
    classPath: List[String],
    testJars: List[String],
    sourceRoots: List[String]
)

object ImageManifest:
  val fileName = "manifest.json"
  val jarsFolder = "jars"
  val sourcesFolder = "sources"

  private val fields: Codec.AsObject[ImageManifest] = Codec.AsObject.derived

  given Codec.AsObject[ImageManifest] = Codec.AsObject.from(
    Decoder[ImageManifest](using fields).ensure(
      manifest => (manifest.classPath ++ manifest.testJars).forall(isBelow),
      "a jar that is not under the jars layer"
    ),
    fields
  )

  /** Whether a path names something below the folder it is resolved against, written the one way it can be. */
  private def isBelow(path: String): Boolean =
    path.nonEmpty && Try(Path.of(path)).toOption.exists: named =>
      !named.isAbsolute && !named.startsWith("..") && named.normalize == named
