package replay.tool.images

import cats.data.EitherT
import cats.effect.IO
import cats.syntax.all.*
import replay.domain.Digest
import replay.tool.images.ImageFailure.RegistryFailed
import replay.tool.settings.ByteSize

import java.nio.file.Path

/** Downloading an image from the registry and unpacking it.
  *
  * @param largest
  *   what an image may take on the disk. The size of the image cache: a larger image would not fit however much the
  *   cache removed for it
  */
final class ImagePull(registry: Registry, largest: ByteSize):

  /** Unpacks the three layers of the image into `folder`, each checked against its digest while it is read. On a
    * failure the folder holds a part of the image and is the caller's to throw away.
    */
  def into(image: Digest, folder: Path): IO[Either[ImageFailure, Unit]] =
    val pulled =
      for
        layers <- EitherT(registry.manifest(image.text))
          .ensure(RegistryFailed(RegistryFault.DigestMismatch))(_.digest == image)
        // Compressed layers this large need no download to show that the image is too large.
        stated = layers.all.map(layer => BigInt(layer.size)).sum
        _ <- EitherT.cond[IO](stated <= largest.toBytes, (), RegistryFailed(RegistryFault.TooLarge))
        limit = UnpackLimit(largest)
        _ <- EitherT(layers.all.parTraverse(unpack(_, folder, limit)).map(_.sequence_))
        _ <- EitherT(ImageFolder.read(folder))
      yield ()
    pulled.value

  private def unpack(layer: Layer, folder: Path, limit: UnpackLimit): IO[Either[ImageFailure, Unit]] =
    registry.blob(layer): bytes =>
      fs2.io
        .toInputStreamResource(bytes)
        .use(arriving => IO.interruptible(LayerTar.unpack(arriving, layer.digest, folder, limit)))
        .map(_.leftMap(RegistryFailed(_)))
