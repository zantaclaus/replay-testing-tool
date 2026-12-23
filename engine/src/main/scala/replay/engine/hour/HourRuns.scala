package replay.engine.hour

import replay.domain.Hour
import replay.recording.{DataFile, Export, ExportFailure, PositionedRun, RunReader}

/** The runs of one hour, ready to be read a row group at a time.
  *
  * @param total
  *   the number of runs in the hour, known from the footers before any run is read
  * @param rowGroups
  *   in position order; nothing may be read after the first failure
  */
private[engine] final case class HourRuns(
    total: Long,
    rowGroups: Iterator[Either[ExportFailure, Vector[PositionedRun]]],
    close: () => Unit
)

private[engine] object HourRuns:

  /** Lists the hour's data files and reads their footers. */
  def from(exported: Export)(hour: Hour): Either[ExportFailure, HourRuns] =
    for
      files <- exported.dataFiles(hour)
      readers <- open(exported, files)
    yield HourRuns(readers.map(_.rows).sum, readers.iterator.flatMap(_.readAll), () => readers.foreach(_.close()))

  private def open(exported: Export, files: List[DataFile]): Either[ExportFailure, Vector[RunReader]] =
    files.foldLeft[Either[ExportFailure, Vector[RunReader]]](Right(Vector.empty)): (opened, file) =>
      opened.flatMap: readers =>
        exported.open(file).map(readers :+ _).left.map { failure =>
          readers.foreach(_.close())
          failure
        }
