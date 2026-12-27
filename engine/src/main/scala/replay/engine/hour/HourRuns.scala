package replay.engine.hour

import replay.domain.Hour
import replay.recording.{DataFile, Export, ExportFailure, PositionedRun}

/** The runs of one hour, ready to be read a batch at a time.
  *
  * @param total
  *   the number of runs in the hour, known from the footers before any run is read
  * @param batches
  *   in position order; nothing may be read after the first failure
  */
private[engine] final case class HourRuns(
    total: Long,
    batches: Iterator[Either[ExportFailure, Vector[PositionedRun]]],
    close: () => Unit
)

private[engine] object HourRuns:

  /** Lists the hour's data files and reads their footers. */
  def from(exported: Export)(hour: Hour): Either[ExportFailure, HourRuns] =
    for
      files <- exported.dataFiles(hour)
      readers <- openAll(files)(exported.open)
    yield HourRuns(readers.map(_.rows).sum, readers.iterator.flatMap(_.readAll), () => readers.foreach(_.close()))

  /** Every file, opened. When one cannot be, those opened before it are closed. */
  private[hour] def openAll[R <: AutoCloseable](files: List[DataFile])(
      open: DataFile => Either[ExportFailure, R]
  ): Either[ExportFailure, Vector[R]] =
    files.foldLeft[Either[ExportFailure, Vector[R]]](Right(Vector.empty)): (opened, file) =>
      opened.flatMap: readers =>
        open(file)
          .map(readers :+ _)
          .left
          .map: failure =>
            readers.foreach(_.close())
            failure
