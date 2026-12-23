package replay.tool.images

import replay.tool.images.CacheIndex.Cached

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

  /** With an image that was just pulled, in use by whoever pulled it. */
  def added(image: Digest, bytes: Long): CacheIndex =
    copy(images.updated(image, Cached(bytes, users = 1, lastUsed = uses)))

  /** Without the images that must go for the rest to fit in `limit`: of those not in use, the ones used longest ago.
    * When every image is in use, none goes.
    */
  def evicted(limit: Long): (CacheIndex, List[Digest]) =
    val idle = images.toList.filter(_._2.users == 0).sortBy(_._2.lastUsed)
    val freedBefore = idle.scanLeft(0L)(_ + _._2.bytes)
    val gone = idle.zip(freedBefore).takeWhile(_._2 < bytes - limit).map(_._1._1)
    (copy(images -- gone), gone)

private[images] object CacheIndex:

  final case class Cached(bytes: Long, users: Int, lastUsed: Long)

  /** The index of a cache folder found at the start, its images given from the one used longest ago. */
  def restored(found: List[(Digest, Long)]): CacheIndex =
    val images = found.zipWithIndex.map { case ((image, bytes), order) => image -> Cached(bytes, users = 0, order) }
    CacheIndex(images.toMap, found.size)
