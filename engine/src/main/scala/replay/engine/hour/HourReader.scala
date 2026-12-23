package replay.engine.hour

import replay.domain.Hour
import replay.engine.lanes.Batch
import replay.protocol.HourFailure
import replay.recording.{ExportFailure, PositionedRun}

import java.util.concurrent.BlockingQueue

/** What an hour's reader thread does: reads the hour a row group at a time and hands it to the lanes in batches. It
  * holds one row group and blocks while the lanes are busy. Anything it throws halts the JVM, so an hour is never left
  * waiting for runs that will not come.
  */
private[engine] object HourReader:

  val BatchRuns = 128

  def read(
      hour: HourInFlight,
      turn: Turns#Turn,
      source: Hour => Either[ExportFailure, HourRuns],
      work: BlockingQueue[Batch]
  ): Unit =
    try
      source(hour.attempt.hour) match
        case Left(failure) => hour.fail(word(failure))
        case Right(runs) =>
          try
            hour.counted(runs.total)
            if feed(hour, turn, runs, work) then hour.allRead()
          finally runs.close()
    // Only a cancelled hour's reader is interrupted, and nothing is owed for a cancelled hour.
    catch case _: InterruptedException => ()
    finally turn.done()

  /** False when the hour ended before all of it was fed. */
  private def feed(hour: HourInFlight, turn: Turns#Turn, runs: HourRuns, work: BlockingQueue[Batch]): Boolean =
    runs.rowGroups.forall:
      case Left(failure) =>
        hour.fail(word(failure))
        false
      case Right(rowGroup) =>
        turn.await()
        rowGroup.grouped(BatchRuns).forall(batch => !hour.isOver && fed(hour, batch, work))

  private def fed(hour: HourInFlight, runs: Vector[PositionedRun], work: BlockingQueue[Batch]): Boolean =
    hour.feeding()
    work.put(Batch(hour, runs))
    true

  private def word(failure: ExportFailure): HourFailure = failure match
    case ExportFailure.NoExport => HourFailure.NoExport
    case ExportFailure.Unreadable(_) => HourFailure.UnreadableExport
    case ExportFailure.Transport(_) => HourFailure.BucketUnreachable
