package replay.tool.images

import cats.data.EitherT
import cats.effect.IO
import cats.syntax.all.*
import replay.tool.images.ImageFailure.RegistryFailed

import java.nio.file.Path

/** Downloading an image from the registry and unpacking it. */
final class ImagePull(registry: Registry):

  /** Unpacks the three layers of the image into `folder`, each checked against its digest while it is read. On a
    * failure the folder holds a part of the image and is the caller's to throw away.
    */
  def into(image: Digest, folder: Path): IO[Either[ImageFailure, Unit]] =
    val pulled =
      for
        layers <- EitherT(registry.manifest(image.written))
          .ensure(RegistryFailed(RegistryFault.DigestMismatch))(_.digest == image)
        _ <- EitherT(layers.all.parTraverse(unpack(_, folder)).map(_.sequence_))
        _ <- EitherT(ImageFolder.read(folder))
      yield ()
    pulled.value

  private def unpack(layer: Layer, folder: Path): IO[Either[ImageFailure, Unit]] =
    registry.blob(layer): bytes =>
      fs2.io
        .toInputStreamResource(bytes)
        .use(arriving => IO.interruptible(LayerTar.unpack(arriving, layer.digest, folder)))
        .map(_.leftMap(RegistryFailed(_)))
