package replay.engine.image

import io.circe.jawn.decodeByteArray
import replay.domain.ImageManifest

import java.nio.file.{Files, Path}
import scala.util.Try

/** An unpacked image: its manifest, and its class path as files, in loading order and without test jars. */
private[engine] final case class Image(manifest: ImageManifest, classPath: List[Path])

private[engine] object Image:

  /** None when the folder has no manifest that can be read. */
  def open(folder: Path): Option[Image] =
    for
      bytes <- Try(Files.readAllBytes(folder.resolve(ImageManifest.fileName))).toOption
      manifest <- decodeByteArray[ImageManifest](bytes).toOption
    yield Image(manifest, manifest.classPath.map(folder.resolve(ImageManifest.jarsFolder).resolve))
