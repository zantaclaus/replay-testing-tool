package replay.recording

/** One Parquet file of an hour's export, as it was when the hour was listed. `index` is its place among the hour's data
  * files in name order, the file part of a run's position.
  *
  * @param eTag
  *   names the version of the object: every read asks for this one, so two versions of a file are never mixed
  */
final case class DataFile(index: Int, key: String, size: Long, eTag: String)

private[recording] object DataFile:

  /** An object as the bucket lists it. */
  final case class Listed(key: String, size: Long, eTag: String)

  /** The data files among the objects of `folder`, a key prefix ending in `/`. */
  def inNameOrder(folder: String, objects: Iterable[Listed]): List[DataFile] =
    objects.toList
      .filter(found => isData(found.key.stripPrefix(folder)))
      .sortBy(_.key)
      .zipWithIndex
      .map((found, index) => DataFile(index, found.key, found.size, found.eTag))

  // The empty name is the marker object some tools write for the folder itself.
  private def isData(name: String): Boolean =
    name.nonEmpty && !name.startsWith("_") && !name.startsWith(".")
