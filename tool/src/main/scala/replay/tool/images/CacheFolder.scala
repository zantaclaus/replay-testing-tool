package replay.tool.images

import replay.domain.Digest

import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.attribute.FileTime
import java.nio.file.{Files, Path}
import java.time.Instant
import java.util.UUID
import scala.jdk.StreamConverters.*
import scala.util.Using

/** The folder of the disk cache. An image is a folder named after its digest and is complete, because it gets that name
  * in one rename. Whatever is being written or removed has a temporary name beside it. Blocking.
  */
private[images] final class CacheFolder(folder: Path):

  def of(image: Digest): Path = folder.resolve(s"sha256-${image.hex}")

  def newTemporary(): Path = Files.createDirectory(temporary())

  /** Gives a finished temporary folder the name of its image, and says how many bytes the image takes. */
  def keep(pulled: Path, image: Digest): Long =
    val bytes = size(pulled)
    Files.move(pulled, of(image), ATOMIC_MOVE)
    bytes

  /** Takes an image out of the cache in one rename. What it returns is still to be removed; there is nothing at that
    * path when the image's folder was gone already.
    */
  def retire(image: Digest): Path =
    val retired = temporary()
    if Files.exists(of(image)) then Files.move(of(image), retired, ATOMIC_MOVE) else retired

  def remove(temporary: Path): Unit =
    if Files.exists(temporary) then Using.resource(Files.walk(temporary))(_.toScala(List).reverse.foreach(Files.delete))

  /** Its last-modified time is how a cache that starts later knows when the image was last used. */
  def markUsed(image: Digest, at: Instant): Unit =
    val _ = Files.setLastModifiedTime(of(image), FileTime.from(at))

  /** Makes the folder ready at the start: removes what an earlier process left unfinished, and lists the images with
    * their sizes, the one used longest ago first.
    */
  def recover(): List[(Digest, Long)] =
    Files.createDirectories(folder)
    val (leftovers, images) = Using
      .resource(Files.list(folder))(_.toScala(List))
      .partition(_.getFileName.toString.startsWith(CacheFolder.temporaryPrefix))
    leftovers.foreach(remove)
    for
      path <- images.sortBy(Files.getLastModifiedTime(_))
      image <- Digest.parse(path.getFileName.toString.replaceFirst("^sha256-", "sha256:"))
    yield (image, size(path))

  private def temporary(): Path = folder.resolve(s"${CacheFolder.temporaryPrefix}${UUID.randomUUID()}")

  private def size(image: Path): Long =
    Using.resource(Files.walk(image))(_.filter(Files.isRegularFile(_)).mapToLong(Files.size(_)).sum)

private[images] object CacheFolder:
  private val temporaryPrefix = "temporary-"
