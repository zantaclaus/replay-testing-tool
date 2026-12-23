package replay.mockdata

import replay.domain.Hour

/** Generates an hour and writes it to the bucket and, when there is one, the warehouse. Runs are made a file at a time
  * and dropped once written, so memory holds one file's runs whatever the size of the hour.
  */
private[mockdata] final class Loader(
    seed: Long,
    peak: Int,
    mix: Mix,
    layout: ExportLayout,
    bucket: ExportBucket,
    warehouse: Option[Warehouse]
):

  /** Replaces whatever the bucket and the warehouse hold of the hour, so loading twice leaves one copy. */
  def load(hour: Hour): PlantedHour =
    bucket.clear(hour)
    warehouse.foreach(_.clear(hour))
    val files = HourRuns.of(seed, hour, peak, mix).grouped(layout.rowsPerFile).zipWithIndex
    val planted = files.foldLeft(PlantedHour.empty(hour)):
      case (counted, (runs, file)) =>
        val rows = runs.map(_.row)
        bucket.putDataFile(hour, file, ParquetFile.bytes(rows, layout.rowsPerRowGroup))
        warehouse.foreach(_.insert(hour, rows))
        runs.foldLeft(counted)(_ + _.planted)
    bucket.markComplete(hour)
    warehouse.foreach(_.commit())
    planted
