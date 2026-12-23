package replay.tool.images

import cats.effect.IO
import io.circe.parser.decode
import replay.domain.ImageManifest
import replay.tool.images.ImageFailure.RegistryFailed

import java.nio.file.{Files, Path}

/** A pulled image on disk: `manifest.json`, the jars and the sources, complete for as long as it is held. */
final case class ImageFolder(path: Path, manifest: ImageManifest):
  def jars: Path = path.resolve(ImageManifest.jarsFolder)
  def sources: Path = path.resolve(ImageManifest.sourcesFolder)

object ImageFolder:

  /** Malformed when the folder has no `manifest.json` that reads as one. */
  private[images] def read(path: Path): IO[Either[ImageFailure, ImageFolder]] =
    IO.blocking(Files.readString(path.resolve(ImageManifest.fileName)))
      .attempt
      .map: text =>
        text.toOption
          .flatMap(decode[ImageManifest](_).toOption)
          .map(ImageFolder(path, _))
          .toRight(RegistryFailed(RegistryFault.Malformed))
