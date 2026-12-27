package replay.tool.images

import replay.domain.Digest
import replay.tool.images.CacheIndex.{Cached, Gone}

/** What the disk cache holds and who uses it.
  *
  * @param uses
  *   counts the uses that ended, so the image whose `lastUsed` is smallest was used longest ago
  */
private[images] final case class CacheIndex(images: Map[Digest, Cached], uses: Long):

  def bytes: Long = images.values.map(_.bytes).sum

  /** With one more user of the image, when the cache holds it. */
  def leased(image: Digest): Option[CacheIndex] =
    images.get(image).map(cached => copy(images.updated(image, cached.copy(users = cached.users + 1))))

  def released(image: Digest): CacheIndex =
    copy(images.updatedWith(image)(_.map(cached => cached.copy(users = cached.users - 1, lastUsed = uses))), uses + 1)

  /** Gives up one use of an image that does not read. The image goes with it, unless others use it. */
  def discarded(image: Digest): (CacheIndex, Option[Gone]) =
    val rest = released(image)
    rest.images.get(image).filter(_.users == 0) match
      case Some(cached) => (rest.copy(images = rest.images - image), Some(Gone(image, cached)))
      case None => (rest, None)

  /** With an image that was just pulled, in use by whoever pulled it. */
  def added(image: Digest, bytes: Long): CacheIndex =
    copy(images.updated(image, Cached(bytes, users = 1, lastUsed = uses)))

  /** Without the images that must go for the rest to fit in `limit`: of those not in use, the ones used longest ago.
    * When every image is in use, none goes.
    */
  def evicted(limit: Long): (CacheIndex, List[Gone]) =
    val idle = images.toList.filter(_._2.users == 0).sortBy(_._2.lastUsed)
    val freedBefore = idle.scanLeft(0L)(_ + _._2.bytes)
    val gone =
      idle.zip(freedBefore).takeWhile(_._2 < bytes - limit).map { case ((image, cached), _) => Gone(image, cached) }
    (copy(images -- gone.map(_.image)), gone)

  /** With an image that had to go and is still there. */
  def putBack(gone: Gone): CacheIndex = copy(images.updated(gone.image, gone.cached))

private[images] object CacheIndex:

  final case class Cached(bytes: Long, users: Int, lastUsed: Long)

  /** An image that has left the index and is still to leave the folder. */
  final case class Gone(image: Digest, cached: Cached)

  /** The index of a cache folder found at the start, its images given from the one used longest ago. */
  def restored(found: List[(Digest, Long)]): CacheIndex =
    val images = found.zipWithIndex.map { case ((image, bytes), order) => image -> Cached(bytes, users = 0, order) }
    CacheIndex(images.toMap, found.size)
