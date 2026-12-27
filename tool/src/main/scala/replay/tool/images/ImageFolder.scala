package replay.tool.images

import cats.effect.IO
import cats.syntax.all.*
import io.circe.parser.decode
import replay.domain.ImageManifest
import replay.tool.images.ImageFailure.{NotAReplayImage, RegistryFailed}

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, NoSuchFileException, Path}

/** A pulled image on disk: `manifest.json`, the jars and the sources, complete for as long as it is held. */
final case class ImageFolder(path: Path, manifest: ImageManifest):
  def jars: Path = path.resolve(ImageManifest.jarsFolder)
  def sources: Path = path.resolve(ImageManifest.sourcesFolder)

object ImageFolder:

  /** Not a replay image when it has no `manifest.json` that reads as one. */
  private[images] def read(path: Path): IO[Either[ImageFailure, ImageFolder]] =
    IO.blocking(Files.readAllBytes(path.resolve(ImageManifest.fileName)))
      .attempt
      .map:
        case Right(json) => decode[ImageManifest](String(json, UTF_8)).bimap(_ => NotAReplayImage, ImageFolder(path, _))
        case Left(_: NoSuchFileException) => Left(NotAReplayImage)
        case Left(_) => Left(RegistryFailed(RegistryFault.FolderUnreadable))
