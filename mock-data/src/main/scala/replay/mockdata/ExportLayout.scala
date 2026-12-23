package replay.mockdata

/** How an hour's runs are cut into files and row groups. */
private[mockdata] final case class ExportLayout(rowsPerRowGroup: Int, rowsPerFile: Int)

private[mockdata] object ExportLayout:

  /** As production writes it. A busy hour gives a file of two row groups and a second file, so reading meets both
    * borders.
    */
  val production: ExportLayout = ExportLayout(rowsPerRowGroup = 25_000, rowsPerFile = 40_000)
