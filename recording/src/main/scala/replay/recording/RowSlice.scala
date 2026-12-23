package replay.recording

/** The rows to take from one row group: skip `skip` rows, then take `rows`. `firstRow` is the place in the file of the
  * first row taken.
  */
private[recording] final case class RowSlice(rowGroup: Int, skip: Long, rows: Long, firstRow: Long)

private[recording] object RowSlice:

  /** Cuts `count` rows starting at row `from` of a file into one slice per row group they touch. `rowGroups` holds the
    * row count of each row group. Rows past the end of the file are not there to take.
    */
  def cut(rowGroups: Seq[Long], from: Long, count: Long): List[RowSlice] =
    val starts = rowGroups.scanLeft(0L)(_ + _)
    val until = from + count.min(starts.last - from)
    rowGroups.zip(starts).zipWithIndex.toList.flatMap { case ((size, start), rowGroup) =>
      val first = from.max(start)
      val end = until.min(start + size)
      Option.when(first < end)(RowSlice(rowGroup, skip = first - start, rows = end - first, firstRow = first))
    }
