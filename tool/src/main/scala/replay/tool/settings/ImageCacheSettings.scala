package replay.tool.settings

import cats.syntax.all.*
import replay.tool.settings.Environment.*

import java.nio.file.Path

/** The disk cache of pulled images. One per instance, never shared. */
final case class ImageCacheSettings(folder: Path, size: ByteSize)

object ImageCacheSettings:

  private[settings] def read(env: Environment): Read[ImageCacheSettings] = (
    env.optional("IMAGE_CACHE_DIR", Path.of("/var/cache/replay/images"))(path),
    env.optional("IMAGE_CACHE_SIZE", ByteSize.gigabytes(5))(size(atLeast = ByteSize.megabytes(64)))
  ).mapN(ImageCacheSettings.apply)
