package replay.recording

/** One Parquet file of an hour's export. `index` is its place among the hour's data files in name order, the file part
  * of a run's position.
  */
final case class DataFile(index: Int, key: String, size: Long)

private[recording] object DataFile:

  /** The data files among the objects of `folder` (a key prefix ending in `/`), given as key and size. */
  def inNameOrder(folder: String, objects: Iterable[(String, Long)]): List[DataFile] =
    objects.toList
      .filter((key, _) => isData(key.stripPrefix(folder)))
      .sortBy((key, _) => key)
      .zipWithIndex
      .map { case ((key, size), index) => DataFile(index, key, size) }

  // The empty name is the marker object some tools write for the folder itself.
  private def isData(name: String): Boolean =
    name.nonEmpty && !name.startsWith("_") && !name.startsWith(".")
